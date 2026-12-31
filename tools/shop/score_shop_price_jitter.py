"""Sensitivity of trial-price crop to marked-name/pitch jitter, one recording.
Offline model only; coordinate perturbations are hypothetical, not Android OCR boxes.
"""
import hashlib
import math
import sys
from collections import Counter
from pathlib import Path
from zipfile import ZipFile
import numpy as np
import onnxruntime as ort
import yaml
from score_shop_ocr import ARCHIVE, CASES, scaled_image, recognize
from score_shop_holdout import ARCHIVE as DENSE, CASES as HOLDOUT

# Two ROI options. Do not adopt a wider crop if it introduces false evidence.
PROFILES={"current":(.78,.89),"wider":(.75,.91),"shifted_right":(.805,.915)}
JITTER={"nominal":(0,0,0),"left_up":(-6,-3,-2),"right_down":(6,3,2),
        "left_down":(-6,3,2),"right_up":(6,-3,-2)}

def candidate_crop(im,width,slot,profile,perturb):
    # Native left/name-center labels from the same recording. Do not use
    # these in app calibration. Perturb left, vertical center and spacing.
    dx,dy,pitch_error=perturb
    pitch=257+pitch_error
    name_left=292+257*slot+dx
    cy=310+dy
    halfheight=21.6 # 0.9 * manually observed 24px label height
    scale=width/1600
    x0=math.floor((name_left+profile[0]*pitch)*scale)
    x1=math.ceil((name_left+profile[1]*pitch)*scale)
    y0=math.floor((cy-halfheight)*scale)
    y1=math.ceil((cy+halfheight)*scale)
    if not(0<=x0<x1<=im.shape[1] and 0<=y0<y1<=im.shape[0]):
        raise ValueError("hypothetical label crop out of bounds")
    return np.ascontiguousarray(im[y0:y1,x0:x1,::-1])

def main(a,b):
    for p,digest in [(a,ARCHIVE),(b,DENSE)]:
        if hashlib.sha256(p.read_bytes()).hexdigest()!=digest:
            raise SystemExit("Expected pinned archives")
    rec=Path("app/src/main/assets/models/rec")
    alphabet=yaml.safe_load((rec/"inference.yml").read_text(encoding="utf-8"))["PostProcess"]["character_dict"]
    if alphabet[-1]!=" ":alphabet.append(" ")
    opts=ort.SessionOptions();opts.intra_op_num_threads=2
    session=ort.InferenceSession(str(rec/"inference.onnx"),opts,providers=["CPUExecutionProvider"])
    with ZipFile(a) as first,ZipFile(b) as second:
        # 1280 is the actual app's standard upper capture width. 640 intentionally
        # excluded from test purchase after the previous observed price failures.
        width=1280
        stats={(p,j):Counter() for p in PROFILES for j in JITTER}
        robust={p:Counter() for p in PROFILES}
        fallback_stats={j:Counter() for j in JITTER}
        fallback_robust=Counter()
        for z,cases in [(first,CASES),(second,HOLDOUT)]:
            for folder,i,kind,slots in cases:
                im=scaled_image(z,folder,i,width)
                for k,label in enumerate(slots):
                    outputs={}
                    for p,profile in PROFILES.items():
                        all_agree=True;any_wrong=False
                        for j,perturb in JITTER.items():
                            text,conf=recognize(session,alphabet,candidate_crop(im,width,k,profile,perturb))
                            reliable=.90<=conf<=1. and len(text)==1 and text in "1234567"
                            outputs[p,j]=(text,reliable)
                            row=stats[p,j]
                            if label is None:
                                row["negative"]+=1
                                row["negative_digit"]+=int(reliable)
                                continue
                            row["labels"]+=1
                            agrees=reliable and text==str(label[1])
                            wrong=reliable and not agrees
                            row["agree" if agrees else "wrong" if wrong else "uncertain"]+=1
                            all_agree &= agrees
                            any_wrong |= wrong
                        if label is not None:
                            robust[p]["labels"]+=1
                            robust[p]["all_jitters_agree"]+=int(all_agree)
                            robust[p]["any_jitter_wrong"]+=int(any_wrong)
                    fallback_all=True
                    fallback_wrong=False
                    for j in JITTER:
                        first,good=outputs["current",j]
                        chosen,reliable=outputs["current",j] if good else outputs["shifted_right",j]
                        row=fallback_stats[j]
                        row["second_reads"]+=int(not good)
                        if label is None:
                            row["negative"]+=1
                            row["negative_digit"]+=int(reliable)
                            continue
                        row["labels"]+=1
                        agrees=reliable and chosen==str(label[1])
                        wrong=reliable and not agrees
                        row["agree" if agrees else "wrong" if wrong else "uncertain"]+=1
                        fallback_all &= agrees
                        fallback_wrong |= wrong
                    if label is not None:
                        fallback_robust["labels"]+=1
                        fallback_robust["all_jitters_agree"]+=int(fallback_all)
                        fallback_robust["any_jitter_wrong"]+=int(fallback_wrong)
        for j,row in fallback_stats.items():print("PRICE_JITTER_FALLBACK",width,j,dict(row))
        print("PRICE_JITTER_FALLBACK_ROBUST",width,dict(fallback_robust))
        for (p,j),row in stats.items():print("PRICE_JITTER",width,p,j,dict(row))
        for p,counts in robust.items():print("PRICE_JITTER_ROBUST",width,p,dict(counts))
        if any(r["labels"]!=64 or r["negative"]!=36 for r in stats.values()):
            raise RuntimeError("Incomplete annotated coverage")
if __name__=="__main__":
    main(*map(Path,sys.argv[1:3]))
