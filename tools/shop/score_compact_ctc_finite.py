#!/usr/bin/env python3
"""Offline fail-closed compact CTC protocol: explicit vs bounded sum sentinel.
No runtime model, images, decoded user text or action evidence is saved.
"""
import argparse
import copy
import hashlib
import json
import time
from collections import Counter
from pathlib import Path
from zipfile import ZipFile

import numpy as np
import onnx
from onnx import TensorProto, helper
import onnxruntime as ort
import yaml

from score_full_frame_compact_ctc import MODEL_SHA, compact_model, batches, ctc_compact, timed_run
from score_full_frame_roi import SHA, CASES, detect, eval_labels
from score_same_width_batch import ctc
from score_shop_ocr import scaled_image

FIRST = "cc_ctc_first_argmax"
MAXIMUM = "cc_ctc_max_probability"
FINITE = "cc_ctc_all_finite"
CLASSES = 18710
MAX_BATCH, MAX_STEPS = 4, 3200


def add_finite_sentinel(model, dense, mode):
    """Append a batch-wide INT64 flag [1] (one iff no non-finite element).
    'explicit' uses elementwise classification, 'sum' uses IEEE propagation
    in a reduction. The latter is a low-memory candidate for bounded Softmax
    probabilities only; arbitrary finite huge values may overflow and reject.
    """
    if mode not in ("explicit", "sum"):
        raise ValueError("Unknown sentinel mode")
    def node(op, inputs, out, **kw):
        return helper.make_node(op, inputs, [out], **kw)
    p = "cc_ctc_valid_"
    if any(v.startswith(p) or v == FINITE for n in model.graph.node for v in n.output):
        raise ValueError("Output name collision")
    check_target = dense
    nodes = []
    if mode == "sum":
        nodes.append(node("ReduceSum", [dense], p + "sum", axes=[0, 1, 2], keepdims=0))
        check_target = p + "sum"
    nodes.extend([
        node("IsNaN", [check_target], p + "nan"),
        node("IsInf", [check_target], p + "inf", detect_positive=1, detect_negative=1),
        node("Or", [p + "nan", p + "inf"], p + "any_bad"),
    ])
    bad = p + "any_bad"
    if mode == "explicit":
        nodes.extend([
            node("Cast", [bad], p + "bad_i32", to=TensorProto.INT32),
            node("ReduceMax", [p + "bad_i32"], p + "bad_max", axes=[0, 1, 2], keepdims=0),
            node("Cast", [p + "bad_max"], p + "bad_scalar", to=TensorProto.BOOL),
        ])
        bad = p + "bad_scalar"
    nodes.extend([
        node("Not", [bad], p + "good"),
        node("Cast", [p + "good"], p + "flag", to=TensorProto.INT64),
        node("Unsqueeze", [p + "flag"], FINITE, axes=[0]),
    ])
    model.graph.node.extend(nodes)
    model.graph.output.append(helper.make_tensor_value_info(FINITE, TensorProto.INT64, [1]))
    onnx.checker.check_model(model)
    return model


def finite_model(model, mode):
    """Pinned graph validation delegated to the previously verified compactor."""
    dense = model.graph.output[0].name
    return add_finite_sentinel(compact_model(model), dense, mode)


def check_protocol(indices, probabilities, sentinel, expected_batch, expected_classes):
    """Host-side validation before any line is decoded. No partial result."""
    if not (1 <= expected_batch <= MAX_BATCH and 2 <= expected_classes <= CLASSES):
        raise ValueError("Bad expected dimensions")
    if indices.dtype != np.int64 or probabilities.dtype != np.float32 or sentinel.dtype != np.int64:
        raise ValueError("Bad output dtype")
    if sentinel.shape != (1,) or sentinel[0] != 1:
        raise ValueError("Bad finite sentinel, reject entire batch")
    if indices.ndim != 2 or probabilities.shape != indices.shape or indices.shape[0] != expected_batch:
        raise ValueError("Bad output shape")
    if not (1 <= indices.shape[1] <= MAX_STEPS):
        raise ValueError("Bad time dimension")
    if (indices < 0).any() or (indices >= expected_classes).any():
        raise ValueError("Invalid class index")
    if not np.isfinite(probabilities).all() or not ((0 <= probabilities) & (probabilities <= 1)).all():
        raise ValueError("Invalid winner probability")
    return indices, probabilities


def synthetic_dense_session(mode, shape=(2, 3, 7)):
    """Inject malformed dense rows AFTER Softmax, independent of model logits."""
    graph = helper.make_graph([
        helper.make_node("ArgMax", ["dense"], [FIRST], axis=2, keepdims=0),
        helper.make_node("ReduceMax", ["dense"], [MAXIMUM], axes=[2], keepdims=0),
    ], "sentinel_synthetic", [helper.make_tensor_value_info("dense", TensorProto.FLOAT, list(shape))], [
        helper.make_tensor_value_info(FIRST, TensorProto.INT64, list(shape[:2])),
        helper.make_tensor_value_info(MAXIMUM, TensorProto.FLOAT, list(shape[:2])),
    ])
    model = helper.make_model(graph, opset_imports=[helper.make_opsetid("", 11)], ir_version=8)
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = 1
    return ort.InferenceSession(add_finite_sentinel(model, "dense", mode).SerializeToString(),
                                opts, providers=["CPUExecutionProvider"])


def must_reject(fn):
    try:
        fn()
    except ValueError:
        return
    raise AssertionError("Malformed batch accepted")


def synthetic_checks():
    """Exhaust all positions in a multi-batch small dense tensor, then realistic class width."""
    cases = Counter()
    for shape in ((2, 3, 7), (1, 2, CLASSES)):
        dense = np.full(shape, .01, dtype=np.float32)
        dense[..., 1] = .90
        dense[..., 2] = .90  # first tie
        for mode in ("explicit", "sum"):
            sess = synthetic_dense_session(mode, shape)
            idx, prob, flag = sess.run(None, {"dense": dense})
            check_protocol(idx, prob, flag, shape[0], shape[2])
            assert np.all(idx == 1) and np.array_equal(prob.view(np.uint32), np.full(prob.shape, .90, np.float32).view(np.uint32))
            cases[mode + "_valid"] += 1
            # Every single position for the small tensor; include edge, interior,
            # cross-row and tied/non-winning classes for the real class width.
            positions = range(dense.size) if shape[2] == 7 else sorted({
                0, 1, 2, 3, 7, 31, 63, 64, 1023, CLASSES // 2, CLASSES - 1,
                CLASSES, CLASSES + 1, CLASSES + 2, dense.size - 2, dense.size - 1})
            for position in positions:
                for value in (np.nan, np.inf, -np.inf):
                    x = dense.copy()
                    x.flat[position] = value
                    i, p, f = sess.run(None, {"dense": x})
                    assert f.shape == (1,) and f.dtype == np.int64 and f[0] == 0
                    must_reject(lambda: check_protocol(i, p, f, shape[0], shape[2]))
                    cases[mode + "_non_finite"] += 1
            x = dense.copy()
            x.flat[1] = np.inf
            x.flat[-1] = -np.inf
            i, p, f = sess.run(None, {"dense": x})
            assert f[0] == 0
            must_reject(lambda: check_protocol(i, p, f, shape[0], shape[2]))
            cases[mode + "_mixed_infinity"] += 1
            # Explicit classifier accepts all finite values, even if huge; the
            # sum candidate conservatively rejects overflow. Valid Softmax
            # probabilities cannot overflow given the bounded dimensions.
            huge = np.full(shape, np.finfo(np.float32).max, dtype=np.float32)
            _, _, f = sess.run(None, {"dense": huge})
            assert int(f[0]) == (1 if mode == "explicit" else 0)
            cases[mode + "_finite_overflow_behavior"] += 1
    # Host protocol must reject malformed shape/dtype/class/flag/winner, not
    # silently drop a batch or accept a partially decoded result.
    idx = np.asarray([[1, 0, 2]], np.int64)
    prob = np.asarray([[.90, 1., .85]], np.float32)
    valid = np.asarray([1], np.int64)
    check_protocol(idx, prob, valid, 1, 3)
    for i, p, f, b, c in [
        (idx.astype(np.int32), prob, valid, 1, 3),
        (idx, prob.astype(np.float64), valid, 1, 3),
        (idx, prob, valid.astype(np.int32), 1, 3),
        (idx, prob, np.asarray(1, np.int64), 1, 3),
        (idx, prob, np.asarray([0], np.int64), 1, 3),
        (idx, prob, np.asarray([2], np.int64), 1, 3),
        (idx, prob, np.asarray([1, 1], np.int64), 1, 3),
        (idx, prob, valid, 2, 3),
        (idx, prob[:, :2], valid, 1, 3),
        (idx.reshape(1, 1, 3), prob, valid, 1, 3),
        (np.empty((1, 0), np.int64), np.empty((1, 0), np.float32), valid, 1, 3),
        (np.zeros((1, MAX_STEPS + 1), np.int64), np.zeros((1, MAX_STEPS + 1), np.float32), valid, 1, 3),
        (np.asarray([[1, -1, 2]], np.int64), prob, valid, 1, 3),
        (np.asarray([[1, 3, 2]], np.int64), prob, valid, 1, 3),
        (idx, np.asarray([[.9, np.nan, .85]], np.float32), valid, 1, 3),
        (idx, np.asarray([[.9, np.inf, .85]], np.float32), valid, 1, 3),
        (idx, np.asarray([[.9, -np.inf, .85]], np.float32), valid, 1, 3),
        (idx, np.asarray([[.9, -0.01, .85]], np.float32), valid, 1, 3),
        (idx, np.asarray([[.9, 1.01, .85]], np.float32), valid, 1, 3),
    ]:
        must_reject(lambda: check_protocol(i, p, f, b, c))
        cases["host_invalid"] += 1
    print("FINITE_CTC_SYNTHETIC", dict(cases), flush=True)


def run_real(path, limit, threads):
    if hashlib.sha256(path.read_bytes()).hexdigest() != SHA:
        raise ValueError("Pinned archive required")
    models = Path("app/src/main/assets/models")
    for name, digest in MODEL_SHA.items():
        if hashlib.sha256((models / name).read_bytes()).hexdigest() != digest:
            raise ValueError("Pinned model/config required")
    alpha = yaml.safe_load((models / "rec/inference.yml").read_text(encoding="utf8"))["PostProcess"]["character_dict"]
    if alpha[-1] != " ":
        alpha.append(" ")
    if len(alpha) + 1 != CLASSES:
        raise ValueError("Dictionary size mismatch")
    known = {i["name"] for i in json.loads(Path("app/src/main/assets/s19_champions_zh_cn.json").read_text(encoding="utf8"))["data"]}
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = threads
    det = ort.InferenceSession(str(models / "det/inference.onnx"), opts, providers=["CPUExecutionProvider"])
    source = models / "rec/inference.onnx"
    raw = onnx.load(source)
    baseline = ort.InferenceSession(str(source), opts, providers=["CPUExecutionProvider"])
    plain = ort.InferenceSession(compact_model(copy.deepcopy(raw)).SerializeToString(), opts, providers=["CPUExecutionProvider"])
    sessions = {"plain": plain, "explicit": ort.InferenceSession(finite_model(copy.deepcopy(raw), "explicit").SerializeToString(), opts, providers=["CPUExecutionProvider"]),
                "sum": ort.InferenceSession(finite_model(copy.deepcopy(raw), "sum").SerializeToString(), opts, providers=["CPUExecutionProvider"])}
    variants = tuple(sessions)
    # First/last and interior open frames plus two closed negatives in limited mode.
    selected = CASES if limit == 0 else [CASES[i] for i in [0, 3, 6, 8, 9, 10]]
    with ZipFile(path) as z:
        for width in (1280, 1600):
            counts = Counter()
            labels = {k: Counter() for k in ("dense", *variants)}
            warmed = False
            cases = selected
            for folder, n, stage, gold, expected in cases:
                bgr = scaled_image(z, folder, n, width)[:, :, ::-1].copy()
                h, w = bgr.shape[:2]
                boxes = detect(det, bgr)
                readouts = {k: [] for k in labels}
                for group_boxes, feed in batches(bgr, boxes):
                    # One representative warm-up each, all measured groups retained.
                    # Vary run order to reduce systematic cache/load bias.
                    if not warmed:
                        for sess in (baseline, *sessions.values()):
                            timed_run(sess, feed)
                        warmed = True
                    order = ("dense", *variants)
                    shift = counts["batches"] % len(order)
                    out = {}
                    for v in order[shift:] + order[:shift]:
                        r, ns = timed_run(baseline if v == "dense" else sessions[v], feed)
                        out[v] = r
                        counts[v + "_native_ns"] += ns
                    full, = out["dense"]
                    if full.ndim != 3 or full.shape[0] != len(group_boxes) or full.shape[2] != CLASSES or not np.isfinite(full).all():
                        raise RuntimeError("Invalid original output")
                    expected_idx = full.argmax(axis=-1)
                    expected_prob = np.take_along_axis(full, expected_idx[..., None], axis=-1)[..., 0]
                    dense_text = [ctc(row, alpha) for row in full]
                    readouts["dense"].extend((box, *line) for box, line in zip(group_boxes, dense_text))
                    counts["steps"] += expected_idx.size
                    counts["batches"] += 1
                    counts["dense_output_bytes"] += full.nbytes
                    for v in variants:
                        if v == "plain":
                            i, p = out[v]
                            flag = np.ones(1, np.int64)  # only baseline for comparison; not a valid live contract
                        else:
                            i, p, flag = out[v]
                        check_protocol(i, p, flag, len(group_boxes), CLASSES)
                        counts[v + "_output_bytes"] += sum(a.nbytes for a in out[v])
                        counts[v + "_index_mismatch"] += int(np.count_nonzero(i != expected_idx))
                        counts[v + "_probability_bits_mismatch"] += int(np.count_nonzero(p.view(np.uint32) != expected_prob.view(np.uint32)))
                        compact_text = [ctc_compact(a, b, alpha) for a, b in zip(i, p)]
                        counts[v + "_ctc_mismatch"] += sum(a != b for a, b in zip(dense_text, compact_text))
                        for threshold in (.85, .90):
                            counts[v + f"_gate_{threshold}_mismatch"] += sum(
                                (threshold <= a[1] <= 1) != (threshold <= b[1] <= 1) for a, b in zip(dense_text, compact_text))
                        readouts[v].extend((box, *line) for box, line in zip(group_boxes, compact_text))
                    counts["lines"] += len(group_boxes)
                for v in labels:
                    if len(readouts[v]) != len(boxes):
                        raise RuntimeError("Incomplete detection coverage")
                    eval_labels(readouts[v], w, h, stage, gold, expected, labels[v], known)
                counts["frames"] += 1
            if counts["frames"] != len(cases) or any(v for k, v in counts.items() if k.endswith("_mismatch")):
                raise RuntimeError("Invalid parity")
            if any(labels[v] != labels["dense"] for v in variants):
                raise RuntimeError("Annotated fields changed")
            print("FINITE_CTC_REAL", width, "threads", threads, dict(counts), flush=True)
            print("FINITE_CTC_LABELS", width, dict(labels["dense"]), flush=True)


def microbench():
    """Isolate sentinel overhead on one bounded realistic dense shape.
    This measures x86 CPU kernels only; intermediate sizes are logical tensor
    bytes, not allocator peak memory (ORT can reuse/free workspaces).
    """
    shape = (2, 40, CLASSES)
    graph = helper.make_graph([
        helper.make_node("ArgMax", ["dense"], [FIRST], axis=2, keepdims=0),
        helper.make_node("ReduceMax", ["dense"], [MAXIMUM], axes=[2], keepdims=0),
    ], "finite_microbench", [helper.make_tensor_value_info("dense", TensorProto.FLOAT, list(shape))], [
        helper.make_tensor_value_info(FIRST, TensorProto.INT64, list(shape[:2])),
        helper.make_tensor_value_info(MAXIMUM, TensorProto.FLOAT, list(shape[:2])),
    ])
    model = helper.make_model(graph, opset_imports=[helper.make_opsetid("", 11)], ir_version=8)
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = 1
    sessions = {"plain": ort.InferenceSession(model.SerializeToString(), opts, providers=["CPUExecutionProvider"])}
    for mode in ("explicit", "sum"):
        sessions[mode] = ort.InferenceSession(add_finite_sentinel(copy.deepcopy(model), "dense", mode).SerializeToString(),
                                               opts, providers=["CPUExecutionProvider"])
    rng = np.random.default_rng(20270101)
    x = rng.random(shape, dtype=np.float32)
    x /= x.sum(axis=-1, keepdims=True)
    for sess in sessions.values():
        for _ in range(3):
            sess.run(None, {"dense": x})
    trials = {k: [] for k in sessions}
    order = tuple(sessions)
    for r in range(15):
        shift = r % len(order)
        for k in order[shift:] + order[:shift]:
            started = time.perf_counter_ns()
            out = sessions[k].run(None, {"dense": x})
            trials[k].append((time.perf_counter_ns() - started) / 1e6)
            if k != "plain":
                check_protocol(*out, shape[0], CLASSES)
    print("FINITE_CTC_KERNEL", "shape", shape, "dense_bytes", x.nbytes,
          "explicit_logical_full_intermediate_bytes", x.size * (1+1+1+4),
          "ms_median_and_range", {k: (round(float(np.median(v)),4), round(min(v),4), round(max(v),4)) for k,v in trials.items()},
          flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("archive", nargs="?", type=Path)
    parser.add_argument("--limited", action="store_true", help="six frames each width, four open+two closed")
    parser.add_argument("--threads", type=int, choices=(1, 2, 4), default=2)
    parser.add_argument("--microbench", action="store_true")
    args = parser.parse_args()
    synthetic_checks()
    if args.microbench:
        microbench()
    if args.archive:
        run_real(args.archive, args.limited, args.threads)

