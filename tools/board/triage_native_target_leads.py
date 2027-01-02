"""Offline full native 1Hz scan of target cards; candidate times only, never purchase labels."""
import hashlib
from pathlib import Path
import subprocess
import sys
from collections import Counter
from functools import lru_cache
import json

import numpy as np
from PIL import Image
import onnxruntime as ort
import yaml

from extract_purchase_windows import SOURCE, digest
from triage_dense_purchase import describe,diff
from triage_target_purchase_candidates import TARGETS, REC_HASH, ALPH_HASH, PREVIOUS, BARD_WINDOW, is_open, integer
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"shop"))
from score_shop_ocr import crop
from score_ocr import recognize

N=1933
SIZE=1600*720*3
REVIEWED=PREVIOUS+(BARD_WINDOW,838,1057,1194)


def source_frames(source):
    """Sequential bounded decode; the file hash and exact sample count are required."""
    if source.stat().st_size!=1951853732 or digest(source)!=SOURCE:
        raise ValueError("Wrong original recording")
    cmd=["ffmpeg","-v","error","-nostdin","-xerror","-i",str(source),
         "-map","0:v:0","-an","-vf","fps=1","-pix_fmt","rgb24","-frames:v",str(N+1),"-f","rawvideo","-"]
    with subprocess.Popen(cmd,stdout=subprocess.PIPE) as p:
        try:
            for sec in range(N):
                raw=p.stdout.read(SIZE)
                if len(raw)!=SIZE:
                    raise ValueError("Incomplete native stream")
                yield sec,np.frombuffer(raw,np.uint8).reshape(720,1600,3)
            if p.stdout.read(1) or p.wait()!=0:
                raise ValueError("Unexpected native stream size or decoder error")
        finally:
            if p.poll() is None:
                p.kill()
                p.wait()


def main(source,rec_dir):
    model=rec_dir/"inference.onnx";alphabet=rec_dir/"inference.yml"
    if hashlib.sha256(model.read_bytes()).hexdigest()!=REC_HASH or hashlib.sha256(alphabet.read_bytes()).hexdigest()!=ALPH_HASH:
        raise ValueError("Wrong recognition model")
    if ort.__version__!="1.21.1":
        raise ValueError("Wrong recognition runtime")
    chars=yaml.safe_load(alphabet.read_text(encoding="utf-8"))["PostProcess"]["character_dict"]
    if chars[-1]!=" ":chars.append(" ")
    opts=ort.SessionOptions();opts.intra_op_num_threads=2
    session=ort.InferenceSession(str(model),opts,providers=["CPUExecutionProvider"])
    counts=Counter();seen=Counter();leads=[]
    @lru_cache(maxsize=1024)
    def recog(h,w,data):
        a=np.frombuffer(data,dtype=np.uint8).reshape(h,w,3)
        return recognize(session,chars,a.copy())
    def read_crop(a,slot,field):
        p=crop(a,1600,slot,field) if field!="gold" else np.ascontiguousarray(a[617:665,1475:1560,::-1])
        return recog(p.shape[0],p.shape[1],p.tobytes())
    prev=None
    for sec,im in source_frames(source):
        small=np.asarray(Image.fromarray(im).resize((640,288),Image.Resampling.BILINEAR))
        now=describe(small)
        counts["frames"]+=1
        recognized=[]
        if is_open(now[0]):
            counts["weak_open_frames"]+=1
            for slot,state in enumerate(now[0]):
                if state!="card":continue
                counts["card_like_slots"]+=1
                name,nc=read_crop(im,slot,"name")
                if name not in TARGETS:continue
                price,pc=read_crop(im,slot,"price")
                recognized.append((slot,name,nc,price,pc))
                seen[name]+=1
                counts["target_name_90"]+=int(.90<=nc<=1)
        if prev is not None and prev[2]:
            before_img,before,labels=prev
            gold0,gold1=integer(*read_crop(before_img,0,"gold")),integer(*read_crop(im,0,"gold"))
            debit=None if gold0 is None or gold1 is None else gold0-gold1
            ranked=sorted((diff(x,y),k+1) for k,(x,y) in enumerate(zip(before[2],now[2])))[::-1]
            for slot,name,nc,price,pc in labels:
                p=integer(price,pc)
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
                exact=p is not None and debit==p and debit>0
                if mode!="unchanged" or exact:
                    after=next((v for v in recognized if v[0]==slot),None)
                    leads.append(dict(before=sec-1,after=sec,slot=slot+1,target=name,
                        name_conf=round(nc,4),price=p,price_conf=round(pc,4),gold_before=gold0,gold_after=gold1,
                        debit_equal_price=exact,mode=mode,other_art_change=round(others,1),
                        bench_change_slot=ranked[0][1],bench_gap=round(ranked[0][0]-ranked[1][0],1),
                        same_target_after=bool(after and after[1]==name and .90<=after[2]<=1),
                        previously_reviewed=any(abs(sec-1-t)<=2 for t in REVIEWED)))
        prev=(im,now,recognized)
        if sec%300==0:
            print("SCAN_PROGRESS",sec,flush=True)
    print("NATIVE_TARGET_COVERAGE",dict(counts),dict(seen),"leads",len(leads),flush=True)
    for row in sorted(leads,key=lambda r:(not r["debit_equal_price"],r["previously_reviewed"],-r["bench_gap"],r["before"])):
        print("NATIVE_TARGET_LEAD",json.dumps(row,ensure_ascii=False),flush=True)
    print("NO_IDENTITY_OR_PURCHASE_LABELS")


if __name__=="__main__":
    main(Path(sys.argv[1]),Path(sys.argv[2]))
