"""Verify full diagnostic candidate vs split tail on three frozen Linux JPEG fixtures."""
from hashlib import sha256
from pathlib import Path
import sys
from zipfile import ZipFile

import numpy as np
import onnxruntime as ort

from tools.diagnostics.replay_invalid_only_detector import ARCHIVE, MODEL, FRAMES, preprocess, run_twice
from tools.diagnostics.sigmoid_invalid_only_hypothesis import paired_output, measure_block

MODELS={
    "inference.onnx":MODEL,
    "pre.onnx":"5764b08bf05b098ed82d3f9895a51669089f48f904bf50d0b5279130d588d996",
    "conditional-tail.onnx":"915ee79c00c194b07a8b0806babd7d7b570f5a627871743ec991d2653181c0f4",
    "candidate.onnx":"929c56a377baf3c1980a6bdcbf6d5ac0beece38cde287e2823543237e830d4f3",
}


def comparison(logits,old,saved,split,full):
    if not(full.shape==split.shape) or full.dtype!=np.float32 or split.dtype!=np.float32:
        raise ValueError("Unexpected full/split shape or type")
    if not (np.isfinite(full).all() and np.isfinite(split).all()):
        raise ValueError("Nonfinite diagnostic output")
    result=measure_block(logits,old,saved,full)
    result["full_vs_split_candidate"]=int((full.view(np.uint32)!=split.view(np.uint32)).sum())
    failed=any(result[k] for k in ("dual_base_bit_diff","in_range_bit_diff","candidate_out",
           "old_invalid_unchanged","full_vs_split_candidate","live_mask020_diff","live_numeric045_diff"))
    return result,"HYPOTHESIS_REJECTED" if failed else "OFFLINE_FULL_GRAPH_PARITY_ONLY"


def main(archive,root):
    if ort.__version__!="1.21.1":
        raise RuntimeError("Wrong runtime")
    if archive.stat().st_size!=ARCHIVE[0] or sha256(archive.read_bytes()).hexdigest()!=ARCHIVE[1]:
        raise ValueError("Wrong archive")
    if {p.name for p in root.iterdir()}!=set(MODELS):
        raise ValueError("Unexpected model file set")
    opts=ort.SessionOptions();opts.intra_op_num_threads=4
    sessions=[]
    for name,digest in MODELS.items():
        raw=(root/name).read_bytes()
        if sha256(raw).hexdigest()!=digest:
            raise ValueError("Pinned graph mismatch")
        sessions.append(ort.InferenceSession(raw,opts,providers=["CPUExecutionProvider"]))
    old,pre,dual,new=sessions
    with ZipFile(archive) as z:
        if len(set(z.namelist()))!=len(z.namelist()):
            raise ValueError("Duplicate archive members")
        for i,(name,size,sha) in enumerate(FRAMES):
            raw=z.read(name)
            if len(raw)!=size or sha256(raw).hexdigest()!=sha:
                raise ValueError("Wrong frozen JPEG")
            x=preprocess(raw)
            original=run_twice(old,x);logits=run_twice(pre,x)
            saved,split=paired_output(dual,logits,logits.size)
            candidate=run_twice(new,x)
            result,verdict=comparison(logits,original,saved,split,candidate)
            print("LINUX_FULL_GRAPH",i,verdict,result,
                  "ORIGINAL_RANGE_REJECTED" if result["base_out"] else "ORIGINAL_SAMPLE_IN_RANGE",flush=True)
    print("NO_DEPLOYMENT", "Linux approximate preprocessing, no OCR or phone timing")


if __name__=="__main__":
    main(*map(Path,sys.argv[1:3]))
