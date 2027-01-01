#!/usr/bin/env python3
"""Offline native Linux ARM64 recognizer intra-op profile screen (no game or video).
Only anonymous fixed-shape counts and timing aggregates. Never deploys a model.
"""
import argparse
import gc
import hashlib
import itertools
import json
import os
import platform
import statistics
import time
from collections import Counter
from pathlib import Path

import numpy as np
import onnxruntime as ort
import yaml

MODEL_SHA = "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634"
CONFIG_SHA = "ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1"
CLASSES = 18710
THREADS = (1, 2, 4)
CASES = ((1, 48, 5), (1, 128, 11), (1, 677, 19), (2, 95, 23))
ORDERS = tuple(itertools.permutations(THREADS))
WARM = 3
MEASURE = 6
BASE = 4

def need(cond, msg="Invalid study"):
    if not cond:
        raise RuntimeError(msg)

def input_for(b, w, seed):
    # Exact corresponding synthetic pattern from ReplayCompactOrtBenchmark.kt.
    i = np.arange(b * 3 * 48 * w, dtype=np.int32)
    x, y, ch, row = i % w, i // w % 48, i // (48 * w) % 3, i // (3 * 48 * w)
    p = (x * 37 + y * 23 + ch * 97 + row * 61 + seed * 43 + x * y * 7) & 255
    data = np.where(
        (y < 5) | (y > 42),
        np.where((row + seed) % 2 == 0, 1, -1),
        np.where((x // 9 + y // 7 + row + ch) % 3 == 0, np.where(x % 4 == 0, -1, 1),
                 p.astype(np.float32) / np.float32(127.5) - np.float32(1))
    ).astype(np.float32)
    return np.ascontiguousarray(data.reshape(b, 3, 48, w))

def decode(indices, probabilities, alphabet):
    # Same strict first-max, repeat/blank behavior and ordered Double accumulation
    # followed by Float cast as production CTCDecoder.kt. No text is logged.
    lines = []
    gates = (np.float32(.85), np.float32(.90))
    for classes, probs in zip(indices, probabilities):
        text, total, count, prev = [], 0.0, 0, -1
        for idx, p in zip(classes, probs):
            idx = int(idx)
            if idx != 0 and idx != prev:
                text.append(alphabet[idx - 1])
                total += float(p)
                count += 1
            prev = idx
        confidence = np.float32(total / count if count else 0.0)
        lines.append(("".join(text), int(confidence.view(np.uint32)),
                      tuple(bool(g <= confidence <= np.float32(1)) for g in gates)))
    return tuple(lines)

def snapshot(full, batch, alphabet):
    classes = len(alphabet) + 1
    need(full.dtype == np.float32 and full.ndim == 3, "Wrong dense output dtype or rank")
    need(full.shape[0] == batch and 1 <= full.shape[1] <= 3200 and full.shape[2] == classes, "Wrong dense shape")
    need(np.isfinite(full).all() and ((0 <= full) & (full <= 1)).all(), "Invalid dense Softmax output")
    indices = full.argmax(axis=-1)
    probs = np.take_along_axis(full, indices[..., None], axis=-1)[..., 0]
    return indices.copy(), probs.copy(), decode(indices, probs, alphabet)

def compare(actual, reference):
    ai, ap, ad = actual
    bi, bp, bd = reference
    need(ai.shape == bi.shape and ap.shape == bp.shape and len(ad) == len(bd), "Reference shape changed")
    return {
        "winner_index": int(np.count_nonzero(ai != bi)),
        "winner_probability_bits": int(np.count_nonzero(ap.view(np.uint32) != bp.view(np.uint32))),
        "ctc_text": sum(a[0] != b[0] for a, b in zip(ad, bd)),
        "ctc_confidence_bits": sum(a[1] != b[1] for a, b in zip(ad, bd)),
        "gate": sum(sum(x != y for x, y in zip(a[2], b[2])) for a, b in zip(ad, bd)),
    }

def proc_thread_count():
    for line in Path("/proc/self/status").read_text().splitlines():
        if line.startswith("Threads:"):
            return int(line.split()[1])
    raise RuntimeError("Cannot attest isolated native ORT thread pool lifetime")

def effective_cpu_capacity():
    affinity = len(os.sched_getaffinity(0))
    base = Path("/sys/fs/cgroup")
    # Check cgroup v2 root and all known ancestors of our own cgroup.
    paths = {base}
    for line in Path("/proc/self/cgroup").read_text().splitlines():
        parts = line.split(":", 2)
        if len(parts) == 3 and parts[:2] == ["0", ""]:
            child = (base / parts[2].lstrip("/")).resolve()
            if child != base and base in child.parents:
                paths.update(p for p in (child, *child.parents) if p == base or base in p.parents)
    quotas = []
    for p in paths:
        f = p / "cpu.max"
        if f.is_file():
            quota, period = f.read_text().split()
            if quota != "max":
                quotas.append(int(quota) / int(period))
    return affinity, min([float(affinity), *quotas]), len(quotas)

def create_session(model, threads):
    opts = ort.SessionOptions()
    opts.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
    opts.intra_op_num_threads = threads
    # Match current EngineConfig/ORTSessionManager's default sequential mode,
    # default spinning and one per-Session thread pool. No session overlap.
    sess = ort.InferenceSession(str(model), sess_options=opts, providers=["CPUExecutionProvider"])
    need(sess.get_providers() == ["CPUExecutionProvider"], "Unexpected execution provider")
    need(sess.get_session_options().intra_op_num_threads == threads, "Unexpected intra-op profile")
    need(sess.get_session_options().execution_mode == ort.ExecutionMode.ORT_SEQUENTIAL, "Unexpected execution mode")
    inputs, outputs = sess.get_inputs(), sess.get_outputs()
    need(len(inputs) == len(outputs) == 1, "Unexpected pinned model signature")
    need(inputs[0].type == outputs[0].type == "tensor(float)", "Unexpected model types")
    return sess, inputs[0].name

def measure_once(sess, input_name, tensor, batch, alphabet):
    # Includes CPU native run + Python wrapper returning NumPy output; not ART.
    start_cpu = time.process_time_ns()
    start_wall = time.perf_counter_ns()
    full, = sess.run(None, {input_name: tensor})
    elapsed = time.perf_counter_ns() - start_wall
    cpu = time.process_time_ns() - start_cpu
    need(elapsed > 0 and cpu >= 0, "Invalid timing")
    # Full range/winner checks and CTC are deliberately outside timing.
    return elapsed, cpu, snapshot(full, batch, alphabet)

def wait_no_pool(baseline):
    gc.collect()
    end = time.monotonic() + 2.0
    while time.monotonic() < end:
        if proc_thread_count() == baseline:
            return
        time.sleep(.02)
    raise RuntimeError("ORT worker pool did not return to pre-session thread count; inconclusive")

def frozen_reference(model, alphabet, inputs):
    before = proc_thread_count()
    sess, name = create_session(model, BASE)
    refs = {}
    try:
        for c, data in inputs.items():
            _, _, refs[c] = measure_once(sess, name, data, c[0], alphabet)
    finally:
        del sess
    wait_no_pool(before)
    return refs

def profile_block(model, alphabet, inputs, refs, threads, case_order):
    before = proc_thread_count()
    sess, name = create_session(model, threads)
    results = {}
    try:
        for c in case_order:
            wall, cpu = [], []
            mismatch = Counter()
            mismatched_samples = 0
            for r in range(WARM + MEASURE):
                a, p, observed = measure_once(sess, name, inputs[c], c[0], alphabet)
                counts = compare(observed, refs[c])
                mismatch.update(counts)
                mismatched_samples += int(any(counts.values()))
                if threads == BASE:
                    need(not any(counts.values()), "Repeated 4-thread baseline no longer bit-stable")
                if r >= WARM:
                    wall.append(a)
                    cpu.append(p)
            need(len(wall) == len(cpu) == MEASURE)
            results[c] = {
                "wall": wall, "cpu": cpu, "mismatch": dict(mismatch),
                "mismatched_samples": mismatched_samples,
            }
    finally:
        del sess
    wait_no_pool(before)
    return results

def p90(xs):
    return sorted(xs)[(9 * len(xs) + 9) // 10 - 1]

def report(study):
    def shape(c):
        return f"b{c[0]}w{c[1]}"
    summaries = {}
    for n, block in enumerate(study, 1):
        for t in THREADS:
            for c in CASES:
                r = block[t][c]
                wall, cpu = r["wall"], r["cpu"]
                med, tail = statistics.median(wall), p90(wall)
                summaries[(n, t, c)] = (med, tail)
                print("REC_THREADS_BLOCK", json.dumps({
                    "block": n, "threads": t, "shape": shape(c),
                    "warm": WARM, "measured": MEASURE, "ns_median": int(med),
                    "ns_p90": tail, "cpu_ns_median": int(statistics.median(cpu)),
                    "mismatched_samples": r["mismatched_samples"], **r["mismatch"],
                }, sort_keys=True), flush=True)
    for t in (1, 2):
        for c in CASES:
            base = [summaries[(n, BASE, c)] for n in range(1, len(study)+1)]
            cand = [summaries[(n, t, c)] for n in range(1, len(study)+1)]
            ratios = [x[0] / y[0] for x, y in zip(cand, base)]
            saving = statistics.median(y[0] - x[0] for x, y in zip(cand, base))
            wins = sum(x[0] < y[0] for x, y in zip(cand, base))
            tail_ok = sum(x[1] * 100 <= y[1] * 105 for x, y in zip(cand, base))
            base_drift = max(x[0] for x in base) / min(x[0] for x in base)
            cand_drift = max(x[0] for x in cand) / min(x[0] for x in cand)
            bad = sum(block[t][c]["mismatched_samples"] for block in study)
            ratio = statistics.median(ratios)
            signal = (bad == 0 and ratio <= .85 and saving >= 250_000 and wins >= 5 and
                      tail_ok >= 5 and base_drift <= 1.35 and cand_drift <= 1.35)
            print("REC_THREADS_PAIRED", json.dumps({
                "shape": shape(c), "threads": t, "baseline_threads": BASE,
                "blocks": len(study), "paired_median_ratio": round(ratio, 4),
                "paired_saving_median_ns": int(saving), "block_wins": wins,
                "blocks_tail_within_1p05": tail_ok, "baseline_drift_ratio": round(base_drift, 4),
                "candidate_drift_ratio": round(cand_drift, 4), "mismatched_samples": bad,
                "screen": "FOLLOWUP_ONLY" if signal else ("REJECT_PARITY" if bad else "INCONCLUSIVE"),
            }, sort_keys=True), flush=True)

def run(model, config):
    need(platform.machine() == "aarch64" and platform.system() == "Linux", "Requires real Linux AArch64 runner")
    need(ort.__version__ == "1.21.1" and np.__version__ == "1.26.4" and yaml.__version__ == "6.0.2", "Wrong dependency versions")
    affinity, capacity, known = effective_cpu_capacity()
    need(capacity >= 4, "Insufficient effective CPU quota/affinity; no comparable 4-thread study")
    native = Path(ort.__file__).parent / "capi"
    library = next(iter(native.glob("onnxruntime_pybind11_state*.so")), None)
    need(library is not None)
    with library.open("rb") as f:
        head = f.read(20)
    need(head[:6] == bytes((127, 69, 76, 70, 2, 1)) and int.from_bytes(head[18:20], "little") == 183,
         "ORT host shared library is not ELF64 AArch64")
    need(hashlib.sha256(model.read_bytes()).hexdigest() == MODEL_SHA, "Pinned model mismatch")
    need(hashlib.sha256(config.read_bytes()).hexdigest() == CONFIG_SHA, "Pinned config mismatch")
    alphabet = yaml.safe_load(config.read_text(encoding="utf8"))["PostProcess"]["character_dict"]
    if alphabet[-1] != " ":
        alphabet.append(" ")
    need(len(alphabet) + 1 == CLASSES, "Wrong dictionary")

    inputs = {c: input_for(*c) for c in CASES}
    refs = frozen_reference(model, alphabet, inputs)
    study = []
    for n, order in enumerate(ORDERS):
        # Alternate/rotate shape order across blocks; within each block thread
        # profiles see exactly same shape sequence. All six profile permutations.
        base_order = CASES if n % 2 == 0 else CASES[::-1]
        k = n % len(CASES)
        case_order = base_order[k:] + base_order[:k]
        block = {}
        for t in order:
            block[t] = profile_block(model, alphabet, inputs, refs, t, case_order)
        study.append(block)
    for c, data in inputs.items():
        need(np.array_equal(data.view(np.uint32), input_for(*c).view(np.uint32)), "Input changed")
    need(len(study) == 6 and all(set(block) == set(THREADS) for block in study))
    print("REC_THREADS_HOST", json.dumps({
        "arch":"aarch64", "ort":ort.__version__, "affinity_cpus":affinity,
        "effective_cpus":capacity, "finite_cpu_quota_controls":known,
        "session_overlap":False, "thread_pools_returned":True,
    }, sort_keys=True), flush=True)
    for c in CASES:
        print("REC_THREADS_SHAPE", json.dumps({
            "batch":c[0], "width":c[1], "time_steps":refs[c][0].shape[1],
            "winner_steps":refs[c][0].size,
        }, sort_keys=True), flush=True)
    report(study)
    print("REC_THREADS_STUDY_COMPLETE", json.dumps({
        "blocks":len(study), "profiles":len(THREADS), "shapes":len(CASES),
        "reference_runs":len(CASES), "warmup_runs":len(study)*len(THREADS)*len(CASES)*WARM,
        "measured_runs":len(study)*len(THREADS)*len(CASES)*MEASURE,
        "baseline_parity":True, "result_is_linux_arm64_not_android":True,
    }, sort_keys=True), flush=True)

def self_test():
    alpha = ["A", "B", "C", "D"]
    x = np.zeros((1, 5, 5), np.float32)
    x[0,0,1:3] = np.float32(.9)
    x[0,1,1] = np.float32(.85)
    x[0,2,0] = 1
    x[0,3,1] = np.float32(.9)
    x[0,4,2] = np.float32(.9)
    ref = snapshot(x, 1, alpha)
    need(ref[2][0][0] == "AAB")
    need(not any(compare(snapshot(x.copy(), 1, alpha), ref).values()))
    y = x.copy()
    y[0,3,1] = np.nextafter(np.float32(.9), np.float32(1))
    need(compare(snapshot(y, 1, alpha), ref)["winner_probability_bits"] == 1)
    y = x.copy()
    y[0,0,1] = np.float32(.89)
    need(compare(snapshot(y, 1, alpha), ref)["winner_index"] == 1)
    y = x.copy()
    y[0,4,4] = np.nan
    try:
        snapshot(y, 1, alpha)
    except RuntimeError:
        pass
    else:
        raise RuntimeError("Non-winning NaN was accepted")
    near = np.zeros((1, 1, 5), np.float32)
    near[0,0,1] = np.float32(.85)
    lower = near.copy(); lower[0,0,1] = np.nextafter(np.float32(.85), np.float32(0))
    need(compare(snapshot(lower,1,alpha), snapshot(near,1,alpha))["gate"] == 1)
    print("REC_THREADS_SELF_TEST PASS", flush=True)

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("model", type=Path, nargs="?")
    parser.add_argument("config", type=Path, nargs="?")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    self_test()
    if args.model is not None and args.config is not None:
        run(args.model, args.config)
    elif not args.self_test:
        raise SystemExit("Supply pinned rec model + config or --self-test")
