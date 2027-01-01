"""Offline crop-quality rejection diagnostic; no identity or action decision."""
from collections import Counter
from functools import lru_cache
from hashlib import sha256
from pathlib import Path
from zipfile import ZipFile
import json
import sys

import numpy as np
from PIL import Image

from replay_cross_slot import (ARCHIVE,SHA,frame,probe,segmented_score,extract_body,NEG)
from replay_cross_slot_robustness import MOTION,NATIVE_CONTROLS
from replay_colour_consensus import EXTRA_NEG

TARGET_SHA="7a381925955b2498ccd94ffa7e41d62dd6cbc9cf2c627ccdbb1c4cdc2e8220ff"
# Visual quality tags fixed before holdout scoring. Quality is not identity.
DEV_WARM=[("t1194",n,692,559) for n in (17,18,19)]+[("t0598",9,486,574)]
DEV_NORMAL=[("t1194",n,486,559) for n in (8,15,16,17,18,19)]+[
    ("t0598",n,486,574) for n in (10,11,12,13,14)]
HOLD_WARM=[
    ("t0983",8,482,554),("t1706",9,692,556),
    ("t1310",8,486,555),("t1310",9,692,556),("t1310",10,692,556),
    ("18m23-18m30",5,486,560),
]
HOLD_NORMAL=(
    [("t0983",n,376,566) for n in (8,9,10,11,12,13,14)]+
    [("t0983",n,482,554) for n in (10,11,12,13,14)]+
    [("t1706",n,692,556) for n in (11,12,13,14)]+
    [("t1310",n,486,555) for n in (9,10,11,12,13,14)]+
    [("t1310",n,692,556) for n in (11,12,13,14)]+
    [("18m23-18m30",n,1001,560) for n in (2,3,4,5,6)]
)
# Other visually apparent contamination, not necessarily warm spawn.
HOLD_OTHER_EFFECT=[
    ("11m07-11m13",7,893,264), # conspicuous violet aura
    ("18m23-18m30",8,1046,464), # cyan selection outline
    ("11m07-11m13",12,893,264), # tooltip overlaps lower crop
]
# Missing-bar/merge controls are not false negatives of the luminance rule.
NO_CROP=[
    ("t1194",n,692,559) for n in (20,21,22,23,24)
]+[("t1057",n,997,559) for n in (12,13,14,16,17,18,19,20)]
# Both thresholds frozen on development windows t1194 and t0598 only.
# Warm absolute max normal ~.368 -> .40 conservatively rejects no dev normal.
# Warm nonwhite min dev halo ~.148, max dev normal ~.117 -> .135.
WARM_LIMIT=.40
NONWHITE_LIMIT=.135


def metrics(crop):
    # Match original 48x64 body descriptor and remove bar rows.
    a=np.asarray(Image.fromarray(crop).resize((48,64),Image.Resampling.BILINEAR),
                 dtype=np.int16)[14:62]
    r,g,b=a.transpose(2,0,1)
    rows,cols=np.indices(r.shape)
    rim=(cols<8)|(cols>=40)|(rows>=34)
    warm=(r>=235)&(g>=210)&(b>=140)
    white=a.min(2)>=220
    return float((warm&rim).sum()/rim.sum()),float((warm&~white&rim).sum()/rim.sum())


def main(paths):
    for p,d in zip(paths,(SHA,ARCHIVE,TARGET_SHA)):
        if sha256(p.read_bytes()).hexdigest()!=d:
            raise SystemExit("Expected pinned archives")
    with ZipFile(paths[0]) as native, ZipFile(paths[1]) as more, ZipFile(paths[2]) as target:
        for w in (1600,1280,640):
            @lru_cache(maxsize=48)
            def read(f,n):
                z=target if f in ("t1194","t1057") else native if f.startswith("t") else more
                im=frame(z,f,n,w)
                return im,[b for b in probe(im) if b[-1] or segmented_score(im,b)>=.65]
            @lru_cache(maxsize=512)
            def values(f,n,x,y):
                im,bars=read(f,n)
                matches=[b for b in bars if abs((b[0]+b[2])*800/w-x)<=14
                         and abs((b[1]+b[3])*800/w-y)<=6]
                c=extract_body(im,matches[0][:4]) if len(matches)==1 else None
                return metrics(c) if c is not None else None

            groups=(
                ("dev_warm",DEV_WARM),
                ("dev_normal",DEV_NORMAL),
                ("hold_warm",HOLD_WARM),
                ("hold_normal",HOLD_NORMAL),
                ("hold_other_effect",HOLD_OTHER_EFFECT),
                ("no_crop",NO_CROP),
                ("unlabelled_motion",[(f,n,x,y) for f,x,y,_,ns in MOTION for n in ns
                                       if (f,n,x,y) not in HOLD_OTHER_EFFECT]),
                ("unlabelled_visual_controls",[(f,n,x,y) for f,x,y,_,ns in NEG+NATIVE_CONTROLS+EXTRA_NEG for n in ns]),
            )
            for tag,points in groups:
                ct=Counter()
                ct["total"]=len(points)
                for p in points:
                    result=values(*p)
                    if result is None:
                        ct["missing"]+=1
                        continue
                    warm,nonwhite=result
                    ct["warm_absolute_reject"]+=int(warm>=WARM_LIMIT)
                    ct["warm_nonwhite_reject"]+=int(nonwhite>=NONWHITE_LIMIT)
                    if tag in ("hold_warm","hold_normal","hold_other_effect"):
                        print(json.dumps({"width":w,"group":tag,"frame":p,
                                          "warm":round(warm,4),"nonwhite":round(nonwhite,4)}))
                print(w,tag,dict(ct),flush=True)


if __name__=="__main__":
    paths=list(map(Path,sys.argv[1:]))
    if len(paths)!=3:
        raise SystemExit("native.zip more.zip native-target.zip")
    main(paths)
