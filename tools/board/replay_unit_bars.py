"""Offline Python mirror of BoardUnitVision candidate filtering. Does not score identity."""
import sys
from hashlib import sha256
from zipfile import ZipFile

from PIL import Image
import numpy as np
from pathlib import Path
import math

def probe(im):
    h, w = im.shape[:2]
    s = h / 1097
    r, g, b = im.transpose(2, 0, 1).astype('int16')
    m = (g > 150) & (g - r > 35) & (b > 60)
    mx = im.max(2)
    mn = im.min(2)
    white = (mx > 185) & (mx - mn < 40)
    bars = []
    for y in np.where(m.sum(1) >= 6)[0]:
        ids = np.where(m[y])[0]
        for run in np.split(ids, np.where(np.diff(ids) > max(1, int(6 * s)) + 1)[0] + 1):
            l = int(run[0])
            z = int(run[-1]) + 1
            if not max(8, int(55 * s)) <= z - l <= int(150 * s):
                continue
            for a in bars:
                if 0 <= y - a[3] <= max(1, int(2 * s)) and min(a[2], z) - max(a[0], l) > 0.6 * min(z - l, a[2] - a[0]):
                    a[:] = (min(a[0], l), a[1], max(a[2], z), y + 1, a[4] + 1)
                    break
            else:
                bars.append([l, y, z, y + 1, 1])
    for l, t, z, d, n in bars:
        if not max(2, int(4 * s)) <= d - t <= int(20 * s) or n < max(2, math.ceil(4 * s)) or t / h > 0.94:
            continue
        a = max(1, int(3 * s))
        b = max(1, int(4 * s))
        if t < a or d + b > h:
            continue
        u = (mx[t - a:t, l:z] < 70).mean()
        v = (mx[d:d + b, l:z] < 70).mean()
        f = white[max(0, t - int(6 * s)):d + int(6 * s), max(0, l - int((d - t) * 4.5)):l].sum()
        yield [l, t, z, d, n, min(u, v) >= 0.55 and f <= max(5, int(25 * s * s))]

def segmented_score(im, bar, divider_threshold=155):
    h, w = im.shape[:2]
    s = h / 720
    l, t, z, d, n = bar[:5]
    if not (w > 2 * h and 0.07 * h <= z - l <= 0.098 * h and (0.005 * h <= d - t <= 0.011 * h)):
        return False
    pad = max(1, math.ceil(3 * s))
    if l < pad or t < pad or d + pad > h:
        return False

    def dark(a):
        return a.max(2) < 115
    if any((dark(a).mean(1).max() < 0.7 for a in (im[t - pad:t, l:z], im[d:d + pad, l:z]))):
        return False
    if dark(im[t:d, l - pad:l]).mean(0).max() < 0.65:
        return False
    strip = im[t:d, l:z].astype('int16')
    r, g, b = strip.transpose(2, 0, 1)
    m = (g > 150) & (g - r > 35) & (b > 60)
    cols = m.mean(0)
    a = int((z - l) * 0.15)
    if m.mean() < 0.55:
        return False
    for x in range(a, z - l - a):
        if (strip[:, x].max(1) < divider_threshold).mean() >= 0.6 and cols[x - a:x].max() >= 0.65 and (cols[x + 1:x + a + 1].max() >= 0.65):
            return min(float(m.mean()), n / (d - t), 0.85)
    return False


# Approximate visible green unit-bar centers in native 1600 x 720 frames.
# Count visible bars including dragged units. No player bars, red bars or identities.
# The first three frames were used during development. Others are spot checks.
CASES = {
    "11m07-11m13/frame-05.jpg": [(610,269),(703,245),(798,255),(892,245),(890,320),(525,430),
                                 (381,575),(486,574),(589,562),(694,572),(795,570),(1212,564)],
    "18m23-18m30/frame-08.jpg": [(518,280),(610,269),(703,245),(798,254),(891,222),(986,249),
                                 (525,422),(1046,464),(378,571),(486,560),(587,571),(795,554),
                                 (902,570),(1212,564)],
    "29m38-29m44/frame-12.jpg": [(798,238),(846,278),(1051,289),(946,305),(650,313),(748,332),
                                 (590,333),(520,409),(1176,417),(632,427),(589,555),(692,556),
                                 (477,560),(898,566)],
    "11m24-11m30/frame-03.jpg": [(610,269),(703,245),(798,254),(892,242),(525,430),(381,575),
                                 (486,574),(589,562),(694,572),(795,570),(1212,564)],
    "10m08-10m24/frame-26.jpg": [(807,184),(768,206),(802,263),(880,255),(558,426)],
    "27m28-27m44/frame-10.jpg": [(634,225),(990,243),(810,246),(855,285),(948,309),(671,318),
                                 (764,335),(556,406),(658,445),(1168,414)],
    "21m04-21m20/frame-16.jpg": [],
}


def match(candidates, truth):
    remaining = set(truth)
    extra = hits = 0
    for x, y in candidates:
        near = [pt for pt in remaining if abs(pt[0] - x) <= 14 and abs(pt[1] - y) <= 6]
        if len(near) == 1:
            remaining.remove(near[0])
            hits += 1
        else:
            extra += 1
    return hits, extra


def run(archive, floor_sampling):
    print("floor" if floor_sampling else "bilinear")
    print("width frame labels baselineHits baselineExtra newHits newExtra eligibleHits eligibleExtra")
    for width in (1600, 1280, 640):
        total = np.zeros(7, dtype=int)
        for name, truth in CASES.items():
            with archive.open(name) as stream, Image.open(stream) as source:
                if source.size != (1600, 720):
                    raise ValueError(name)
                rgb = source.convert("RGB")
                height = width * 9 // 20
                if floor_sampling:
                    # Mirror the index calculation in CaptureService.imageToSmallBitmap.
                    scale = np.float32(source.width / width)
                    ys = (np.arange(height, dtype=np.float32) * scale).astype(int)
                    xs = (np.arange(width, dtype=np.float32) * scale).astype(int)
                    im = np.asarray(rgb)[ys[:, None], xs]
                else:
                    im = np.asarray(rgb.resize((width, height), Image.Resampling.BILINEAR))
            old, updated, eligible = [], [], []
            for bar in probe(im):
                left, top, right, bottom = bar[:4]
                center = ((left + right) * 800 / width, (top + bottom) * 800 / width)
                if bar[-1]:
                    old.append(center)
                score = segmented_score(im, bar)
                if score >= 0.65:
                    eligible.append(center)
                if bar[-1] or score:
                    updated.append(center)
            row = [len(truth), *match(old, truth), *match(updated, truth), *match(eligible, truth)]
            print(width, name, *row)
            total += row
        print(width, "total", *total)


if __name__ == "__main__":
    from compare_bench_reference import ARCHIVE
    path = Path(sys.argv[1])
    if sha256(path.read_bytes()).hexdigest() != ARCHIVE:
        raise SystemExit("Expected GitHub Actions artifact 18205172072")
    with ZipFile(path) as archive:
        run(archive, False)
        run(archive, True)
