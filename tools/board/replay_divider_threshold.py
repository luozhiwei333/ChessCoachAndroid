"""Exploratory divider threshold replay for downsampled green unit bars.
Same user recording, pinned archives, no images saved or deployed thresholds.
"""
import hashlib
import sys
from pathlib import Path
from zipfile import ZipFile
from PIL import Image
import numpy as np
import replay_unit_bars as bars
from replay_purchase_identity import frame, REFERENCE, SAME_APPEARANCE, DISTINCT_APPEARANCE

DENSE = "66cc00cc52d77dafee74e46803df59f94f12956e1769b8fbfafa914744134fe9"
NATIVE = "8769df76f4a409942950391451275853adaa4444b1a67375d5a1627e447cdf5c"
THRESHOLDS = [150,155,160,165]

def variants():
    return {threshold:(lambda im,bar,t=threshold: bars.segmented_score(im,bar,divider_threshold=t))
            for threshold in THRESHOLDS}

def score_dense(z, tests):
    for width in (1600,1280,640):
        totals={t:np.zeros(2,dtype=int) for t in tests}
        for p,truth in bars.CASES.items():
            with z.open(p) as stream, Image.open(stream) as im:
                assert im.size==(1600,720)
                src=np.asarray(im.convert("RGB"))
            h=width*9//20
            scale=np.float32(1600/width)
            ys=(np.arange(h,dtype=np.float32)*scale).astype(int)
            xs=(np.arange(width,dtype=np.float32)*scale).astype(int)
            im=src[ys[:,None],xs]
            candidates=list(bars.probe(im))
            for t,fn in tests.items():
                pts=[((b[0]+b[2])*800/width,(b[1]+b[3])*800/width)
                    for b in candidates if fn(im,b)>=.65]
                totals[t]+=bars.match(pts,truth)
        print("dense",width,"labels",sum(map(len,bars.CASES.values())),
              {t:tuple(map(int,result)) for t,result in totals.items()})

def score_trace(z, tests):
    points=[REFERENCE,*SAME_APPEARANCE,*DISTINCT_APPEARANCE]
    for width in (1600,1280,640):
        frames={i:frame(z,i,width) for i in {p[0] for p in points}}
        candidates={i:list(bars.probe(im)) for i,im in frames.items()}
        counts={}
        for threshold,fn in tests.items():
            hits=0; ref_ok=False
            for p in points:
                f,x,y=p
                valid=[b for b in candidates[f] if (b[-1] or fn(frames[f],b)>=.65) and
                       abs((b[0]+b[2])*800/width-x)<=14 and
                       abs((b[1]+b[3])*800/width-y)<=6]
                if len(valid)==1:
                    hits+=1
                    if p==REFERENCE:ref_ok=True
            counts[threshold]=(hits,ref_ok)
        print("trace",width,"selected",len(points),counts)

if __name__=="__main__":
    a,b=map(Path,sys.argv[1:3])
    for p,h in [(a,DENSE),(b,NATIVE)]:
        if hashlib.sha256(p.read_bytes()).hexdigest()!=h:
            raise SystemExit("archive digest mismatch")
    tests=variants()
    with ZipFile(a) as z:score_dense(z,tests)
    with ZipFile(b) as z:score_trace(z,tests)
