"""Offline causal median descriptor challenge on frozen queries."""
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
from temporal_aggregate import median_features


def replay(native, more, width, stress=False):
    @lru_cache(maxsize=64)
    def candidates(folder, n):
        if n <= 0:
            return ()
        z = native if folder.startswith('t') else more
        if f"{folder}/frame-{n:02}.jpg" not in z.namelist():
            return ()
        im = frame(z, folder, n, width)
        data=[]
        for bar in probe(im):
            if not (bar[-1] or segmented_score(im, bar) >= .65):
                continue
            crop=extract_body(im,bar[:4])
            if crop is not None:
                center=((bar[0]+bar[2])*800/width,(bar[1]+bar[3])*800/width)
                data.append((center,crop))
        return tuple(data)

    @lru_cache(maxsize=512)
    def features_at(folder,n,i):
        return encode(candidates(folder,n)[i][1])

    def locate(folder,n,x,y):
        found=adjacent_indices([a[0] for a in candidates(folder,n)],(x,y),14,6)
        return found[0] if len(found)==1 else None

    gallery={}
    reference_keys=set()
    for f,n,x,y,name in REF:
        i=locate(f,n,x,y)
        gallery[name]=None if i is None else features_at(f,n,i)
        reference_keys.add((f,n,i))

    if any(v is None for v in gallery.values()):
        print(width,"incomplete gallery; all groups unknown")
        return

    # Distractors are the same foreign visual control vectors as the earlier
    # withheld-gallery test. Full seven-entry galleries are required.
    controls=[]
    for f,x,y,_,ns in NATIVE_CONTROLS:
        i=locate(f,ns[0],x,y)
        controls.append((f,None if i is None else features_at(f,ns[0],i)))
        if stress and i is not None:
            reference_keys.add((f,ns[0],i))
    vectors={**gallery, **{f"control-{i}":v for i,(_,v) in enumerate(controls)}}

    @lru_cache(maxsize=32768)
    def score(f,n,i,index,reference):
        return similarity(features_at(f,n,i)[index],vectors[reference][index])

    @lru_cache(maxsize=8192)
    def direct(f,n,i,remove=None,replace=None):
        if (f,n,i) in reference_keys:
            return None
        keys=[name for name in gallery if name != remove]
        if replace is not None:
            keys.append(replace)
        if len(keys)!=len(REF) or any(vectors[k] is None for k in keys):
            return None
        return decide(lambda index: {k:score(f,n,i,index,k) for k in keys})[1]

    @lru_cache(maxsize=2048)
    def link(f,n,i,step):
        a,b=candidates(f,n),candidates(f,n+step)
        j=unique_neighbor([d[0] for d in a],[d[0] for d in b],i)
        if j is None or (f,n+step,j) in reference_keys:
            return None
        # Adjacent pair requires symmetric similarity in same aligned feature,
        # at the same original offline .50 score; geometry cannot replace it.
        p,q=features_at(f,n,i)[0],features_at(f,n+step,j)[0]
        if min(similarity(p,q),similarity(q,p)) < .50:
            return None
        return j

    def anchors(f,n,i,step,remove=None,replace=None):
        votes=[]
        for _ in range(2):
            i=link(f,n,i,step)
            if i is None:
                return None
            n+=step
            votes.append(direct(f,n,i,remove,replace))
        return accept_temporal(votes)

    @lru_cache(maxsize=512)
    def aggregate(f,n,i):
        current=features_at(f,n,i)
        prev=[]
        for _ in range(2):
            i=link(f,n,i,-1)
            if i is None:
                return None
            n-=1
            prev.append(features_at(f,n,i))
        return median_features(current,prev)

    @lru_cache(maxsize=32768)
    def aggregate_score(f,n,i,index,reference):
        return similarity(aggregate(f,n,i)[index],vectors[reference][index])

    def classify_temporal(f,n,i,remove=None,replace=None):
        d=direct(f,n,i,remove,replace)
        if d is not None:
            return d,d,d
        past=anchors(f,n,i,-1,remove,replace)
        if past is not None:
            return d,past,past
        q=aggregate(f,n,i)
        if q is None:
            return d,past,None
        keys=[name for name in gallery if name != remove]
        if replace is not None:
            keys.append(replace)
        if len(keys)!=len(REF) or any(vectors[k] is None for k in keys):
            return d,past,None
        # The aggregate is independent of identity votes and never becomes a
        # direct anchor. It is a research candidate only, at unchanged gates.
        choice=decide(lambda index: {k:aggregate_score(f,n,i,index,k) for k in keys})[1]
        return d,past,choice

    if stress:
        for group,tracks in (("cross",CROSS),("motion",MOTION),("extra",EXTRA_POS)):
            ct=Counter()
            for f,x,y,truth,ns in tracks:
                for n in ns:
                    i=locate(f,n,x,y)
                    for j,(control_folder,v) in enumerate(controls):
                        if control_folder==f:
                            continue
                        if i is None or v is None:
                            ct["skipped"]+=1
                            continue
                        ct["attempted"]+=1
                        other=next(name for name in gallery if name!=truth)
                        for prefix,remove in (("absent",truth),("known",other)):
                            choices=classify_temporal(f,n,i,remove,f"control-{j}")
                            for mode,choice in zip(("direct","causal","aggregate"),choices):
                                if choice is not None:
                                    ct[f"{prefix}_{mode}_" + ("hit" if choice==truth else "err")]+=1
                                    if prefix=="absent" or choice!=truth:
                                        print(width, group, "false_accept", f, n, truth,
                                              "replacement", j, mode, choice, flush=True)
            print(width,group,"withheld",dict(ct),flush=True)
        return

    groups=(("cross",CROSS),("motion",MOTION),("controls",NEG+NATIVE_CONTROLS),
            ("extra",EXTRA_POS),("extra_controls",EXTRA_NEG))
    for group,tracks in groups:
        ct=Counter()
        for f,x,y,truth,ns in tracks:
            for n in ns:
                ct['total']+=1
                i=locate(f,n,x,y)
                if i is None:
                    ct['missing']+=1
                    continue
                decisions=classify_temporal(f,n,i)
                if group=='motion':
                    print(width,f,n,truth,decisions,flush=True)
                for mode,choice in zip(('direct','causal','aggregate'),decisions):
                    if choice is not None:
                        ct[mode+('_hit' if choice==truth else '_err')]+=1
        print(width,group,dict(ct),flush=True)


if __name__ == '__main__':
    a,b=map(Path,sys.argv[1:3])
    if sha256(a.read_bytes()).hexdigest()!=SHA or sha256(b.read_bytes()).hexdigest()!=ARCHIVE:
        raise SystemExit("Expected artifacts 18359981046 and 18205172072")
    with ZipFile(a) as native,ZipFile(b) as more:
        for width in (1280,1600,640):
            replay(native,more,width,stress="--withheld" in sys.argv[3:])

