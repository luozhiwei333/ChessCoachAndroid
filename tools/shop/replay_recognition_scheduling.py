#!/usr/bin/env python3
"""Measurement-only exact same-frame recognition scheduling on pinned S19 footage.
Only aggregate counts are printed. No model, frames, crops, raw text, cache or
runtime behavior is written. A candidate is eligible ONLY on full bit parity.
"""
import argparse
import hashlib
import json
import time
from collections import Counter
from pathlib import Path
from zipfile import ZipFile

import numpy as np
import onnxruntime as ort
import yaml

from score_full_frame_compact_ctc import MODEL_SHA
from score_full_frame_roi import SHA, CASES, detect, read_order, crop, eval_labels
from score_same_width_batch import tensor, ctc
from score_shop_ocr import scaled_image

LOOKAHEAD = 16
RAW_PIXEL_CAP = 600_000
NORMALIZED_BYTE_CAP = 600_000 * 3 * 4
MAX_BATCH = 4
CLASSES = 18710


def prepare(bgr, boxes):
    """Stable original box ids; same original crop/resize/tensor for all variants."""
    prepared = []
    for index, box in enumerate(read_order(boxes)):
        raw = crop(bgr, box)
        p = raw.shape[0] * raw.shape[1]
        z = tensor(raw)
        if p <= 0 or z.dtype != np.float32 or z.ndim != 3 or z.shape[:2] != (3, 48) or not z.flags.c_contiguous:
            raise RuntimeError("Invalid crop or normalized tensor")
        prepared.append((index, box, p, z))
    return prepared


def windows(entries, mode):
    """Baseline raw windows, or larger width windows under normalized byte cap.
    This is a logical buffer accounting; measurement keeps entries in memory.
    """
    chunk = []
    raw_buffer, norm_buffer = 0, 0
    for entry in entries:
        _, _, pixels, z = entry
        if mode == "base":
            over = len(chunk) >= LOOKAHEAD or raw_buffer + pixels > RAW_PIXEL_CAP
        elif mode == "full":
            over = norm_buffer + z.nbytes > NORMALIZED_BYTE_CAP
        else:
            raise ValueError("Unknown scheduling mode")
        if chunk and over:
            yield chunk
            chunk, raw_buffer, norm_buffer = [], 0, 0
        if mode == "full" and z.nbytes > NORMALIZED_BYTE_CAP:
            raise RuntimeError("Unexpected single normalized crop exceeds bound")
        chunk.append(entry)
        raw_buffer += pixels
        norm_buffer += z.nbytes
    if chunk:
        yield chunk


def duplicate_map(entries):
    """Hash is only a candidate lookup. Require identical shape and raw bits."""
    buckets = {}
    aliases = {}
    for i, _, _, z in entries:
        digest = hashlib.sha256(memoryview(z).cast("B")).digest()
        key = (z.shape, digest)
        prior = buckets.setdefault(key, [])
        representative = None
        for j, other in prior:
            if np.array_equal(z.view(np.uint32), other.view(np.uint32)):
                representative = j
                break
        aliases[i] = i if representative is None else representative
        if representative is None:
            prior.append((i, z))
    return aliases


def schedule(entries, mode, dedup=False):
    groups, aliases, window_stats = [], {}, Counter()
    for chunk in windows(entries, mode):
        window_stats["windows"] += 1
        window_stats["max_raw_pixels"] = max(window_stats["max_raw_pixels"], sum(p for _, _, p, _ in chunk))
        window_stats["max_normalized_bytes"] = max(window_stats["max_normalized_bytes"], sum(z.nbytes for _, _, _, z in chunk))
        # Dedup is ONLY in the same normalized-memory-bounded window.
        mapping = duplicate_map(chunk) if dedup else {i: i for i, *_ in chunk}
        aliases.update(mapping)
        widths = {}
        for i, _, _, z in chunk:
            if mapping[i] != i:
                continue
            widths.setdefault(z.shape[-1], []).append(i)
        for group in widths.values():
            groups.extend(group[j:j + MAX_BATCH] for j in range(0, len(group), MAX_BATCH))
    original = set(range(len(entries)))
    if set(aliases) != original or len({i for g in groups for i in g}) != sum(len(g) for g in groups):
        raise RuntimeError("Lost or duplicate original slots")
    if set(aliases.values()) != {i for g in groups for i in g}:
        raise RuntimeError("Lost representatives")
    return groups, aliases, window_stats


def recognize(rec, alpha, entries, groups, aliases, stats):
    """Original dense model, retaining every winning class/probability step."""
    by_id = {i: z for i, _, _, z in entries}
    results = {}
    for group in groups:
        if len(group) > MAX_BATCH or len({by_id[i].shape for i in group}) != 1:
            raise RuntimeError("Mixed width or excessive batch")
        feed = np.stack([by_id[i] for i in group])
        # Exact bytes of each fed tensor; grouping must not alter shape/padding.
        for j, i in enumerate(group):
            if not np.array_equal(feed[j].view(np.uint32), by_id[i].view(np.uint32)):
                raise RuntimeError("Tensor bytes changed")
        started = time.perf_counter_ns()
        full, = rec.run(None, {rec.get_inputs()[0].name: feed})
        stats["native_ns"] += time.perf_counter_ns() - started
        if full.ndim != 3 or full.shape[0] != len(group) or full.shape[2] != CLASSES or not np.isfinite(full).all():
            raise RuntimeError("Invalid original output")
        idx = full.argmax(axis=-1)
        prob = np.take_along_axis(full, idx[..., None], axis=-1)[..., 0]
        stats["batches"] += 1
        stats[f"batch_{len(group)}"] += 1
        stats["inferred_lines"] += len(group)
        stats["normalized_input_bytes"] += feed.nbytes
        for j, i in enumerate(group):
            text, confidence = ctc(full[j], alpha)
            results[i] = (idx[j].copy(), prob[j].copy(), text, float(confidence))
    output = {}
    for i, representative in aliases.items():
        if not np.array_equal(by_id[i].view(np.uint32), by_id[representative].view(np.uint32)):
            raise RuntimeError("Alias tensor not identical")
        output[i] = results[representative]
    if set(output) != set(by_id):
        raise RuntimeError("Did not preserve original slots")
    stats["original_lines"] += len(output)
    return output


def compare(base, candidate, stats):
    if set(base) != set(candidate):
        raise RuntimeError("Original slot mapping changed")
    mismatch = False
    for i in base:
        ai, ap, at, ac = base[i]
        bi, bp, bt, bc = candidate[i]
        stats["compared_lines"] += 1
        if ai.shape != bi.shape or ap.shape != bp.shape:
            stats["step_shape_mismatch"] += 1
            mismatch = True
            continue
        stats["compared_steps"] += ai.size
        im = int(np.count_nonzero(ai != bi))
        pm = int(np.count_nonzero(ap.view(np.uint32) != bp.view(np.uint32)))
        tm = int(at != bt)
        cm = int(np.float32(ac).view(np.uint32) != np.float32(bc).view(np.uint32))
        stats["winner_index_mismatch"] += im
        stats["winner_probability_bits_mismatch"] += pm
        stats["ctc_text_mismatch"] += tm
        stats["ctc_confidence_bits_mismatch"] += cm
        stats["probability_delta_max_ppm"] = max(stats["probability_delta_max_ppm"], float(np.max(np.abs(ap - bp))) * 1e6)
        for gate in (.85, .90):
            stats[f"gate_{gate}_mismatch"] += int((np.float32(gate) <= np.float32(ac) <= np.float32(1)) != (np.float32(gate) <= np.float32(bc) <= np.float32(1)))
        mismatch |= bool(im or pm or tm or cm)
    stats["frames_with_any_bit_mismatch"] += int(mismatch)


def synthetic_checks():
    """Exact bits (including signed zero), stable ids and cap boundaries."""
    a = np.zeros((3, 48, 2), np.float32)
    b = a.copy()
    c = a.copy()
    c.flat[0] = -0.0
    d = a.copy()
    d.flat[0] = np.nextafter(np.float32(0), np.float32(1))
    tensors = [a, b, c, d, np.zeros((3,48,3), np.float32)]
    entries = [(i, None, 10, t) for i,t in enumerate(tensors)]
    assert duplicate_map(entries) == {0:0,1:0,2:2,3:3,4:4}
    groups, aliases, _ = schedule(entries, "full", True)
    assert groups == [[0,2,3], [4]] and aliases[1] == 0
    raw_cap_entries = [(i,None,400000,a) for i in range(3)]
    assert [len(x) for x in windows(raw_cap_entries,"base")] == [1,1,1]
    lookahead_entries = [(i,None,1,a) for i in range(18)]
    assert [len(x) for x in windows(lookahead_entries,"base")] == [16,2]
    wide = np.zeros((3,48,3200),np.float32)
    normalized_entries = [(i,None,1,wide) for i in range(5)]
    groups, aliases, stats = schedule(normalized_entries,"full")
    assert groups == [[0,1,2],[3,4]] and set(aliases) == set(range(5))
    assert stats["max_normalized_bytes"] <= NORMALIZED_BYTE_CAP
    p = np.asarray([.9],np.float32)
    p2 = np.nextafter(p,np.asarray([1],np.float32))
    idx = np.asarray([1],np.int64)
    mismatches = Counter()
    compare({0:(idx,p,"A",float(p[0]))},{0:(idx,p2,"A",float(p2[0]))},mismatches)
    assert mismatches["winner_probability_bits_mismatch"] == 1
    assert mismatches["ctc_confidence_bits_mismatch"] == 1
    assert mismatches["frames_with_any_bit_mismatch"] == 1
    assert mismatches["winner_index_mismatch"] == mismatches["ctc_text_mismatch"] == 0
    print("SAME_FRAME_SYNTHETIC exact_bits caps stable_slots mismatch_gate PASS",flush=True)


def main(path, threads):
    synthetic_checks()
    if hashlib.sha256(path.read_bytes()).hexdigest() != SHA:
        raise ValueError("Pinned archive required")
    models = Path("app/src/main/assets/models")
    for name, digest in MODEL_SHA.items():
        if hashlib.sha256((models / name).read_bytes()).hexdigest() != digest:
            raise ValueError("Pinned model/config required")
    alpha = yaml.safe_load((models/"rec/inference.yml").read_text(encoding="utf8"))["PostProcess"]["character_dict"]
    if alpha[-1] != " ":
        alpha.append(" ")
    if len(alpha) + 1 != CLASSES:
        raise ValueError("Pinned dictionary required")
    known = {i["name"] for i in json.loads(Path("app/src/main/assets/s19_champions_zh_cn.json").read_text(encoding="utf8"))["data"]}
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = threads
    det = ort.InferenceSession(str(models/"det/inference.onnx"), opts, providers=["CPUExecutionProvider"])
    rec = ort.InferenceSession(str(models/"rec/inference.onnx"), opts, providers=["CPUExecutionProvider"])
    with ZipFile(path) as z:
        for width in (1280, 1600):
            frame_stats = Counter()
            modes = ("base", "full", "full_dedup")
            totals = {k: Counter() for k in modes}
            labels = {k: Counter() for k in modes}
            for frame_num, (folder, n, stage, gold, expected) in enumerate(CASES):
                bgr = scaled_image(z, folder, n, width)[:, :, ::-1].copy()
                h,w = bgr.shape[:2]
                boxes = detect(det,bgr)
                entries = prepare(bgr,boxes)
                if len(entries) != len(boxes):
                    raise RuntimeError("Incomplete crop coverage")
                aliases = duplicate_map(entries)
                frame_stats["frames"] += 1
                frame_stats["boxes"] += len(entries)
                frame_stats["exact_duplicates"] += sum(i != representative for i, representative in aliases.items())
                frame_stats["frames_with_duplicates"] += int(any(i != representative for i, representative in aliases.items()))
                frame_stats["max_full_frame_normalized_bytes"] = max(frame_stats["max_full_frame_normalized_bytes"], sum(t.nbytes for _,_,_,t in entries))
                planned = {
                    "base": schedule(entries,"base"),
                    "full": schedule(entries,"full"),
                    "full_dedup": schedule(entries,"full",True),
                }
                if frame_num == 0 and entries:
                    rec.run(None,{rec.get_inputs()[0].name: np.stack([entries[0][3]])})
                output = {}
                shift = frame_num % len(modes)
                for mode in modes[shift:] + modes[:shift]:
                    group, mapping, stats = planned[mode]
                    totals[mode]["windows"] += stats["windows"]
                    totals[mode]["planned_batches"] += len(group)
                    totals[mode]["planned_inferred_lines"] += sum(len(g) for g in group)
                    for k in ("max_raw_pixels","max_normalized_bytes"):
                        totals[mode][k] = max(totals[mode][k],stats[k])
                    totals[mode]["dedup_aliases"] += sum(i != representative for i, representative in mapping.items())
                    # If no actual aliases, dedup is exactly the same schedule;
                    # reuse the same result, do not pretend a separate timing.
                    if mode=="full_dedup" and group==planned["full"][0] and mapping==planned["full"][1]:
                        totals[mode]["identical_schedule_frames"] += 1
                        continue
                    output[mode] = recognize(rec,alpha,entries,group,mapping,totals[mode])
                if "full_dedup" not in output:
                    output["full_dedup"] = output["full"]
                for mode in modes:
                    lines = [(box, output[mode][i][2], output[mode][i][3]) for i,box,_,_ in entries]
                    eval_labels(lines,w,h,stage,gold,expected,labels[mode],known)
                    if mode != "base":
                        compare(output["base"],output[mode],totals[mode])
            print("SAME_FRAME_INPUTS",width,dict(frame_stats),flush=True)
            for mode in modes:
                s = totals[mode]
                mismatch = any(v for k,v in s.items() if k.endswith("_mismatch"))
                if labels[mode] != labels["base"]:
                    mismatch = True
                if mode != "base" and s["compared_lines"] != frame_stats["boxes"]:
                    raise RuntimeError("Incomplete parity comparison")
                eligible = mode != "base" and not mismatch and s["planned_batches"] < totals["base"]["planned_batches"]
                # Duplicate candidate needs at least one actual deduplicated
                # slot; no aliases means no optimization to test.
                if mode == "full_dedup" and not s["dedup_aliases"]:
                    eligible = False
                print("SAME_FRAME_SCHEDULE",width,mode,"strict_parity_candidate",eligible,dict(s),
                      "labels_equal", labels[mode]==labels["base"],flush=True)
            if frame_stats["frames"] != len(CASES):
                raise RuntimeError("Incomplete frame coverage")


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("archive",type=Path)
    parser.add_argument("--threads",type=int,choices=(1,2,4),default=2)
    args=parser.parse_args()
    main(args.archive,args.threads)
