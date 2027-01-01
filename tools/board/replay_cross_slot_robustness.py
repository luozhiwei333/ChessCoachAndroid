"""Offline cross-slot robustness study; no templates, runtime changes or actions.

Usage: python tools/board/replay_cross_slot_robustness.py native.zip more.zip
Same manually labeled recordings, not an independent accuracy evaluation.
"""
from functools import lru_cache
from hashlib import sha256
from pathlib import Path
import sys
from zipfile import ZipFile
import numpy as np
from replay_cross_slot import (ARCHIVE, SHA, B, G, CROSS, NEG, REF,
                               features, similarity, frame, probe,
                               segmented_score, extract_body)
from replay_native_purchase_labels import NEGATIVES

BASE_TRACKS = [(f, x, y, name, (n,)) for f, n, x, y, name in REF]
MOTION = [(G, 893, 264, "加里奥", (7, 8, 9, 10, 11)),
          (B, 1034, 506, "巴德", (7,)), (B, 1046, 464, "巴德", (8,))]
NATIVE_CONTROLS = [(f, x, y, "-", (10, 13)) for f, x, y in NEGATIVES]

def residual(a):
    bg = np.median(np.concatenate((a[:, :4], a[:, -4:]), axis=1),
                   axis=1, keepdims=True)
    return a - bg

def conservative(a, b):
    return min(similarity(a, b), similarity(b, a))

def classify(scores, combine=max):
    if len(scores) != len(REF):
        return None
    ranked = sorted(((combine(v), k) for k, v in scores.items()), reverse=True)
    if ranked[0][0] >= .50 and ranked[0][0] - ranked[1][0] >= .15:
        return ranked[0][1]
    return None

def evaluate(native, more, width):
    @lru_cache(maxsize=32)
    def read(folder, n):
        im = frame(native if folder.startswith("t") else more, folder, n, width)
        bars = [b for b in probe(im) if b[-1] or
                segmented_score(im, b, divider_threshold=155) >= .65]
        return im, bars

    def get(track, n):
        folder, x, y, _, _ = track
        im, bars = read(folder, n)
        matches = [b for b in bars if abs((b[0]+b[2])*800/width-x) <= 14
                   and abs((b[1]+b[3])*800/width-y) <= 6]
        if len(matches) != 1:
            return None
        raw = extract_body(im, matches[0][:4])
        return features(raw) if raw is not None else None

    base = [(t, get(t, t[4][0])) for t in BASE_TRACKS]
    extra = [(t, get(t, t[4][0])) for t in CROSS]
    print("width", width, "base_refs", sum(v is not None for _, v in base),
          "extra_refs", sum(v is not None for _, v in extra))
    modes = ("aligned", "bidirectional", "residual", "aug_track_max",
             "aug_clip_max", "aug_track_min")
    groups = [("cross", CROSS), ("negative", NEG),
              ("native-negative", NATIVE_CONTROLS), ("motion", MOTION)]
    for group, tracks in groups:
        stats = {mode: [0, 0] for mode in modes}
        missing = total = 0
        for t in tracks:
            for n in t[4]:
                total += 1
                q = get(t, n)
                if q is None:
                    missing += 1
                    continue
                if any(v is None for _, v in base):
                    continue
                orig = {track[3]: [similarity(v, q)] for track, v in base}
                bidir = {track[3]: [conservative(v, q)] for track, v in base}
                res = {track[3]: [similarity(residual(v), residual(q))]
                       for track, v in base}
                track_aug = {k: vals[:] for k, vals in bidir.items()}
                clip_aug = {k: vals[:] for k, vals in bidir.items()}
                for track, v in extra:
                    if track[:3] == t[:3] or v is None:
                        continue
                    # Hold out the entire query track; stricter arm excludes
                    # supplemental frames from the query clip as well.
                    value = conservative(v, q)
                    track_aug[track[3]].append(value)
                    if track[0] != t[0]:
                        clip_aug[track[3]].append(value)
                predictions = (classify(orig), classify(bidir),
                               classify(res), classify(track_aug),
                               classify(clip_aug),
                               classify(track_aug, min))
                for mode, pred in zip(modes, predictions):
                    if pred is not None:
                        stats[mode][0 if pred == t[3] else 1] += 1
        for mode in modes:
            hit, wrong = stats[mode]
            print(width, group, mode, total, "correctAccept", hit,
                  "wrongAccept", wrong, "abstain", total-hit-wrong,
                  "missingCrop", missing)

if __name__ == "__main__":
    paths = [Path(arg) for arg in sys.argv[1:]]
    if len(paths) != 2 or any(sha256(p.read_bytes()).hexdigest() != h
                              for p, h in zip(paths, (SHA, ARCHIVE))):
        raise SystemExit("Expected artifacts 18359981046 and 18205172072, in that order")
    with ZipFile(paths[0]) as native, ZipFile(paths[1]) as more:
        for width in (1280, 1600, 640):
            evaluate(native, more, width)
