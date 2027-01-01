"""Research-only opening snapshots. Report bar evidence, never identities or game results."""
import io
import json
import sys
from hashlib import sha256
from pathlib import Path
from zipfile import ZipFile

import numpy as np
from PIL import Image
from replay_unit_bars import probe, segmented_score

ARCHIVE = "5a29528bc53c9529a1067923405daa57c8a6ee880b1236c348cf3eef7fe3d285"
OPENINGS = (333, 699, 766, 932, 1146, 1387, 1574, 1645, 1732, 1864, 1911)
ANCHORS = ("before_long_timer", "long_timer", "early_motion")


# Visible orange strips at the long_timer anchor, including partially
# covered bars and the single dense neutral-looking bar at 1864. Manual
# approximate centres, NOT unit counts, identities or ranked game labels.
ORANGE = {
    333: [(1038,69),(1087,118),(889,139),(845,183)],
    699: [(588,116),(959,117),(1033,82),(603,238),(1021,238),(850,243)],
    766: [(719,92),(1039,77),(754,210),(844,229),(933,205),(1027,207)],
    932: [(589,116),(959,117),(1035,71),(769,224),(852,244),(937,204),(1021,238)],
    1146: [(1033,70),(959,96),(927,137),(1053,163),(769,204),(853,198),(935,205),(1021,222)],
    1387: [(771,103),(884,120),(1053,163),(685,215),(769,220),(853,193),(936,198),(1023,211)],
    1574: [(717,72),(799,70),(961,70),(1039,70),(844,192),(933,195),(1025,196),(754,232)],
    1645: [(585,70),(661,89),(885,93),(1083,122),(682,207),(769,193),(854,175),(938,211)],
    1732: [(585,70),(661,89),(885,93),(1083,122),(682,207),(769,193),(941,141),(1106,211)],
    1864: [(799,86)],
    1911: [(559,70),(799,79),(841,119),(1091,85)],
}


# Additional windows from the same recording, annotated before running
# this fixed detector on them. These are not an independent match split.
CHECKS = {
    426: [(884,105),(959,117),(1029,93),(936,237),(1021,237)],
    493: [(735,112),(1033,96),(853,223),(936,216)],
    606: [(1033,70),(959,117),(1053,163),(891,171),(853,194)],
    863: [(1033,70),(959,117),(1053,163),(849,139),(853,194),(936,205)],
}


def candidates(im, orange):
    if orange:
        # Reuse the green segmented bar geometry. Preserve max intensity for
        # border/divider checks; do not preserve green candidates in this pass.
        r, g, b = im.astype("int16").transpose(2, 0, 1)
        mask = (r >= 151) & (r - g >= 38) & (g - b >= 10) & (g >= 72) & (g <= 185)
        gray = im.max(2)
        im = np.repeat(gray[:, :, None], 3, axis=2)
        im[mask, 0] = 75
        im[mask, 2] = 75
        out = orange_strips(im, mask, gray)
        for x, y in dense_ticks(gray, mask):
            if not any(abs(x-u) < 30 and abs(y-v) < 6 for u, v in out):
                out.append((x, y))
        return out
    out = []
    for bar in probe(im):
        l, t, z, d = bar[:4]
        x, y = (l + z) // 2, (t + d) // 2
        if 360 <= x <= 1240 and 45 <= y <= 500 and segmented_score(im, bar) >= .65:
            out.append((x, y))
    return out


def orange_strips(im, mask, gray):
    # The orange badge at the left can join the first segment. Require a
    # dark, full-width top/bottom edge instead of estimating width from runs.
    def rolling(a, width):
        cs = np.pad(a.cumsum(1, dtype=np.int32), ((0, 0), (1, 0)))
        return cs[:, width:] - cs[:, :-width]

    mask = mask[37:510, 315:1285]
    gray = gray[37:510, 315:1285]
    fill = rolling(mask, 58)
    edge = rolling(gray < 115, 58)
    strength = sum(fill[k:k + len(fill)-9] for k in range(2, 6))
    valid = ((strength >= 151) & (edge[:-9] >= 46) & (edge[9:] >= 46))
    ranked = []
    for y, x in zip(*np.where(valid)):
        x, y = int(x), int(y) + 2
        if x < 3 or x+61 > gray.shape[1]:
            continue
        band = gray[y:y+4]
        if not all((b < 115).sum(0).max() >= 4 for b in
                   (band[:, x-3:x], band[:, x+58:x+61])):
            continue
        l, t = x + 315, y + 37
        if not (360 <= l+29 <= 1240 and 45 <= t+2 <= 500):
            continue
        score = segmented_score(im, (l, t, l+58, t+4, 4))
        if score >= .65:
            ranked.append((strength[y-2, x], l+29, t+3))
    out = []
    for _, x, y in sorted(ranked, reverse=True):
        if not any(abs(x-u) < 30 and abs(y-v) < 6 for u, v in out):
            out.append((x, y))
    return out


def dense_ticks(gray, mask):
    """Independent geometric evidence when dark separators dominate the fill.
    Require repeated, nearly uniform colour peaks alternating with dark ticks,
    plus horizontal borders. No partial-bar reconstruction.
    """
    candidates = []
    for y in range(45, 501):
        bright = mask[y-2:y+2, 323:1279].sum(0) >= 3
        xs = np.flatnonzero(bright) + 323
        if len(xs) < 6:
            continue
        groups = np.split(xs, np.where(np.diff(xs) > 1)[0]+1)
        runs = [((int(g[0])+int(g[-1]))/2, len(g)) for g in groups if len(g) <= 9]
        for i in range(len(runs)-5):
            for n in range(6, min(11, len(runs)-i)+1):
                window = runs[i:i+n]
                x0, xn = window[0][0], window[-1][0]
                if not 45 <= xn-x0 <= 57:
                    continue
                step = (xn-x0)/(n-1)
                if any(abs(x-x0-k*step) > 1.6 for k, (x, _) in enumerate(window)):
                    continue
                x = round((x0+xn)/2)
                if not 360 <= x <= 1240:
                    continue
                if not all((band < 115).sum(1).max() >= 48 for band in
                           (gray[y-6:y-2,x-27:x+27], gray[y+2:y+7,x-27:x+27])):
                    continue
                band = gray[y-2:y+2]
                if not all((band[:, int(u)+1:int(v)] < 135).sum(0).max(initial=0) >= 3
                           for (u, _), (v, _) in zip(window, window[1:])):
                    continue
                candidates.append((n, x, y))
    out = []
    for _, x, y in sorted(candidates, reverse=True):
        if not any(abs(x-u) < 30 and abs(y-v) < 6 for u, v in out):
            out.append((x, y))
    return out


def pairs(a, b):
    # No greedy reuse, no inferred identities. Reject any ambiguous neighbour.
    edges = [(i, j) for i, (x, y) in enumerate(a) for j, (u, v) in enumerate(b)
             if abs(x - u) <= 14 and abs(y - v) <= 6]
    return [(i, j) for i, j in edges if sum(k == i for k, _ in edges) == 1
            and sum(k == j for _, k in edges) == 1]


def read(path, sweep=False):
    if sha256(path.read_bytes()).hexdigest() != ARCHIVE:
        raise ValueError("Expected artifact 18391756846")
    with ZipFile(path) as z:
        index = json.loads(z.read("frame-index.json"))
        frames = {}
        for entry in index["frames"]:
            key = entry["candidate"], entry["anchor"]
            raw = z.read(entry["file"])
            if key in frames or sha256(raw).hexdigest() != entry["sha256"]:
                raise ValueError("Frame integrity")
            with Image.open(io.BytesIO(raw)) as image:
                if image.size != (1600, 720):
                    raise ValueError("Unexpected resolution")
                if (sweep or (key[0] in OPENINGS and key[1] in ANCHORS) or
                        (key[0] in CHECKS and key[1] == "long_timer")):
                    im = np.asarray(image.convert("RGB"))
                    green = candidates(im, False) if key[0] in OPENINGS and key[1] in ANCHORS else []
                    frames[key] = [green, candidates(im, True)]
                else:
                    frames[key] = None
        if len(frames) != 132:
            raise ValueError("Incomplete index")
        return frames


def run(frames):
    print("window green(before,open,early,pairs01,pairs12) orange(same)")
    total = np.zeros(3, dtype=int)
    for window in OPENINGS:
        row = []
        for color in range(2):
            a, b, c = [frames[window, anchor][color] for anchor in ANCHORS]
            row.extend([len(a), len(b), len(c), len(pairs(a, b)), len(pairs(b, c))])
        b = frames[window, "long_timer"][1]
        truth = ORANGE[window]
        hits = len(pairs(b, truth))
        total += [hits, len(truth), len(b)-hits]
        print(window, *row, "matched", hits, len(truth), "extra", len(b)-hits)
    print("orange totals: matched, visible, extra", *total)
    check = np.zeros(3, dtype=int)
    for window, truth in CHECKS.items():
        detected = frames[window, "long_timer"][1]
        hits = len(pairs(detected, truth))
        check += [hits, len(truth), len(detected)-hits]
        print("check", window, hits, len(truth), len(detected)-hits)
    print("check totals: matched, visible, extra", *check)


if __name__ == "__main__":
    sweep = "--sweep" in sys.argv[2:]
    frames = read(Path(sys.argv[1]), sweep)
    run(frames)
    if sweep:
        for anchor in ("pre", *ANCHORS, "tail_before", "tail_after"):
            counts = [len(data[1]) for (_, a), data in frames.items() if a == anchor]
            if len(counts) != 22:
                raise ValueError("Incomplete anchor coverage")
            print("orange sweep", anchor, len(counts), sum(counts), sum(n > 0 for n in counts))
