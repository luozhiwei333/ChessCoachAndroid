#!/usr/bin/env python3
"""Offline exact CTC-head compaction using the pinned PP-OCRv6 model.

No model, screenshot, text or action evidence is exported. The compact model
exists only in memory. This compares the full Softmax to the exact first argmax
and maximum probability at EVERY timestep, even blank and repeated symbols.
Reference CPU wall times are not Android timings.
"""
import argparse
import hashlib
import json
import math
import time
from collections import Counter
from pathlib import Path
from zipfile import ZipFile

import numpy as np
import onnx
from onnx import helper, TensorProto
import onnxruntime as ort
import yaml

from score_full_frame_roi import SHA, CASES, detect, read_order, crop, eval_labels
from score_shop_ocr import scaled_image
from score_same_width_batch import tensor, ctc

MODEL_SHA = {
    "det/inference.onnx": "d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e",
    "rec/inference.onnx": "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634",
    "rec/inference.yml": "ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1",
}


def compact_model(model):
    """Only replace public outputs; preserve all original nodes and weights."""
    if len(model.graph.output) != 1 or len(model.opset_import) != 1 or model.opset_import[0].version != 11:
        raise ValueError("Unreviewed graph")
    old = model.graph.output[0]
    shape = old.type.tensor_type.shape.dim
    if old.type.tensor_type.elem_type != TensorProto.FLOAT or len(shape) != 3 or shape[2].dim_value != 18710:
        raise ValueError("Unexpected recognizer output")
    if not any(n.op_type == "Softmax" and old.name in n.output for n in model.graph.node):
        raise ValueError("Expected public Softmax")
    index, conf = "cc_ctc_first_argmax", "cc_ctc_max_probability"
    dims = [d.dim_param if d.dim_param else d.dim_value for d in shape[:2]]
    if any(v in (index, conf) for n in model.graph.node for v in n.output):
        raise ValueError("Output name collision")
    model.graph.node.extend([
        helper.make_node("ArgMax", [old.name], [index], axis=2, keepdims=0),
        helper.make_node("ReduceMax", [old.name], [conf], axes=[2], keepdims=0),
    ])
    del model.graph.output[:]
    model.graph.output.extend([
        helper.make_tensor_value_info(index, TensorProto.INT64, dims),
        helper.make_tensor_value_info(conf, TensorProto.FLOAT, dims),
    ])
    onnx.checker.check_model(model)
    return model


def ctc_compact(indices, probabilities, alphabet):
    chars, kept = [], []
    last = -1
    for idx, prob in zip(indices, probabilities):
        i = int(idx)
        if i != 0 and i != last and i <= len(alphabet):
            chars.append(alphabet[i - 1])
            kept.append(float(prob))
        last = i
    return "".join(chars), sum(kept) / len(kept) if kept else 0.0


def batches(bgr, boxes):
    """Mirror 16 raw boxes / 600k pixel limit / identical widths / batch <=4."""
    boxes = read_order(boxes)
    pos = 0
    while pos < len(boxes):
        pending = []
        pixels = 0
        end = pos
        while end < len(boxes) and end - pos < 16:
            img = crop(bgr, boxes[end])
            count = int(img.shape[0] * img.shape[1])
            if pending and pixels + count > 600000:
                break
            if count:
                pending.append((boxes[end], tensor(img)))
                pixels += count
            end += 1
        if end <= pos:
            raise RuntimeError("No progress")
        groups = {}
        for box, t in pending:
            groups.setdefault(t.shape[-1], []).append((box, t))
        for group in groups.values():
            for p in range(0, len(group), 4):
                chunk = group[p:p + 4]
                yield [b for b, _ in chunk], np.stack([t for _, t in chunk])
        pos = end


def timed_run(sess, feed):
    start = time.perf_counter_ns()
    result = sess.run(None, {sess.get_inputs()[0].name: feed})
    return result, time.perf_counter_ns() - start


def compare_batch(baseline, compact, feed, alphabet, stats, reverse=False):
    if reverse:
        [indices, probabilities], compact_ns = timed_run(compact, feed)
        [full], baseline_ns = timed_run(baseline, feed)
    else:
        [full], baseline_ns = timed_run(baseline, feed)
        [indices, probabilities], compact_ns = timed_run(compact, feed)
    if full.shape[:2] != indices.shape or indices.shape != probabilities.shape or full.shape[-1] != 18710:
        raise RuntimeError("Output shape mismatch")
    if not np.isfinite(full).all() or not np.isfinite(probabilities).all():
        raise RuntimeError("Non-finite probability")
    expected = full.argmax(axis=-1)
    maxima = np.take_along_axis(full, expected[..., None], axis=-1)[..., 0]
    stats["steps"] += indices.size
    stats["index_changed"] += int(np.count_nonzero(expected != indices))
    stats["probability_bits_changed"] += int(np.count_nonzero(maxima.view(np.uint32) != probabilities.view(np.uint32)))
    stats["full_output_bytes"] += full.nbytes
    stats["compact_output_bytes"] += indices.nbytes + probabilities.nbytes
    stats["baseline_native_ns"] += baseline_ns
    stats["compact_native_ns"] += compact_ns
    stats["groups"] += 1
    a = time.perf_counter_ns()
    original = [ctc(line, alphabet) for line in full]
    stats["baseline_python_ctc_ns"] += time.perf_counter_ns() - a
    a = time.perf_counter_ns()
    new = [ctc_compact(i, p, alphabet) for i, p in zip(indices, probabilities)]
    stats["compact_python_ctc_ns"] += time.perf_counter_ns() - a
    for (x, xc), (y, yc) in zip(original, new):
        stats["lines"] += 1
        stats["text_changed"] += int(x != y)
        stats["confidence_changed"] += int(xc != yc)
        for threshold in (.85, .90):
            stats[f"gate_{threshold}_changed"] += int((threshold <= xc <= 1) != (threshold <= yc <= 1))
    return original, new


def verify_tie_rule():
    """First winner, repeat collapse and blank separator, independent synthetic case."""
    shape = [1, 5, 18710]
    graph = helper.make_graph(
        [helper.make_node("Softmax", ["x"], ["out"], axis=2)], "synthetic_ties",
        [helper.make_tensor_value_info("x", TensorProto.FLOAT, shape)],
        [helper.make_tensor_value_info("out", TensorProto.FLOAT, shape)],
    )
    model = helper.make_model(graph, opset_imports=[helper.make_opsetid("", 11)], ir_version=8)
    x = np.full(shape, -10, dtype=np.float32)
    x[0, 0, [1, 2]] = 8
    x[0, 1, [1, 2]] = 8
    x[0, 2, 0] = 8
    x[0, 3, [1, 2]] = 8
    x[0, 4, [2, 3]] = 8
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = 1
    baseline = ort.InferenceSession(model.SerializeToString(), opts, providers=["CPUExecutionProvider"])
    compact = ort.InferenceSession(compact_model(model).SerializeToString(), opts, providers=["CPUExecutionProvider"])
    counts = Counter()
    a, b = compare_batch(baseline, compact, x, ["A", "B", "C"], counts)
    if a != b or a[0][0] != "AAB" or any(counts[k] for k in ("index_changed", "probability_bits_changed", "text_changed", "confidence_changed")):
        raise RuntimeError("First tie / blank / repeated-symbol behavior changed")
    print("COMPACT_CTC_SYNTHETIC", counts["steps"], "steps", counts["lines"], "line", flush=True)


def main(path, sweep=False, threads=4):
    verify_tie_rule()
    if hashlib.sha256(path.read_bytes()).hexdigest() != SHA:
        raise SystemExit("Pinned archive required")
    models = Path("app/src/main/assets/models")
    for name, digest in MODEL_SHA.items():
        if hashlib.sha256((models / name).read_bytes()).hexdigest() != digest:
            raise SystemExit("Pinned model/config required")
    alpha = yaml.safe_load((models / "rec/inference.yml").read_text(encoding="utf8"))["PostProcess"]["character_dict"]
    if alpha[-1] != " ":
        alpha.append(" ")
    known = {i["name"] for i in json.loads(Path("app/src/main/assets/s19_champions_zh_cn.json").read_text(encoding="utf8"))["data"]}
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = threads
    det = ort.InferenceSession(str(models / "det/inference.onnx"), opts, providers=["CPUExecutionProvider"])
    source = models / "rec/inference.onnx"
    baseline = ort.InferenceSession(str(source), opts, providers=["CPUExecutionProvider"])
    compact = ort.InferenceSession(compact_model(onnx.load(source)).SerializeToString(), opts, providers=["CPUExecutionProvider"])

    with ZipFile(path) as z:
        for width in (1280, 1600):
            stats = Counter()
            original_labels, compact_labels = Counter(), Counter()
            seen_shapes = set()
            cases = list(CASES)
            if sweep and width == 1280:
                included = {(f, n) for f, n, *_ in cases}
                extra = []
                for name in sorted(z.namelist()):
                    p = Path(name)
                    if len(p.parts) != 2 or not p.name.startswith("frame-") or p.suffix != ".jpg":
                        continue
                    folder = p.parts[0]
                    frame = int(p.stem.split("-")[1])
                    if (folder, frame) not in included:
                        extra.append((folder, frame, None, None, []))
                cases.extend(extra)
            for folder, n, stage, gold, labels in cases:
                bgr = scaled_image(z, folder, n, width)[:, :, ::-1].copy()
                h, w = bgr.shape[:2]
                boxes = detect(det, bgr)
                original_lines, compact_lines = [], []
                for group_boxes, feed in batches(bgr, boxes):
                    if feed.shape not in seen_shapes:
                        timed_run(baseline, feed)
                        timed_run(compact, feed)
                        seen_shapes.add(feed.shape)
                    old, new = compare_batch(baseline, compact, feed, alpha, stats, stats["groups"] % 2 != 0)
                    original_lines.extend((box, *v) for box, v in zip(group_boxes, old))
                    compact_lines.extend((box, *v) for box, v in zip(group_boxes, new))
                if len(original_lines) != len(boxes):
                    raise RuntimeError("Incomplete box coverage")
                stats["frames"] += 1
                if stage is not None:
                    eval_labels(original_lines, w, h, stage, gold, labels, original_labels, known)
                    eval_labels(compact_lines, w, h, stage, gold, labels, compact_labels, known)
            # Exactly compare every class winner and probability bit, decoded strings,
            # original confidence thresholds and independent annotated field counts.
            print("COMPACT_CTC", width, "threads", threads, dict(stats), "unique_shapes", len(seen_shapes), flush=True)
            print("COMPACT_CTC_LABELS", width, dict(original_labels), dict(compact_labels), flush=True)
            if stats["frames"] != len(cases) or original_labels["shop_name_total"] != 11 or original_labels != compact_labels:
                raise RuntimeError("Incomplete or changed label results")
            if any(stats[k] for k in ("index_changed", "probability_bits_changed", "text_changed", "confidence_changed", "gate_0.85_changed", "gate_0.9_changed")):
                raise RuntimeError("Compact head does not preserve exact CTC output")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("archive", type=Path)
    parser.add_argument("--sweep", action="store_true", help="also cover all 1280-width archive frames")
    parser.add_argument("--threads", type=int, choices=(1, 2, 4), default=4)
    args = parser.parse_args()
    main(args.archive, args.sweep, args.threads)
