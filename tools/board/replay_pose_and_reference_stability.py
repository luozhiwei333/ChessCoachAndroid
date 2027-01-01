"""Offline study of pose variants and stable reference pairs; no templates exported.

Run: python tools/board/replay_pose_and_reference_stability.py native.zip more.zip
The weak identities originate in one recorded match. The pose variants retain
the development .50/.15 gates; pair enrollment retains historical .94/.06.
Neither validates live identity or authorizes actions.
"""
from hashlib import sha256
from pathlib import Path
import sys
from zipfile import ZipFile

import numpy as np
from replay_cross_slot import (ARCHIVE, SHA, REF, samples, features,
                               similarity, frame)
from replay_native_purchase_labels import LABELS, NEGATIVES, body
from replay_purchase_identity import descriptor


def warp(a, scale, mirror):
    # Center-preserving lateral warp of the bar-relative feature grid.
    n = a.shape[1]
    u = (np.arange(n) - (n-1)/2) / scale
    x = np.clip((-u if mirror else u) + (n-1)/2, 0, n-1)
    left = x.astype(int)
    right = np.minimum(left+1, n-1)
    weight = (x-left)[None, :, None]
    out = a[:, left] * (1-weight) + a[:, right] * weight
    # dx is signed; account for inverse sample-coordinate derivative.
    out[..., 3] *= (-1 if mirror else 1) / scale
    return out


def pose_score(a, b, scales, mirrors):
    # A transform and its reciprocal must both support the same comparison.
    return max(min(similarity(warp(a, s, m), b),
                   similarity(warp(b, 1/s, m), a))
               for s in scales for m in mirrors)


def pick(scores, threshold, margin):
    if not scores:
        return None
    ranked = sorted(((v, k) for k, v in scores.items()), reverse=True)
    if ranked[0][0] >= threshold and ranked[0][0] - ranked[1][0] >= margin:
        return ranked[0][1]
    return None


def cross_pose(native, more, width):
    refs, tests = samples(native, more, width)
    gallery = {k: features(a) for k, a in refs.items() if a is not None}
    native_controls = [(f, n, "-", body(frame(native, f, n, width), x, y))
                       for f, x, y in NEGATIVES for n in (10, 13)]
    modes = (("aligned", None, None),
             ("bidir", (1.,), (False,)),
             ("lateral", (.8, 1., 1.25), (False,)),
             ("lateral_mirror", (.8, 1., 1.25), (False, True)))
    print("pose", width, "refs", len(gallery), "/", len(REF))
    for group, subset in (("cross", tests[:24]), ("negative", tests[24:55]),
                          ("motion", tests[55:]), ("native-negative", native_controls)):
        stats = {name: [0, 0] for name, *_ in modes}
        missing = 0
        for f, n, label, raw in subset:
            if raw is None:
                missing += 1
                continue
            if len(gallery) != len(REF): continue
            q = features(raw)
            for name, scales, mirrors in modes:
                scores = {k: similarity(a, q) if name == "aligned" else
                          pose_score(a, q, scales, mirrors)
                          for k, a in gallery.items()}
                pred = pick(scores, .50, .15)
                if pred is not None: stats[name][0 if pred == label else 1] += 1
                if group == "cross" and label == "霞":
                    print("xayah", width, n, name, pred or "unknown",
                          round(scores[label], 3), round(max(scores.values()), 3))
        for name, *_ in modes:
            hit, wrong = stats[name]
            print("pose", width, group, name, len(subset), hit, wrong,
                  len(subset)-hit-wrong, missing)


def stable_pair(native, width):
    # Training reference frames are always strictly earlier than the query.
    # The anchor track is manually weak-labeled here, never an online enrollment.
    def get(f, x, y, n):
        raw = body(frame(native, f, n, width), x, y)
        return None if raw is None else descriptor(raw)

    known = {label: {n: get(f, x, y, n) for n in range(10,15)}
             for f,label,x,y in LABELS}
    negatives = {n: [get(f,x,y,n) for f,x,y in NEGATIVES]
                 for n in (12,13,14)}
    sim = lambda a,b: float((a*b).mean())
    stats = {(mode, group): [0, 0, 0] for mode in ("fixed10","stable_prior_pair")
             for group in ("positive","negative")}
    for n in (12,13,14):
        for group, pairs in (("positive", [(k,v[n]) for k,v in known.items()]),
                             ("negative", [("-",v) for v in negatives[n]])):
            for label,q in pairs:
                fixed = None
                paired = None
                if q is not None and all(v[10] is not None for v in known.values()):
                    fixed = pick({k:sim(v[10],q) for k,v in known.items()},.94,.06)
                if q is not None and all(v[n-2] is not None and v[n-1] is not None
                                         for v in known.values()):
                    sims = {k:(sim(v[n-2],q),sim(v[n-1],q))
                            for k,v in known.items()}
                    accepted = []
                    for k, pair in sims.items():
                        quality = sim(known[k][n-2],known[k][n-1])
                        rivals = max(max(v) for name,v in sims.items() if name != k)
                        if quality >= .94 and min(pair) >= .94 and min(pair)-rivals >= .06:
                            accepted.append(k)
                    if len(accepted) == 1: paired = accepted[0]
                for mode,pred in (("fixed10",fixed),("stable_prior_pair",paired)):
                    stat = stats[mode,group]
                    stat[0 if pred == label else 1 if pred is not None else 2] += 1
                if label == "永恩":
                    print("yone", width, n, fixed or "unknown", paired or "unknown")
    for key, stat in stats.items():
        print("pair", width, *key, *stat)


if __name__ == "__main__":
    paths = [Path(s) for s in sys.argv[1:]]
    if len(paths) != 2 or any(sha256(p.read_bytes()).hexdigest() != h
                              for p,h in zip(paths,(SHA,ARCHIVE))):
        raise SystemExit("Expected artifacts 18359981046 and 18205172072, in that order")
    with ZipFile(paths[0]) as native, ZipFile(paths[1]) as more:
        for width in (1280,1600,640):
            cross_pose(native,more,width)
            stable_pair(native,width)
