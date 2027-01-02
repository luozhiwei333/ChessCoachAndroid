"""Counterfactual crop substitution on known short tracks. No actual switch labels or runtime changes."""
from collections import Counter
from functools import lru_cache
from hashlib import sha256
from pathlib import Path
import sys
from zipfile import ZipFile

from replay_colour_consensus import (ARCHIVE, SHA, CROSS, NEG, REF, MOTION, NATIVE_CONTROLS,
                                     EXTRA_NEG, EXTRA_POS, encode, similarity,
                                     frame, probe, segmented_score, extract_body)
from colour_votes import decide
from temporal_identity import adjacent_indices, unique_neighbor, accept_temporal
from identity_switch_contract import switch_evidence


def switch_replay(native,more,width):
    @lru_cache(maxsize=64)
    def candidates(f,n):
        if n<=0:
            return ()
        z=native if f.startswith("t") else more
        if f"{f}/frame-{n:02}.jpg" not in z.namelist():
            return ()
        im=frame(z,f,n,width)
        items=[]
        for bar in probe(im):
            if not (bar[-1] or segmented_score(im,bar)>=.65):
                continue
            crop=extract_body(im,bar[:4])
            if crop is not None:
                items.append((((bar[0]+bar[2])*800/width,(bar[1]+bar[3])*800/width),crop))
        return tuple(items)

    def locate(f,n,x,y):
        found=adjacent_indices([c[0] for c in candidates(f,n)],(x,y),14,6)
        return (f,n,found[0]) if len(found)==1 else None

    @lru_cache(maxsize=512)
    def feature(key):
        f,n,i=key
        return encode(candidates(f,n)[i][1])

    gallery={name:locate(f,n,x,y) for f,n,x,y,name in REF}
    if len(gallery)!=len(REF) or any(k is None for k in gallery.values()):
        raise ValueError("Incomplete gallery")
    refs=set(gallery.values())
    controls=[locate(f,ns[0],x,y) for f,x,y,_,ns in NATIVE_CONTROLS]
    if any(k is None for k in controls):
        raise ValueError("Missing fixed control")
    vectors={**gallery,**{f"control{i}":k for i,k in enumerate(controls)}}

    @lru_cache(maxsize=32768)
    def score(key,index,label):
        return similarity(feature(key)[index],feature(vectors[label])[index])

    @lru_cache(maxsize=8192)
    def direct(key,labels):
        if key in {vectors[label] for label in labels}:
            return None
        return decide(lambda i:{label:score(key,i,label) for label in labels})[1]

    @lru_cache(maxsize=8192)
    def link_sim(a,b):
        p,q=feature(a)[0],feature(b)[0]
        return min(similarity(p,q),similarity(q,p))

    def previous(key):
        f,n,i=key
        a,b=candidates(f,n),candidates(f,n-1)
        j=unique_neighbor([v[0] for v in a],[v[0] for v in b],i)
        if j is None:
            return None
        k=(f,n-1,j)
        return k if k not in refs and link_sim(key,k)>=.50 else None

    known,foreign=[],[]
    for tracks,output in ((CROSS+MOTION+EXTRA_POS,known),(NEG+NATIVE_CONTROLS+EXTRA_NEG,foreign)):
        for f,x,y,label,ns in tracks:
            for n in ns:
                key=locate(f,n,x,y)
                if key is not None and key not in refs:
                    output.append((key,label))
    if len({k for k,_ in known+foreign})!=len(known+foreign):
        raise ValueError("Duplicate substitution query")

    labels=tuple(gallery)
    anchored=[]
    for key,name in known:
        p1=previous(key)
        p2=previous(p1) if p1 is not None else None
        if p1 is None or p2 is None:
            continue
        a=accept_temporal([direct(p1,labels),direct(p2,labels)])
        if a==name:
            anchored.append((key,name,p1,p2))
    print("SWITCH_ANCHORS",width,len(anchored),"known_crops",len(known),"foreign_crops",len(foreign),flush=True)

    def assess(q,truth,p1,p2,name,labels,counts):
        # Preserved geometry implies the original two links are still uniquely matched;
        # the current visual crop is deliberately substituted, not a decoded true event.
        counts["attempted"]+=1
        if q in {vectors[label] for label in labels} or accept_temporal([direct(p1,labels),direct(p2,labels)])!=name:
            counts["ineligible"]+=1
            return
        counts["eligible"]+=1
        d=direct(q,labels)
        # A direct observation overrides history; otherwise mirror the existing short-track rule.
        decision,method=switch_evidence(d,[direct(p1,labels),direct(p2,labels)],link_sim(q,p1) if d is None else 0.)
        if method=="direct":
            counts["direct_correct" if truth!="-" and decision==truth else "wrong_direct"]+=1
        elif method=="causal":
            counts["wrong_causal"]+=1
        else:
            counts["unknown"]+=1

    result={mode:Counter() for mode in ("known","withheld","foreign")}
    for key,name,p1,p2 in anchored:
        for q,truth in known:
            if q[0]==key[0] or truth==name:
                continue
            assess(q,truth,p1,p2,name,labels,result["known"])
            # Same complete reference count, remove substituted identity only.
            # Choose first eligible distractor independently of scores.
            substitute=next((f"control{i}" for i,k in enumerate(controls)
                             if k[0] not in (key[0],q[0])),None)
            if substitute is None:
                result["withheld"]["no_control"]+=1
                continue
            without=tuple(v for v in labels if v!=truth)+(substitute,)
            assess(q,"-",p1,p2,name,without,result["withheld"])
        for q,truth in foreign:
            if q[0]==key[0]:
                continue
            assess(q,truth,p1,p2,name,labels,result["foreign"])
    for mode,counts in result.items():
        print("SWITCH_SUBSTITUTION",width,mode,dict(sorted(counts.items())),flush=True)
    return result


if __name__=="__main__":
    a,b=map(Path,sys.argv[1:3])
    if sha256(a.read_bytes()).hexdigest()!=SHA or sha256(b.read_bytes()).hexdigest()!=ARCHIVE:
        raise ValueError("Expected pinned 18359981046 and 18205172072")
    with ZipFile(a) as native,ZipFile(b) as more:
        for width in (1280,1600):
            switch_replay(native,more,width)
