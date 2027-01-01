#!/usr/bin/env python3
"""Correctness-only native Linux ARM64 ORT4 wait/spin comparison.
No timing, OCR images, model edits, video, raw output, or Android/device claims.
"""
import argparse
import gc
import hashlib
import json
import os
import platform
import time
from collections import Counter
from pathlib import Path

import numpy as np
import yaml

THREADS = 4
KEY = "session.intra_op.allow_spinning"
MODEL_SHA = {
    "rec": "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634",
    "det": "d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e",
    "config": "ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1",
}
CLASSES = 18710
REC_CASES = ((1, 48, 5), (1, 128, 11), (1, 677, 19), (2, 95, 23))
PROFILES = ("default", "off", "off", "default")
REPEATS = 2

def require(cond, msg="Invalid correctness study"):
    if not cond:
        raise RuntimeError(msg)

def rec_input(b, w, seed):
    """Same representative normalized deterministic pattern as prior thread study."""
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

def det_input():
    """Deterministic synthetic [0,255] channel pattern, ImageNet normalization.
    Representative landscape detector dimensions only; not actual preprocessing or frame.
    """
    h, w = 480, 1088
    i = np.arange(3 * h * w, dtype=np.int32)
    x, y, ch = i % w, i // w % h, i // (h * w)
    values = ((x * 37 + y * 23 + ch * 97 + x * y * 7) & 255).astype(np.float32)
    mean = np.asarray([.485, .456, .406], np.float32).reshape(1,3,1,1)
    std = np.asarray([.229, .224, .225], np.float32).reshape(1,3,1,1)
    data = ((values.reshape(1,3,h,w) / np.float32(255)) - mean) / std
    return np.ascontiguousarray(data, dtype=np.float32)

def decode(indices, probabilities, alphabet):
    """Match old CTCDecoder strict first-max, blank/repeat and Double accumulation."""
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

def log_range_rejection(full, kind, context):
    """Only emit closed labels and disjoint aggregate counts for a rejected output."""
    block, profile, case, repeat = context
    tags = {"rec": {f"b{b}w{w}" for b,w,_ in REC_CASES}, "det": {"b1h480w1088"}}
    require(kind in tags and case in tags[kind] and block in range(1, len(PROFILES)+1)
            and profile == PROFILES[block-1] and repeat in range(1, REPEATS+1),
            "Invalid internal range diagnostic context")
    finite = np.isfinite(full)
    negative = finite & (full < np.float32(0))
    above = finite & (full > np.float32(1))
    # Count only: distinguish a one-ULP overshoot and negative subnormal values.
    # They remain invalid; no tolerance, clipping, or exception is introduced.
    one_ulp_high = above & (full <= np.nextafter(np.float32(1), np.float32(2)))
    subnormal_negative = negative & (full > -np.float32(np.finfo(np.float32).tiny))
    print("ORT_SPIN_ARM64_RANGE_REJECTED", json.dumps({
        "block":block,"profile":profile,"kind":kind,"case":case,"repeat":repeat,
        "elements":int(full.size),
        "nonfinite":int(np.count_nonzero(~finite)),
        "nan":int(np.count_nonzero(np.isnan(full))),
        "positive_inf":int(np.count_nonzero(np.isposinf(full))),
        "negative_inf":int(np.count_nonzero(np.isneginf(full))),
        "finite_lt0":int(np.count_nonzero(negative)),
        "finite_gt1":int(np.count_nonzero(above)),
        "finite_gt1_one_ulp":int(np.count_nonzero(one_ulp_high)),
        "finite_lt0_subnormal":int(np.count_nonzero(subnormal_negative)),
    },sort_keys=True),flush=True)

def snapshot(full, data, kind, alphabet, context=None):
    require(full.dtype == np.float32, "Wrong dense output dtype")
    valid = np.isfinite(full).all() and ((0 <= full) & (full <= 1)).all()
    if not valid and context is not None:
        log_range_rejection(full, kind, context)
    require(valid, "Invalid output range")
    # Copy the entire dense float32 tensor to independent host-owned storage.
    # No printed tensor values, hashes of individual outputs, or OCR text.
    owned = np.array(full, dtype=np.float32, order="C", copy=True)
    if kind == "det":
        require(owned.ndim==4 and owned.shape[:2]==(1,1) and
                1<=owned.shape[2]<=data.shape[2] and 1<=owned.shape[3]<=data.shape[3],
                "Unexpected detector output shape")
        return owned, None, None, None
    require(kind == "rec" and owned.ndim == 3 and owned.shape[0] == data.shape[0]
            and 1 <= owned.shape[1] <= 3200 and owned.shape[2] == len(alphabet)+1,
            "Unexpected recognizer output shape")
    idx = owned.argmax(axis=-1)
    probs = np.take_along_axis(owned, idx[...,None], axis=-1)[...,0]
    return owned, idx, probs, decode(idx, probs, alphabet)

def compare(a, b, kind):
    af, ai, ap, ad = a
    bf, bi, bp, bd = b
    require(af.dtype == bf.dtype == np.float32 and af.shape == bf.shape, "Output shape changed")
    dense = int(np.count_nonzero(af.view(np.uint32) != bf.view(np.uint32)))
    counts = {"dense_bits": dense}
    if kind == "rec":
        require(ai.shape == bi.shape and ap.shape == bp.shape and len(ad) == len(bd), "CTC shape changed")
        counts.update({
            "winner_index": int(np.count_nonzero(ai != bi)),
            "winner_probability_bits": int(np.count_nonzero(ap.view(np.uint32) != bp.view(np.uint32))),
            "ctc_text": sum(x[0] != y[0] for x, y in zip(ad,bd)),
            "ctc_confidence_bits": sum(x[1] != y[1] for x, y in zip(ad,bd)),
            "gate": sum(sum(g != h for g,h in zip(x[2],y[2])) for x,y in zip(ad,bd)),
        })
    return counts

def thread_count():
    for line in Path("/proc/self/status").read_text().splitlines():
        if line.startswith("Threads:"):
            return int(line.split()[1])
    raise RuntimeError("Cannot attest native ORT thread pool lifetime")

def wait_pool_release(baseline):
    # Timeout for safe resource lifetime verification only, not a measurement.
    gc.collect()
    end = time.monotonic() + 2.0
    while time.monotonic() < end:
        if thread_count() == baseline:
            return
        time.sleep(.02)
    raise RuntimeError("Worker pool did not return to pre-session thread count")

def config_value(opts):
    try:
        return opts.get_session_config_entry(KEY)
    except RuntimeError as exc:
        # Exact message from pinned ORT1.21.1 Python binding, not arbitrary errors.
        require(str(exc) == "SessionOptions does not have configuration with key: " + KEY,
                "Unexpected config read failure")
        return None

def create_session(model, profile):
    require(profile in ("default","off"))
    opts = ort.SessionOptions()
    opts.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
    opts.intra_op_num_threads = THREADS
    if profile == "off":
        opts.add_session_config_entry(KEY, "0")
    expected = None if profile == "default" else "0"
    require(config_value(opts) == expected, "Requested spin option mismatch")
    sess = ort.InferenceSession(str(model), sess_options=opts, providers=["CPUExecutionProvider"])
    active = sess.get_session_options()
    require(sess.get_providers() == ["CPUExecutionProvider"], "Unexpected execution provider")
    require(active.intra_op_num_threads == THREADS and active.execution_mode == ort.ExecutionMode.ORT_SEQUENTIAL,
            "Wrong active thread mode")
    require(active.graph_optimization_level == ort.GraphOptimizationLevel.ORT_ENABLE_ALL,
            "Unexpected graph optimization")
    require(config_value(active) == expected, "Active spin option mismatch")
    inputs, outputs = sess.get_inputs(), sess.get_outputs()
    require(len(inputs) == len(outputs) == 1 and inputs[0].type == outputs[0].type == "tensor(float)",
            "Pinned model signature changed")
    return sess, inputs[0].name

def case_inputs():
    rec = {f"b{b}w{w}": rec_input(b,w,s) for b,w,s in REC_CASES}
    return {"rec":rec, "det":{"b1h480w1088":det_input()}}

def run_session(model, kind, profile, cases, alphabet, block):
    before = thread_count()
    sess, input_name = create_session(model, profile)
    results = {}
    try:
        for case, data in cases.items():
            observations = []
            for repeat in range(1, REPEATS+1):
                output, = sess.run(None, {input_name: data})
                observations.append(snapshot(output,data,kind,alphabet,(block,profile,case,repeat)))
                del output
            results[case] = observations
    finally:
        del sess
    wait_pool_release(before)
    return results

def run_cases(models, alphabet, cases):
    references = {}
    repeat_refs = {}
    totals = {"rec":Counter(),"det":Counter()}
    breakdown = {}
    calls = 0
    cross_compared = 0
    within_compared = 0
    off_compared = 0
    reference_elements = Counter()
    within_elements = Counter()
    for block, profile in enumerate(PROFILES,1):
        # Only one original det OR rec Session lives at once. Reverse model order
        # on alternating blocks. Check both frozen cross-profile and same-profile repeat.
        for kind in (("rec","det") if block%2 else ("det","rec")):
            observed = run_session(models[kind],kind,profile,cases[kind],alphabet,block)
            require(set(observed)==set(cases[kind]))
            for tag, results in observed.items():
                key = (kind, tag)
                profile_key = (profile, kind, tag)
                require(len(results)==REPEATS)
                counts = Counter()
                within = Counter()
                for value in results:
                    calls += 1
                    if key not in references:
                        require(profile=="default" and block==1)
                        references[key]=value
                    else:
                        cross_compared+=1
                        off_compared+=int(profile=="off")
                        reference_elements[kind]+=value[0].size
                        counts.update(compare(value,references[key],kind))
                    if profile_key not in repeat_refs:
                        repeat_refs[profile_key]=value
                    else:
                        within_compared+=1
                        within_elements[kind]+=value[0].size
                        within.update(compare(value,repeat_refs[profile_key],kind))
                totals[kind].update(counts)
                totals[kind].update({f"within_{k}":v for k,v in within.items()})
                breakdown[(block,profile,kind,tag)] = (counts,within,results[0][0].shape)
    expected_cases = sum(len(cases[k]) for k in ("rec","det"))
    require(calls==len(PROFILES)*expected_cases*REPEATS)
    require(len(references)==expected_cases and len(repeat_refs)==2*expected_cases)
    require(cross_compared==calls-expected_cases and within_compared==calls-2*expected_cases)
    require(off_compared==2*REPEATS*expected_cases)
    for (block,profile,kind,tag),(cross,within,shape) in breakdown.items():
        print("ORT_SPIN_ARM64_CASE", json.dumps({
            "block":block,"profile":profile,"kind":kind,"case":tag,
            "output_shape":shape,"cross_mismatch":dict(cross),"within_profile_mismatch":dict(within),
        },sort_keys=True),flush=True)
    mismatches=sum(sum(c.values()) for c in totals.values())
    print("ORT_SPIN_ARM64_RESULT", json.dumps({
        "threads":THREADS,"profiles":list(PROFILES),"calls":calls,
        "reference_outputs":expected_cases,"reference_comparisons":cross_compared,
        "within_profile_comparisons":within_compared,"off_to_default_comparisons":off_compared,
        "reference_compared_elements":dict(reference_elements),
        "within_profile_compared_elements":dict(within_elements),"rec_mismatch":dict(totals["rec"]),
        "det_mismatch":dict(totals["det"]),"status":"PASS" if mismatches==0 else "REJECTED",
        "correctness_only":True,"session_overlap":False,"output_bits":"all_dense",
    },sort_keys=True),flush=True)
    return mismatches==0

def self_test():
    alpha=["A","B","C","D"]
    data=rec_input(1,8,5)
    x=np.zeros((1,3,5),np.float32)
    x[0,0,1:3]=np.float32(.85)
    x[0,1,0]=1
    x[0,2,2]=np.float32(.9)
    a=snapshot(x,data,"rec",alpha)
    require(a[3][0][0]=="AB")
    require(not any(compare(a,snapshot(x.copy(),data,"rec",alpha),"rec").values()))
    y=x.copy(); y[0,0,4]=np.float32(.01)
    counts=compare(a,snapshot(y,data,"rec",alpha),"rec")
    require(counts["dense_bits"]==1 and counts["winner_probability_bits"]==0 and counts["ctc_text"]==0)
    y=x.copy(); y[0,2,2]=np.nextafter(np.float32(.9),np.float32(0))
    counts=compare(a,snapshot(y,data,"rec",alpha),"rec")
    require(counts["dense_bits"]==1 and counts["winner_probability_bits"]==1)
    near=np.zeros((1,1,5),np.float32); near[0,0,1]=np.float32(.85)
    lower=near.copy(); lower[0,0,1]=np.nextafter(np.float32(.85),np.float32(0))
    require(compare(snapshot(near,data,"rec",alpha),snapshot(lower,data,"rec",alpha),"rec")["gate"]==1)
    y=x.copy(); y[0,0,4]=np.nan
    try:
        snapshot(y,data,"rec",alpha)
    except RuntimeError:
        pass
    else:
        raise RuntimeError("Non-winner NaN was accepted")
    d=np.zeros((1,1,4,8),np.float32)
    d_input=np.zeros((1,3,4,8),np.float32)
    e=d.copy(); e[0,0,0,0]=np.float32(-0)
    e.view(np.uint32)[0,0,0,0]=0x80000000
    require(compare(snapshot(d,d_input,"det",alpha),snapshot(e,d_input,"det",alpha),"det")["dense_bits"]==1)
    # The new diagnostic runs only on an actual range rejection, and prints no
    # tensor values/text or parity marker. A single-ULP >1 still fails.
    import contextlib
    import io
    bad=x.copy()
    bad.flat[:7]=[
        np.nan, np.inf, -np.inf,
        np.nextafter(np.float32(0), np.float32(-1)), np.float32(-.01),
        np.nextafter(np.float32(1), np.float32(2)), np.float32(1.01),
    ]
    ctx=(1,"default","b1w48",2)
    diag_data=rec_input(1,48,5)
    buf=io.StringIO()
    with contextlib.redirect_stdout(buf):
        try:
            snapshot(bad,diag_data,"rec",alpha,ctx)
        except RuntimeError as exc:
            require(str(exc)=="Invalid output range","Wrong range rejection")
        else:
            raise RuntimeError("Range diagnostic accepted invalid output")
    lines=buf.getvalue().splitlines()
    require(len(lines)==1 and lines[0].startswith("ORT_SPIN_ARM64_RANGE_REJECTED "))
    details=json.loads(lines[0].split(" ",1)[1])
    require(details=={
        "block":1,"profile":"default","kind":"rec","case":"b1w48","repeat":2,
        "elements":15,"nonfinite":3,"nan":1,"positive_inf":1,"negative_inf":1,
        "finite_lt0":2,"finite_gt1":2,"finite_gt1_one_ulp":1,"finite_lt0_subnormal":1,
    })
    clean=io.StringIO()
    with contextlib.redirect_stdout(clean):
        snapshot(x,diag_data,"rec",alpha,ctx)
    require(clean.getvalue()=="","Unexpected range diagnostic on valid output")
    # A sole +1 ULP off-profile detector output also fails, with distinct labels.
    bad_det=d.copy()
    bad_det[0,0,0,0]=np.nextafter(np.float32(1),np.float32(2))
    det_buf=io.StringIO()
    with contextlib.redirect_stdout(det_buf):
        try:
            snapshot(bad_det,d_input,"det",alpha,(2,"off","b1h480w1088",1))
        except RuntimeError as exc:
            require(str(exc)=="Invalid output range")
        else:
            raise RuntimeError("One-ULP detector overshoot was accepted")
    det_lines=det_buf.getvalue().splitlines()
    require(len(det_lines)==1 and det_lines[0].startswith("ORT_SPIN_ARM64_RANGE_REJECTED "))
    det_details=json.loads(det_lines[0].split(" ",1)[1])
    require(det_details["kind"]=="det" and det_details["profile"]=="off" and
            det_details["finite_gt1"]==det_details["finite_gt1_one_ulp"]==1 and
            det_details["nonfinite"]==det_details["finite_lt0"]==0 and
            det_details["elements"]==d.size)
    print("ORT_SPIN_ARM64_SELF_TEST PASS",flush=True)

def native_host():
    arch=platform.machine()
    affinity=len(os.sched_getaffinity(0))
    cpu_count=os.cpu_count()
    print("ORT_SPIN_ARM64_HOST",json.dumps({
        "arch":arch,"logical_cpus":cpu_count,"affinity_cpus":affinity,
        "fixed_threads":THREADS,"no_speed_comparison":True,
    },sort_keys=True),flush=True)
    require(arch=="aarch64" and platform.system()=="Linux","Requires true native Linux AArch64")
    global ort
    import onnxruntime as ort
    require(ort.__version__=="1.21.1" and np.__version__=="1.26.4" and yaml.__version__=="6.0.2","Wrong dependencies")
    libs=sorted((Path(ort.__file__).parent/"capi").glob("*.so*"))
    require(any("onnxruntime_pybind11_state" in f.name for f in libs))
    for f in libs:
        with f.open("rb") as h:
            head=h.read(20)
        require(head[:6]==bytes((127,69,76,70,2,1)) and int.from_bytes(head[18:20],"little")==183,
                "ORT native binary is not ELF64 AArch64")
        print("ORT_SPIN_ARM64_ELF",f.name,"machine=183",flush=True)

if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("rec",type=Path,nargs="?")
    p.add_argument("det",type=Path,nargs="?")
    p.add_argument("config",type=Path,nargs="?")
    p.add_argument("--self-test",action="store_true")
    a=p.parse_args()
    self_test()
    if a.rec is not None and a.det is not None and a.config is not None:
        native_host()
        models={"rec":a.rec,"det":a.det}
        for kind,f in (*models.items(),("config",a.config)):
            require(hashlib.sha256(f.read_bytes()).hexdigest()==MODEL_SHA[kind],"Model/config SHA mismatch")
        alpha=yaml.safe_load(a.config.read_text(encoding="utf8"))["PostProcess"]["character_dict"]
        if alpha[-1]!=" ":
            alpha.append(" ")
        require(len(alpha)+1==CLASSES,"Wrong alphabet")
        cases=case_inputs()
        passed=run_cases(models,alpha,cases)
        for kind,entries in case_inputs().items():
            for tag,data in entries.items():
                require(np.array_equal(data.view(np.uint32),cases[kind][tag].view(np.uint32)),"Input changed")
        if not passed:
            raise SystemExit("Spin config exact parity rejected; no model/runtime change")
        print("ORT_SPIN_ARM64_CORRECTNESS_ONLY PASS",flush=True)
    elif not a.self_test:
        raise SystemExit("Supply pinned rec, det, config or --self-test")
