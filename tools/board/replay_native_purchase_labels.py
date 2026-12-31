"""Evaluate weak visual identities from the privately supplied recording.
No image or template export. Six identities from isolated card disappearance
and exact visible debit, followed by a matching new bench appearance.
Same-location short sequences are not independent generalization evidence.
"""
import hashlib
import sys
from pathlib import Path
from zipfile import ZipFile
import numpy as np
from PIL import Image
from replay_unit_bars import probe, segmented_score
from replay_purchase_identity import extract_body, descriptor

SHA = "097fbbea4f3e8b73872258caacfded5fba4c038f1507e49f51bb12e420931edc"
# (window, label, native bar x/y). Reference frame 10; frames 11-14 held out
# from descriptor construction but same unit/location. Transition/merge and
# bar-less combat windows deliberately omitted.
LABELS = [
    ("t0598", "佛耶戈", 486, 574),
    ("t0983", "霞", 376, 566),
    ("t0983", "加里奥", 482, 554),
    ("t1706", "芮尔", 692, 556),
    ("t1310", "约里克", 486, 555),
    ("t1310", "永恩", 692, 556),
]

# Visually distinct bench appearances, not named or ownership-labelled.
NEGATIVES = [
    ("t0598",381,575), ("t0598",589,562), ("t0598",795,570),
    ("t0983",587,571),
    ("t1706",485,568), ("t1706",898,566),
]

def frame(z, folder, n, width):
    with z.open(f"{folder}/frame-{n:02}.jpg") as f, Image.open(f) as im:
        assert im.size == (1600, 720)
        src = np.asarray(im.convert("RGB"))
    scale = np.float32(1600 / width)
    ys = (np.arange(width * 9 // 20, dtype=np.float32) * scale).astype(int)
    xs = (np.arange(width, dtype=np.float32) * scale).astype(int)
    return src[ys[:, None], xs]

def body(im, x, y):
    w = im.shape[1]
    candidates = []
    for b in probe(im):
        l,t,r,d = map(int,b[:4])
        if (b[-1] or segmented_score(im,b,divider_threshold=155) >= .65) and abs((l+r)*800/w-x)<=14 and abs((t+d)*800/w-y)<=6:
            candidates.append((l,t,r,d))
    return None if len(candidates)!=1 else extract_body(im,candidates[0])

def evaluate(z, width):
    cache = {(f,n):frame(z,f,n,width) for f, *_ in LABELS for n in range(10,15)}
    refs = {}
    anchors = 0
    tests = []
    for f,label,x,y in LABELS:
        for n in range(10,15):
            crop=body(cache[f,n],x,y)
            anchors += crop is not None
            v=descriptor(crop) if crop is not None else None
            if n==10:
                if v is not None: refs[label]=v
            else:
                tests.append((label,n,v))
    correct=wrong=unknown=0
    print(f"width={width} anchors={anchors}/{len(LABELS)*5} references={len(refs)}/{len(LABELS)}")
    for label,n,v in tests:
        scores=sorted(((float((v*r).mean()),name) for name,r in refs.items()),reverse=True) if v is not None else []
        # Require all six references and top score >= historical threshold with
        # explicit competitor margin; diagnostic only, no runtime promotion.
        accepted=len(scores)==len(LABELS) and scores[0][0]>=.94 and scores[0][0]-scores[1][0]>=.06
        prediction=scores[0][1] if accepted else "unknown"
        correct += prediction==label
        wrong += accepted and prediction!=label
        unknown += not accepted
        print(label,n,prediction,[(name,round(s,3)) for s,name in scores])
    print(f"width={width} correct={correct}/{len(tests)} wrong={wrong}/{len(tests)} unknown={unknown}/{len(tests)}")
    negatives_observed = false_matches = 0
    for f,x,y in NEGATIVES:
        for n in (10,13):
            crop=body(cache[f,n],x,y)
            v=descriptor(crop) if crop is not None else None
            if v is None:
                continue
            negatives_observed+=1
            scores=sorted((float((v*r).mean()),name) for name,r in refs.items())[::-1]
            false_matches+=len(scores)==len(LABELS) and scores[0][0]>=.94 and scores[0][0]-scores[1][0]>=.06
    print(f"width={width} visually_distinct={negatives_observed}/{2*len(NEGATIVES)} accepted={false_matches}")


if __name__=="__main__":
    p=Path(sys.argv[1])
    if hashlib.sha256(p.read_bytes()).hexdigest()!=SHA:
        raise SystemExit("Expected pinned native purchase-window archive")
    with ZipFile(p) as z:
        for width in [1600,1280,640]:
            evaluate(z,width)
