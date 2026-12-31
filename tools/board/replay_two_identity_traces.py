"""Two weak identity tracks isolated from a private JCC CN match replay.
Bard purchase trace and a Galio drag trace anchored by a wearer tooltip.
No crops, templates or images are persisted; no general identity accuracy claim.
"""
import hashlib
import sys
from pathlib import Path
from zipfile import ZipFile
from PIL import Image
import numpy as np
from replay_unit_bars import probe, segmented_score
from replay_purchase_identity import descriptor, extract_body, ARCHIVE

# Galio: frame 04 bench red/white unit, frame 05 visibly dragged, from 06
# on board. Frame 12 tooltip identifies the highlighted wearer as 加里奥.
# Frame 12 is excluded from matching because the tooltip can cover his body.
B="18m23-18m30"
G="11m07-11m13"
REFERENCES={
 "bard":[(B,4,1001,560),(B,6,486,560)],
 "galio":[(G,4,900,554),(G,9,893,264)]
}
QUERIES={
 "bard":[(B,2,1001,560),(B,3,1001,560),(B,5,1001,560),(B,6,1001,560),
         (B,5,486,560),(B,7,486,560),(B,8,486,560),(B,7,1034,506),(B,8,1046,464)],
 "galio":[(G,3,900,554),(G,5,889,319),(G,6,894,255),(G,7,893,264),
          (G,8,893,264),(G,10,893,264),(G,11,893,264)]
}

def read(z,folder,index,width):
    with z.open(f"{folder}/frame-{index:02}.jpg") as s,Image.open(s) as img:
        assert img.size==(1600,720)
        src=np.asarray(img.convert("RGB"))
    h=width*9//20
    scale=np.float32(1600/width)
    ys=(np.arange(h,dtype=np.float32)*scale).astype(int)
    xs=(np.arange(width,dtype=np.float32)*scale).astype(int)
    return src[ys[:,None],xs]

def identify_bar(im,x,y):
    h,w=im.shape[:2]
    hits=[tuple(map(int,b[:4])) for b in probe(im) if
        (b[-1] or segmented_score(im,b,divider_threshold=155)>=.65) and
        abs((b[0]+b[2])*800/w-x)<=14 and abs((b[1]+b[3])*800/w-y)<=6]
    return hits[0] if len(hits)==1 else None

def run(z,width):
    points=[p for group in [REFERENCES,QUERIES] for rows in group.values() for p in rows]
    frames={(folder,i):read(z,folder,i,width) for folder,i,_,_ in points}
    descs={}
    for p in points:
        folder,i,x,y=p
        im=frames[(folder,i)]
        crop=extract_body(im,identify_bar(im,x,y))
        descs[p]=None if crop is None else descriptor(crop)
    print("width",width,"anchors",sum(d is not None for d in descs.values()),"/",len(descs))
    for count in (1,2):
        refs={k:[descs[p] for p in ps[:count] if descs[p] is not None]
              for k,ps in REFERENCES.items()}
        if any(len(v)!=count for v in refs.values()):
            print("mode",count,"missing_reference",{k:len(v) for k,v in refs.items()});continue
        for truth,ps in QUERIES.items():
            good=bad=unknown=missing=0
            for p in ps:
                q=descs[p]
                if q is None:missing+=1;continue
                rank=sorted(((max(float((d*q).mean()) for d in templates),label)
                     for label,templates in refs.items()),reverse=True)
                score,label=rank[0];gap=score-rank[1][0]
                if score<.94 or gap<.03:unknown+=1
                elif label==truth:good+=1
                else:bad+=1
                print("mode",count,truth,p[0],p[1],p[2],label,f"{score:.4f}",f"{gap:.4f}")
            print("summary",count,truth,"correct",good,"wrong",bad,"unknown",unknown,"missing",missing)
if __name__=="__main__":
    p=Path(sys.argv[1])
    if hashlib.sha256(p.read_bytes()).hexdigest()!=ARCHIVE:
        raise SystemExit("Expected pinned 18164487414 archive")
    with ZipFile(p) as z:
        for w in (1600,1280,640):run(z,w)
