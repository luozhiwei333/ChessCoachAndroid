"""Offline comparison of the EMPTY gate. No identity detector, positive evidence or live profile."""
import argparse
from collections import Counter
from hashlib import sha256
from pathlib import Path
from zipfile import ZipFile

import numpy as np
from PIL import Image

ARCHIVE = "8769df76f4a409942950391451275853adaa4444b1a67375d5a1627e447cdf5c"
WINDOWS = dict(A="11m07-11m13", B="11m24-11m30", C="18m23-18m30", D="29m38-29m44")

# Hand readings of the grid in the 1600x720 recording. NOT device calibration.
# Zero-based board 0,5,8,9,10,11,12,22,27 then bench 1,3,4,5,6,7,8.
BOARD = [(520, 351), (978, 351), (652, 411), (748, 411), (844, 411),
         (940, 411), (1036, 411), (641, 541), (1165, 541)]
BENCH = [(round(394.8 + i * 100.48), 646) for i in (1, 3, 4, 5, 6, 7, 8)]
CENTERS = BOARD + BENCH
# One visually clear empty reference per location, from disjoint frames.
REFERENCES = ["A09"] * len(BOARD) + ["B09", "C06", "D09", "A09", "A09", "A09", "D09"]
# Visual annotations before scoring. E empty, U unit, X obstructed by panel, ? excluded.
LABELS = {
    "A01": "EEEEEEEEE UUUUUEU",
    "A03": "EEEEEEEEE UUUUEEU",
    "A05": "EEEE??EEE UUUEEEU",
    "A10": "EEEEEEEEE UUUEEEU",
    "A12": "EXEEEEEEE UUUEEEU",
    "B03": "EEEEEEEEE UUUEEEU",
    "B08": "UEEEEEEEE EUUEEEU",
    "B11": "????EEEEE EUUEEEU",
    "C03": "??EEEEEEE EEUUUEU",
    "C08": "UUEEEEE?? UEUU?EU",
    "C14": "UUEEEEEEE UEUUUEU",
    "D02": "??UUUUUUU UUUUEEE",
    "D04": "E?UUUUUUU UUUUEEE",
    "D06": "E?UUUUUUU XXXXXXX",
    "D10": "E?UUUUUUU UUEUEEE",
    "D12": "E?UUUUUUU ?UEUEEE",
}


def descriptor(pixels, center):
    # Same floor/ceil and integer tile partition as describePatch.
    h, w = pixels.shape[:2]
    x, y = center
    scale = np.float32([1600, 720])
    size = np.float32([w, h])
    start = np.floor(np.float32([x - 24, y - 20]) / scale * size).astype(int)
    end = np.ceil(np.float32([x + 24, y + 20]) / scale * size).astype(int)
    edges = start + np.arange(5)[:, None] * (end - start) // 4
    xs, ys = edges.T
    return np.array([[pixels[t:b, l:r].mean(axis=(0, 1)) / 255
                      for l, r in zip(xs, xs[1:])] for t, b in zip(ys, ys[1:])], dtype=np.float32)


def gates(delta):
    tiles = delta.mean(axis=2)
    global_match = 1 - delta.mean() / 0.10 >= 0.90
    groups = tiles[:-1, :-1] + tiles[1:, :-1] + tiles[:-1, 1:] + tiles[1:, 1:]
    local = tiles.max() <= 0.10 and (groups - (tiles.sum() - groups) / 4).max() <= 0.10
    return bool(global_match), bool(global_match and local)


def score(archive, width):
    if set(REFERENCES) & LABELS.keys() or len(REFERENCES) != len(CENTERS):
        raise ValueError("Reference/test overlap or missing reference")

    def read(key):
        path = f"{WINDOWS[key[0]]}/frame-{key[1:]}.jpg"
        with archive.open(path) as stream, Image.open(stream) as im:
            if im.size != (1600, 720):
                raise ValueError(path)
            pixels = np.asarray(im.convert("RGB").resize((width, width * 9 // 20), Image.Resampling.BILINEAR))
        return [descriptor(pixels, c) for c in CENTERS]

    sources = {name: read(name) for name in set(REFERENCES)}
    baseline = [sources[name][i] for i, name in enumerate(REFERENCES)]
    # Exploratory after observing a transient glow at bench 6. The sources
    # are separate windows, never a substitute for live same-session checks.
    star = len(BOARD) + 4
    median = np.median([sources[k][star] for k in ("A09", "B09", "D09")], axis=0)
    counts = Counter()
    for name, labels in LABELS.items():
        labels = labels.replace(" ", "")
        if len(labels) != len(CENTERS) or set(labels) - set("EUX?"):
            raise ValueError(name)
        for i, (label, patch) in enumerate(zip(labels, read(name))):
            if label == "?":
                continue
            region = "board" if i < len(BOARD) else "bench"
            before, after = gates(np.abs(patch - baseline[i]))
            robust = gates(np.abs(patch - median))[1] if i == star else after
            counts[region, label, "median"] += int(robust)
            counts[region, label, "total"] += 1
            counts[region, label, "old"] += int(before)
            counts[region, label, "new"] += int(after)
    for region in ("board", "bench"):
        for label in "EUX":
            total, old, new, robust = [counts[region, label, k] for k in ("total", "old", "new", "median")]
            print(width, region, label, total, old, new, old - new, robust)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("zip", type=Path, help="GitHub Actions artifact 18164487414")
    path = parser.parse_args().zip
    if sha256(path.read_bytes()).hexdigest() != ARCHIVE:
        raise SystemExit("Unexpected recording archive")
    print("width region label total oldEmpty newEmpty extraUnknown exploratoryMedianEmpty")
    with ZipFile(path) as source:
        for size in (1600, 1280, 640):
            score(source, size)
