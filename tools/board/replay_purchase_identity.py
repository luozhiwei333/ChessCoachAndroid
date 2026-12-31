"""Offline, private JCC CN recording replay: test body descriptor on a candidate purchase trace.
No image assets are written. Human labels in this one scene are weak identity
anchors, not verified ownership, held-out champions, or device accuracy.
"""
import hashlib
import math
import sys
from pathlib import Path
from zipfile import ZipFile
from PIL import Image
import numpy as np
from replay_unit_bars import probe, segmented_score

ARCHIVE = "8769df76f4a409942950391451275853adaa4444b1a67375d5a1627e447cdf5c"
FOLDER = "18m23-18m30"
# Frame 04: the 3-gold Bard card is touched. Frame 05: 60->57 gold and a
# visually matching horn-bearing unit appears in the previously blank bench cell.
# Track locations by native-frame bar center; do not identify other units by name.
REFERENCE = (4, 1001, 560)
SECOND_REFERENCE = (6, 486, 560)  # separate bench position; excluded from evaluation
SAME_APPEARANCE = [(2,1001,560), (3,1001,560), (5,1001,560), (6,1001,560),
                   (5,486,560), (6,486,560), (7,486,560), (8,486,560),
                   (7,1034,506), (8,1046,464)]
DISTINCT_APPEARANCE = [(6,378,571), (6,587,571), (6,795,554), (6,898,570), (6,1212,564)]

def frame(z, index, width):
    with z.open(f"{FOLDER}/frame-{index:02}.jpg") as stream, Image.open(stream) as image:
        assert image.size == (1600, 720)
        src = np.asarray(image.convert("RGB"))
    height = width * 9 // 20
    scale = np.float32(1600 / width)
    ys = (np.arange(height, dtype=np.float32) * scale).astype(int)
    xs = (np.arange(width, dtype=np.float32) * scale).astype(int)
    return src[ys[:, None], xs]

def find_bar(im, x, y):
    # Historical 150 cutoff isolates the observed pre-fix detector limitation.
    h,w = im.shape[:2]
    matches = []
    for b in probe(im):
        l,t,r,d = map(int,b[:4])
        if not (b[-1] or segmented_score(im,b,divider_threshold=150) >= 0.65):
            continue
        if abs((l+r)*800/w-x) <= 14 and abs((t+d)*800/w-y) <= 6:
            matches.append((l,t,r,d))
    if len(matches) != 1:
        return None
    return matches[0]

def extract_body(im, bar, inner=False):
    if bar is None:
        return None
    h,w = im.shape[:2]
    l,t,r,d = bar
    bw = r-l
    bounds = (l-bw*.10, d+1 if inner else t-bw*.10, r+bw*.10, t+bw*1.45)
    if bounds[0] < 0 or bounds[1] < 0 or bounds[2] > w or bounds[3] > h:
        return None
    a,b,c,d = map(int,bounds)
    return im[b:d,a:c]

def weights(n, out):
    scale = n/out
    filter_scale = max(1.,scale)
    m = np.zeros((out,n))
    for i in range(out):
        center = (i+.5)*scale-.5
        for j in range(math.floor(center-3*filter_scale),math.ceil(center+3*filter_scale)+1):
            x = (center-j)/filter_scale
            if abs(x)<3:
                m[i,min(max(j,0),n-1)] += np.sinc(x)*np.sinc(x/3)
        m[i] /= m[i].sum()
    return m

def descriptor(crop):
    # Numerical mirror of ChampionPortraitMatcher: grayscale, Lanczos3 16x16,
    # clamped separable Gaussian sigma 1.4, z-normalization. Not Android JVM.
    gray = crop @ np.array([.299,.587,.114])
    x = weights(gray.shape[1],16)
    y = weights(gray.shape[0],16)
    square = y @ gray @ x.T
    radius = math.ceil(3*1.4)
    g = np.exp(-np.arange(-radius,radius+1)**2/(2*1.4**2)); g /= g.sum()
    tmp = np.apply_along_axis(lambda v: np.convolve(np.pad(v,radius,mode="edge"),g,mode="valid"),1,square)
    out = np.apply_along_axis(lambda v: np.convolve(np.pad(v,radius,mode="edge"),g,mode="valid"),0,tmp)
    std = out.std()
    return None if std<1e-5 else (out-out.mean())/std

def replay(z, width, native_bars):
    queries_all = [REFERENCE,*SAME_APPEARANCE,*DISTINCT_APPEARANCE]
    frames = {i: frame(z,i,width) for i in {a[0] for a in queries_all}}
    auto_bars = {p:find_bar(frames[p[0]],*p[1:]) for p in queries_all}
    print("width",width,"automatic_anchor_count",sum(b is not None for b in auto_bars.values()),"/",len(auto_bars))
    # Native anchor transfer is a diagnostic isolation experiment. It is not a
    # claim that scaled device capture can detect the manually selected bar.
    anchored_bars = {p: tuple(v*width/1600 for v in b) if b is not None else None
                     for p,b in native_bars.items()}
    modes=[("automatic",auto_bars,False),("native_anchored",anchored_bars,False),
           ("native_anchored_body_only",anchored_bars,True)]
    for label,bars,inner in modes:
        ref = extract_body(frames[REFERENCE[0]],bars[REFERENCE],inner)
        print("mode",label)
        if ref is None:
            print("reference_missing"); continue
        d = descriptor(ref)
        if d is None:
            print("reference_descriptor_missing"); continue
        for tag, queries in [("same_appearance",SAME_APPEARANCE),("distinct_appearance",DISTINCT_APPEARANCE)]:
            vals=[]; missing=0
            for f,x,y in queries:
                crop=extract_body(frames[f],bars[(f,x,y)],inner)
                q = None if crop is None else descriptor(crop)
                if q is None:
                    missing+=1; print(tag,f,x,y,"missing"); continue
                score=max(-1.,min(1.,float((d*q).mean())))
                vals.append(score)
                print(tag,f,x,y,f"{score:.4f}")
            print(tag, "eligible_at_0.94",sum(v>=.94 for v in vals),"observed",len(vals),"missing",missing)
        # Exploratory multi-location prototype; still one recording, not independent
        # validation. Exclude the second reference itself from evaluation.
        other = extract_body(frames[SECOND_REFERENCE[0]],bars[SECOND_REFERENCE],inner)
        second = None if other is None else descriptor(other)
        if second is not None:
            for tag, queries in [("same_appearance",SAME_APPEARANCE),("distinct_appearance",DISTINCT_APPEARANCE)]:
                scores = []
                for p in queries:
                    if p == SECOND_REFERENCE:
                        continue
                    crop=extract_body(frames[p[0]],bars[p],inner)
                    q=None if crop is None else descriptor(crop)
                    if q is not None:
                        scores.append((float((d*q).mean()),float((second*q).mean())))
                print("two_reference",tag,"baseline",sum(a>=.94 for a,b in scores),
                    "two",sum(max(a,b)>=.94 for a,b in scores),"observed",len(scores))

if __name__=="__main__":
    p=Path(sys.argv[1])
    if hashlib.sha256(p.read_bytes()).hexdigest()!=ARCHIVE:
        raise SystemExit("Expected pinned 18164487414 archive")
    with ZipFile(p) as z:
        queries_all=[REFERENCE,*SAME_APPEARANCE,*DISTINCT_APPEARANCE]
        native_frames={p[0]:frame(z,p[0],1600) for p in queries_all}
        native_bars={p:find_bar(native_frames[p[0]],*p[1:]) for p in queries_all}
        for w in (1600,1280,640):
            replay(z,w,native_bars)
