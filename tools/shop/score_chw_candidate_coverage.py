#!/usr/bin/env python3
"""Measure layout-only CHW candidate's eligible real crop shapes. No OCR text/images."""
import hashlib
import argparse
from pathlib import Path
from collections import Counter
from zipfile import ZipFile
import onnxruntime as ort
from score_full_frame_roi import CASES,SHA,detect
from score_shop_ocr import scaled_image
from replay_recognition_scheduling import prepare,schedule
from score_full_frame_compact_ctc import MODEL_SHA


def eligible(batch, width):
    # Mirror RecognitionChwPacking.canUse; no scoring or action changes.
    return width > 0 and ((batch == 1 and width <= 64) or (2 <= batch <= 4 and width <= 320))


def main(p):
    if hashlib.sha256(p.read_bytes()).hexdigest()!=SHA:
        raise ValueError("Pinned archive required")
    m=Path("app/src/main/assets/models")
    if not all(hashlib.sha256((m/x).read_bytes()).hexdigest()==s for x,s in MODEL_SHA.items()):
        raise ValueError("Pinned model/config required")
    opts=ort.SessionOptions()
    opts.intra_op_num_threads=2
    det=ort.InferenceSession(str(m/"det/inference.onnx"),opts,providers=["CPUExecutionProvider"])
    with ZipFile(p) as z:
        for width in (1280,1600):
            out=Counter()
            for folder,n,*_ in CASES:
                bgr=scaled_image(z,folder,n,width)[:,:,::-1].copy()
                entries=prepare(bgr,detect(det,bgr))
                groups,_,_=schedule(entries,"base")
                if sum(map(len,groups)) != len(entries):
                    raise ValueError("Incomplete groups")
                for group in groups:
                    w=entries[group[0]][3].shape[-1]
                    b=len(group)
                    out["groups"]+=1
                    out["lines"]+=b
                    out["max_width"]=max(out["max_width"],w)
                    if eligible(b,w):
                        out["safe_groups"]+=1
                        out["safe_lines"]+=b
                        out["avoided_channel_heap_bytes"]+=(b-1)*3*48*w*4
                        out["avoided_native_split_logical_bytes"]+=b*3*48*w*4
            print("CHW_ACTUAL_SHAPES",width,dict(out),flush=True)


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("archive",type=Path)
    main(parser.parse_args().archive)
