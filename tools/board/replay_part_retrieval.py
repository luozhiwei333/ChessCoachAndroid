"""Frozen cross-slot part retrieval replay, separate leave-window-out control."""
from collections import Counter
from functools import lru_cache
from pathlib import Path
from hashlib import sha256
from zipfile import ZipFile
import sys
import numpy as np

from replay_colour_consensus import (ARCHIVE,SHA,CROSS,NEG,REF,MOTION,NATIVE_CONTROLS,
                                     EXTRA_NEG,EXTRA_POS,encode,similarity,frame,probe,
                                     segmented_score,extract_body)
from colour_votes import decide,vote
from part_retrieval import PARTS,part_consensus,eligible_gallery


def part_scores(q,ref,index):
    """One part's normalized correlation at the original shift range."""
    top,btm=PARTS[index]
    x=q[top:btm,4:20]
    x=x-x.mean(axis=(0,1))
    y=np.lib.stride_tricks.sliding_window_view(ref,(btm-top,16),axis=(0,1))
    y=y[top-2:top+3].transpose(0,1,3,4,2)
    y=y-y.mean(axis=(2,3),keepdims=True)
    denom=np.sqrt((x*x).sum()*(y*y).sum(axis=(2,3,4)))
    return float(((x*y).sum(axis=(2,3,4))/np.maximum(denom,1e-8)).max())


def replay(native,more,width,stress=False):
    @lru_cache(maxsize=48)
    def read(folder,n):
        im=frame(native if folder.startswith("t") else more,folder,n,width)
        bars=[b for b in probe(im) if b[-1] or segmented_score(im,b)>=.65]
        return im,bars

    @lru_cache(maxsize=512)
    def get(f,n,x,y):
        im,bars=read(f,n)
        matches=[b for b in bars if abs((b[0]+b[2])*800/width-x)<=14
                 and abs((b[1]+b[3])*800/width-y)<=6]
        crop=extract_body(im,matches[0][:4]) if len(matches)==1 else None
        return encode(crop) if crop is not None else None

    references={name:(f,get(f,n,x,y)) for f,n,x,y,name in REF}
    if any(vec is None for _,vec in references.values()):
        print(width,"incomplete gallery")
        return
    for i,(f,x,y,_,ns) in enumerate(NATIVE_CONTROLS):
        references[f"control-{i}"]=(f,get(f,ns[0],x,y))
    names=[r[4] for r in REF]
    @lru_cache(maxsize=32768)
    def score(key,name,index):
        q=get(*key)
        ref=references[name][1]
        return similarity(q[index],ref[index])

    @lru_cache(maxsize=32768)
    def part(key,name,index,cue):
        q=get(*key)
        ref=references[name][1]
        # Require the same identity under original global base features
        # localized to the selected part and the cool chroma pair (index1).
        return part_scores(q[cue],ref[cue],index)

    def identify(key,keys,strict=False):
        if get(*key) is None:
            return None,None
        if strict and eligible_gallery([(name,*references[name]) for name in keys],key[0],keys) is None:
            return None,None
        base=decide(lambda index:{k:score(key,k,index) for k in keys})[1]
        if base is not None:
            return base,base
        # Part-wise vote using the same .50/.15 threshold and all 7 competing
        # labels; require both base and colour cue for each part independently.
        votes=[]
        for i in range(3):
            a=vote({k:part(key,k,i,0) for k in keys})
            b=vote({k:part(key,k,i,1) for k in keys})
            votes.append(a if a is not None and a==b else None)
        return None,part_consensus(votes)

    groups=(("cross",CROSS),("motion",MOTION),("controls",NEG+NATIVE_CONTROLS),
            ("extra",EXTRA_POS),("extra_controls",EXTRA_NEG))
    if stress:
        for group,tracks in (groups[0],groups[1],groups[3]):
            ct=Counter()
            for f,x,y,truth,ns in tracks:
                for n in ns:
                    key=(f,n,x,y)
                    for j in range(len(NATIVE_CONTROLS)):
                        d=f"control-{j}"
                        if references[d][0]==f:
                            continue
                        if get(*key) is None or references[d][1] is None:
                            ct["skipped"]+=1
                            continue
                        ct["attempted"]+=1
                        other=next(name for name in names if name!=truth)
                        for groupname,remove in (("known",other),("absent",truth)):
                            keys=tuple([k for k in names if k!=remove]+[d])
                            for scope in (False,True):
                                tag="strict_" if scope else ""
                                if scope and eligible_gallery([(name,*references[name]) for name in keys],f,keys) is None:
                                    ct[f"strict_{groupname}_incomplete"]+=1
                                    continue
                                pred=identify(key,keys,scope)
                                for mode,result in zip(("direct","parts"),pred):
                                    if result is not None:
                                        ct[f"{tag}{groupname}_{mode}_"+("hit" if result==truth else "err")]+=1
                                        if groupname=="absent" or result!=truth:
                                            print(width,group,"false_accept",key,truth,d,tag+mode,result,flush=True)
            print(width,group,"withheld",dict(ct),flush=True)
    else:
        for group,tracks in groups:
            ct=Counter()
            for f,x,y,truth,ns in tracks:
                for n in ns:
                    key=(f,n,x,y)
                    ct["total"]+=1
                    if get(*key) is None:
                        ct["missing"]+=1
                        continue
                    if eligible_gallery([(name,*references[name]) for name in names],f,names) is None:
                        ct["strict_incomplete"]+=1
                    for strict in (False,True):
                        pred=identify(key,tuple(names),strict)
                        if group=="motion":
                            print(width,key,truth,"strict" if strict else "baseline",pred,flush=True)
                        for mode,result in zip(("direct","parts"),pred):
                            if result is not None:
                                ct[("strict_" if strict else "")+mode+("_hit" if result==truth else "_err")]+=1
            print(width,group,dict(ct),flush=True)


if __name__=="__main__":
    a,b=map(Path,sys.argv[1:3])
    if sha256(a.read_bytes()).hexdigest()!=SHA or sha256(b.read_bytes()).hexdigest()!=ARCHIVE:
        raise SystemExit("Expected pinned artifacts")
    with ZipFile(a) as native,ZipFile(b) as more:
        for width in (1280,1600,640):
            replay(native,more,width,stress="--withheld" in sys.argv[3:])
