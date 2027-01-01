"""Offline colour-consensus challenge on weak labels. No saved pixels or live decisions."""
from collections import Counter
from functools import lru_cache
from hashlib import sha256
from pathlib import Path
import sys
from zipfile import ZipFile

import numpy as np
from PIL import Image

from replay_cross_slot import (ARCHIVE, SHA, CROSS, NEG, REF, features, similarity,
                               frame, probe, segmented_score, extract_body)
from replay_cross_slot_robustness import NATIVE_CONTROLS, MOTION

# Same recording and same tracks, disjoint frame numbers. Drop the dragged
# last control and a changing control's transition frames, not score-based.
EXTRA_NEG = [(f, x, y, "-", (8, 9, 10, 11, 12) if i == 6 else (5, 6, 8, 9, 10, 11, 12))
             for i, (f, x, y, _, _) in enumerate(NEG[:7])]
EXTRA_NEG += [(f, x, y, "-", (11, 12, 14, 15, 16))
              for f, x, y, _, _ in NATIVE_CONTROLS]
EXTRA_POS = [("t1310", 1004, 566, "霞", (1, 6, 9, 10))]


def encode(body):
    # Pool only after computing colour differences to retain small highlights.
    rgb = np.asarray(Image.fromarray(body).resize((48, 64), Image.Resampling.BILINEAR),
                     dtype=float)[14:62]
    r, g, b = rgb.transpose(2, 0, 1)
    cyan = np.minimum(g, b) - r
    green = g - np.maximum(r, b)
    blue = b - np.maximum(r, g)
    def pool(*planes):
        return np.maximum(np.dstack(planes), 0).reshape(24, 2, 24, 2, -1).mean(axis=(1, 3))
    return (features(body), pool(g-r, b-r), pool(cyan, green),
            pool(green, blue, g-b), pool(cyan, .2*(g-b)))


def vote(q, gallery, index):
    scores = sorted(((similarity(q[index], vec[index]), name)
                     for name, vec in gallery.items()), reverse=True)
    if scores[0][0] >= .50 and scores[0][0] - scores[1][0] >= .15:
        return scores[0][1]
    return None


def classify(q, gallery):
    if q is None or len(gallery) != len(REF) or any(v is None for v in gallery.values()):
        return None, None
    base = vote(q, gallery, 0)
    if base is not None:
        return base, base
    # Fallback requires both channels of a pair to independently pass.
    choices = set()
    for i, j in ((1, 2), (3, 4)):
        first = vote(q, gallery, i)
        if first is not None and first == vote(q, gallery, j):
            choices.add(first)
    return None, next(iter(choices)) if len(choices) == 1 else None


def replay(native, more, width):
    @lru_cache(maxsize=24)
    def read(folder, n):
        im = frame(native if folder.startswith("t") else more, folder, n, width)
        bars = [b for b in probe(im) if b[-1] or segmented_score(im, b) >= .65]
        return im, bars

    def get(f, n, x, y):
        im, bars = read(f, n)
        found = [b for b in bars if abs((b[0]+b[2])*800/width-x) <= 14
                 and abs((b[1]+b[3])*800/width-y) <= 6]
        crop = extract_body(im, found[0][:4]) if len(found) == 1 else None
        return encode(crop) if crop is not None else None

    gallery = {name: get(f, n, x, y) for f, n, x, y, name in REF}
    print(width, "references", sum(v is not None for v in gallery.values()))
    tested = set()
    for group, tracks in (("cross", CROSS), ("motion", MOTION),
                          ("controls", NEG+NATIVE_CONTROLS), ("extra_positive", EXTRA_POS),
                          ("extra_controls", EXTRA_NEG)):
        counts = Counter()
        for folder, x, y, label, ns in tracks:
            for n in ns:
                key = (folder, n, x, y)
                if key in tested or key in [r[:4] for r in REF]:
                    raise ValueError("Repeated query or reference")
                tested.add(key)
                q = get(*key)
                counts["total"] += 1
                counts["missing"] += int(q is None)
                for tag, result in zip(("base", "combined"), classify(q, gallery)):
                    if result is not None:
                        counts[tag + ("_hit" if label == result else "_error")] += 1
        print(group, dict(counts), flush=True)


if __name__ == "__main__":
    a, b = map(Path, sys.argv[1:])
    if sha256(a.read_bytes()).hexdigest() != SHA or sha256(b.read_bytes()).hexdigest() != ARCHIVE:
        raise SystemExit("Expected 18359981046 and 18205172072")
    with ZipFile(a) as native, ZipFile(b) as more:
        for width in (1280, 1600, 640):
            replay(native, more, width)
