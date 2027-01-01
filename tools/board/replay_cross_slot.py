"""Offline cross-slot appearance challenge. Weak track IDs, never device calibration."""
from functools import lru_cache
from hashlib import sha256
from pathlib import Path
import sys
from zipfile import ZipFile

import numpy as np
from PIL import Image
from compare_bench_reference import ARCHIVE
from replay_native_purchase_labels import LABELS, SHA, frame
from replay_purchase_identity import descriptor, extract_body
from replay_unit_bars import probe, segmented_score

B = "18m23-18m30"
G = "11m07-11m13"
D = "29m38-29m44"
REF = [(f, 10, x, y, name) for f, name, x, y in LABELS] + [(B, 4, 1001, 560, "巴德")]
# Label by visual continuity, not by matching scores. No query from its reference slot.
CROSS = [
    ("t1310", 1004, 566, "霞", (11, 12, 13, 14)),
    ("t1706", 589, 556, "约里克", (10, 11, 12, 13)),
    (G, 900, 554, "加里奥", (1, 2, 3, 4)),
    (B, 486, 560, "巴德", (5, 6, 7, 8)),
    (B, 795, 554, "加里奥", (1, 2, 3, 4)),
    (D, 589, 556, "约里克", (2, 3, 4, 7)),
]
NEG = [(f, x, y, "-", frames) for f, x, y, frames in [
    (G, 381, 575, (1, 2, 3, 4)), (G, 589, 562, (1, 2, 3, 4)),
    (G, 795, 570, (1, 2, 3, 4)), (G, 1212, 564, (1, 2, 3, 4)),
    (B, 378, 571, (1, 2, 3, 4)), (B, 587, 571, (1, 2, 3, 4)),
    (D, 898, 566, (2, 3, 4, 7)), (D, 795, 559, (2, 3, 4)),
]]


def samples(native, more, width):
    @lru_cache(maxsize=16)
    def read(folder, n):
        im = frame(native if folder.startswith("t") else more, folder, n, width)
        bars = [b for b in probe(im) if b[-1] or segmented_score(im, b, divider_threshold=155) >= .65]
        return im, bars

    def crop(f, n, x, y):
        im, bars = read(f, n)
        found = [b for b in bars if abs((b[0]+b[2])*800/width-x) <= 14
                 and abs((b[1]+b[3])*800/width-y) <= 6]
        return extract_body(im, found[0][:4]) if len(found) == 1 else None

    refs = {name: crop(f, n, x, y) for f, n, x, y, name in REF}
    motion = [(G, 893, 264, "加里奥", (7, 8, 9, 10, 11)),
              (B, 1034, 506, "巴德", (7,)), (B, 1046, 464, "巴德", (8,))]
    tests = [(f, n, name, crop(f, n, x, y)) for f, x, y, name, ns in CROSS + NEG + motion for n in ns]
    return refs, tests

def features(crop):
    # Exclude bar and feet, resize in bar-relative coordinates.
    a = np.asarray(Image.fromarray(crop).resize((48, 64), Image.Resampling.BILINEAR), dtype=float)[14:62]
    rgb = a.reshape(24, 2, 24, 2, 3).mean(axis=(1, 3))
    gray = rgb.mean(axis=2)
    dy, dx = np.gradient(gray)
    return np.dstack((rgb - gray[:, :, None], dx, dy, gray * .5))


def similarity(a, b):
    # Test small translations only inside the body, with a fixed overlap area.
    x = a[2:22, 4:20]
    x = x - x.mean(axis=(0, 1))
    y = np.lib.stride_tricks.sliding_window_view(b, (20, 16), axis=(0, 1))
    y = y.transpose(0, 1, 3, 4, 2)
    y = y - y.mean(axis=(2, 3), keepdims=True)
    numerator = (x * y).sum(axis=(2, 3, 4))
    denom = np.sqrt((x*x).sum() * (y*y).sum(axis=(2, 3, 4)))
    return float((numerator / np.maximum(denom, 1.e-8)).max())

def evaluate(native, more, width):
    refs, tests = samples(native, more, width)
    print("width", width, "references", sum(v is not None for v in refs.values()), "/", len(refs))
    for mode, encode, threshold, gap in [
        ("gray", descriptor, .94, .06), ("aligned", features, .50, .15)
    ]:
        gallery = {k: encode(a) for k, a in refs.items() if a is not None}
        complete = len(gallery) == len(REF) and all(v is not None for v in gallery.values())
        for group, subset in (("cross", tests[:24]), ("negative", tests[24:55]), ("motion", tests[55:])):
            hits = errors = missing = 0
            for folder, n, label, raw in subset:
                if raw is None:
                    missing += 1
                    continue
                if not complete:
                    continue
                q = encode(raw)
                if q is None:
                    continue
                scores = sorted(((similarity(v, q) if mode == "aligned" else float((v*q).mean()), k)
                                 for k, v in gallery.items()), reverse=True)
                score, winner = scores[0]
                if score >= threshold and score - scores[1][0] >= gap:
                    hits += winner == label
                    errors += winner != label
            print(mode, group, len(subset), "correctAccept", hits, "wrongAccept", errors,
                  "abstain", len(subset) - hits - errors, "missingCrop", missing)


if __name__ == "__main__":
    paths = [Path(arg) for arg in sys.argv[1:]]
    if len(paths) != 2 or any(sha256(p.read_bytes()).hexdigest() != h
                              for p, h in zip(paths, (SHA, ARCHIVE))):
        raise SystemExit("Expected artifacts 18359981046 and 18205172072, in that order")
    with ZipFile(paths[0]) as native, ZipFile(paths[1]) as more:
        for width in (1280, 1600, 640):
            evaluate(native, more, width)
