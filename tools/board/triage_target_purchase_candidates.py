"""Offline dense 1Hz target-card triage. Not identity training or purchase proof."""
import csv
import json
import math
import sys
from collections import Counter
from functools import lru_cache
from hashlib import sha256
from pathlib import Path
from zipfile import ZipFile

import numpy as np
import onnxruntime as ort
import yaml
from PIL import Image

# Use already validated recognition-only crop mirror; no model generation.
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"hud"))
from score_ocr import recognize
from triage_dense_purchase import DIGEST,describe,diff

TARGETS={"巴德","加里奥"}
REC_HASH="5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634"
ALPH_HASH="ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1"
PREVIOUS=(397,558,598,983,987,1207,1310,1346,1706)
BARD_WINDOW=1104


def is_open(states):
    return states.count("card")>=1 and states.count("unknown")<=1


def crop(im,slot,field):
    if field=="gold":
        return im[247:266,590:624,::-1].copy()
    offset=257*slot
    x0,x1=((284+offset,435+offset) if field=="name" else (492+offset,519+offset))
    return np.ascontiguousarray(im[115:133,math.floor(.4*x0):math.ceil(.4*x1),::-1])


def integer(text,confidence,minimum=.90):
    # High confidence only, no inferred gold, no best-effort parsing.
    return int(text) if text and text.isascii() and text.isdecimal() and minimum<=confidence<=1 else None


def main(archive,rec_dir):
    if sha256(archive.read_bytes()).hexdigest()!=DIGEST:
        raise SystemExit("Pinned dense timeline required")
    model=rec_dir/"inference.onnx"
    alphabet_path=rec_dir/"inference.yml"
    if sha256(model.read_bytes()).hexdigest()!=REC_HASH or sha256(alphabet_path.read_bytes()).hexdigest()!=ALPH_HASH:
        raise SystemExit("Pinned original recognition model required")
    alphabet=yaml.safe_load(alphabet_path.read_text(encoding="utf-8"))["PostProcess"]["character_dict"]
    if alphabet[-1]!=" ":alphabet.append(" ")
    opts=ort.SessionOptions();opts.intra_op_num_threads=2
    session=ort.InferenceSession(str(model),opts,providers=["CPUExecutionProvider"])
    counts=Counter();seen=Counter();candidate_rows=[]
    @lru_cache(maxsize=2048)
    def recog(h,w,data):
        a=np.frombuffer(data,dtype=np.uint8).reshape(h,w,3)
        return recognize(session,alphabet,a.copy())
    def read_crop(a,slot,field):
        p=crop(a,slot,field)
        return recog(p.shape[0],p.shape[1],p.tobytes())
    with ZipFile(archive) as z:
        rows=list(csv.DictReader(z.read("frame-index.csv").decode().splitlines()))
        if len(rows)!=1933 or any(int(row["timestamp_seconds"])!=i for i,row in enumerate(rows)):
            raise RuntimeError("Invalid timeline index")
        prev=None
        for sheet_idx in range(1,122):
            with z.open(f"sheets/dense-{sheet_idx:03}.jpg") as s, Image.open(s) as sheet:
                a=np.asarray(sheet.convert("RGB"))
            if a.shape[:2]!=(1520,2560):
                raise RuntimeError("Invalid sheet dimensions")
            for tile in range(16):
                sec=(sheet_idx-1)*16+tile
                if sec>=len(rows):break
                im=a[(tile//4)*380:(tile//4)*380+288,(tile%4)*640:(tile%4+1)*640]
                now=describe(im)
                counts["frames"]+=1
                # Scan every visually card-like slot, not just the earlier 7+30
                # transition shortlist. Card state only gates OCR workload.
                recognized=[]
                if is_open(now[0]):
                    counts["open_frames"]+=1
                    for slot,state in enumerate(now[0]):
                        if state!="card":continue
                        counts["card_like_slots"]+=1
                        name,nc=read_crop(im,slot,"name")
                        if name not in TARGETS:continue
                        price,pc=read_crop(im,slot,"price")
                        recognized.append((slot,name,nc,price,pc))
                        seen[name]+=1
                        counts["target_name_90"]+=int(.90<=nc<=1)
                        counts["target_name_85"]+=int(.85<=nc<=1)
                if prev is not None and prev[2]:
                    before_img,before,labels=prev
                    # Keep all exact name OCR hits as candidate search leads,
                    # but only high-confidence numbers support debit comparison.
                    for slot,name,nc,price,pc in labels:
                        p=integer(price,pc);g0=integer(*read_crop(before_img,0,"gold"));g1=integer(*read_crop(im,0,"gold"))
                        debit=None if g0 is None or g1 is None else g0-g1
                        bdiff=[diff(x,y) for x,y in zip(before[2],now[2])]
                        ranked=sorted(range(9),key=lambda k:bdiff[k],reverse=True)
                        target=diff(before[1][slot],now[1][slot])
                        others=max(diff(before[1][k],now[1][k]) for k in range(5) if k!=slot)
                        if is_open(now[0]) and now[0][slot]=="dark" and target>20 and others<20:
                            mode="isolated_slot_dark"
                        elif not is_open(now[0]):
                            mode="panel_closes_or_unreadable"
                        elif target>20:
                            mode="changed_card_or_refresh"
                        else:
                            mode="unchanged"
                        # Rank, not label. Text confidence below .90 kept only as
                        # uncertain search leads, never considered verified.
                        changed=round(bdiff[ranked[0]],1)
                        gap=round(bdiff[ranked[0]]-bdiff[ranked[1]],1)
                        exact_debit=p is not None and debit==p and debit>0
                        if mode!="unchanged" or exact_debit:
                            candidate_rows.append({
                                "before":sec-1,"after":sec,"slot":slot+1,"target":name,
                                "name_conf":round(nc,4),"price":p,"price_conf":round(pc,4),
                                "gold_before":g0,"gold_after":g1,"debit_equal_price":exact_debit,
                                "mode":mode,"target_art_change":round(target,1),"other_art_change":round(others,1),
                                "bench_change_slot":ranked[0]+1,"bench_pixel_change":changed,"bench_gap":gap,
                                "previous_window":any(abs((sec-1)-s)<=2 for s in PREVIOUS+(BARD_WINDOW,)),
                            })
                prev=(im.copy(),now,recognized)
    print("coverage",dict(counts),dict(seen),"candidates",len(candidate_rows),flush=True)
    for row in sorted(candidate_rows,key=lambda r:(not r["debit_equal_price"],r["previous_window"],-r["bench_gap"],r["before"])):
        print(json.dumps(row,ensure_ascii=False),flush=True)


if __name__=="__main__":
    main(Path(sys.argv[1]),Path(sys.argv[2]))
