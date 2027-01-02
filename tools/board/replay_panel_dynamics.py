"""Replay the pinned native panel archive. Descriptive measurements only."""
from fractions import Fraction
from hashlib import sha256
from itertools import groupby
import json
import sys
from zipfile import ZipFile

INDEX_SHA = "8af716d8dfa092fa38d2d2668e233c274c3d9d5bdba035dfeac315871ec889cf"
HEADER = b"P6\n336 608\n255\n"
# Three equipment squares, skill icon and portrait. Compare against last frame.
BOXES = ((36,470,62), (137,470,62), (237,470,62), (24,324,60), (22,52,62))
SKIP = 4  # Manual exclusion of opening animation on these four specific runs.


def split_runs(rows):
    result = []
    prev = None
    for row in rows:
        if prev and (row["index"] <= prev["index"] or row["pts"] <= prev["pts"]):
            raise ValueError("Unordered frames")
        if not prev or row["index"] != prev["index"] + 1:
            result.append([])
        result[-1].append(row)
        prev = row
    return result


def bar_width(rgb):
    """Last cyan column on two scanlines. Zero means no cyan detected."""
    ends = []
    for y in (190, 203):
        end = 0
        for x in range(25, 310):
            i = (336 * y + x) * 3
            red, green, blue = rgb[i:i+3]
            if green > 48 and blue - red > 28:
                end = x - 24
        ends.append(end)
    if abs(ends[0] - ends[1]) > 1:
        return None
    return ends[0]


def crop(rgb, x, y, size):
    start = (336 * y + x) * 3
    return b"".join(rgb[i:i+size*3] for i in range(start, start+size*1008, 1008))


def pixels(z, row):
    raw = z.read(row["file"])
    if (len(raw) != len(HEADER)+336*608*3 or not raw.startswith(HEADER)
            or sha256(raw).hexdigest() != row["sha256"]):
        raise ValueError("Invalid panel crop")
    return raw[len(HEADER):]


def transition_bounds(before, after, unit):
    """Brackets for display changes, with no interpolation or game tick inference."""
    if before >= after:
        raise ValueError("Invalid transition")
    return (before * unit, after * unit)


def report(z, rows, unit):
    if len(rows) <= SKIP:
        raise ValueError("Window too short")
    ref = pixels(z, rows[-1])
    targets = [crop(ref, *box) for box in BOXES]
    peaks = [0.0] * len(BOXES)
    widths = []
    for i, row in enumerate(rows):
        rgb = pixels(z, row)
        if i < SKIP:
            continue
        for j, box in enumerate(BOXES):
            diffs = (abs(a-b) for a,b in zip(crop(rgb, *box), targets[j]))
            peaks[j] = max(peaks[j], sum(diffs) / len(targets[j]))
        widths.append((row, bar_width(rgb)))
    print("WINDOW", rows[0]["index"], rows[-1]["index"], "compared", len(widths),
          "peak_rgb_mad", [round(x, 2) for x in peaks])
    prev = None
    for width, block in groupby(widths, key=lambda item: item[1]):
        points = [r for r, _ in block]
        print("BAR_PX", width, points[0]["index"], points[-1]["index"])
        if prev is not None and prev[1] is not None and width is not None:
            lo, hi = transition_bounds(prev[0]["pts"], points[0]["pts"], unit)
            print("EDGE_SECONDS", f"{float(lo):.6f}", f"{float(hi):.6f}")
        prev = (points[-1], width)


def main(path):
    with ZipFile(path) as z:
        raw = z.read("index.json")
        if sha256(raw).hexdigest() != INDEX_SHA:
            raise ValueError("Expected index from 18442133209")
        data = json.loads(raw)
        for rows in split_runs(data["candidates"]):
            report(z, rows, Fraction(data["timeBase"]))


if __name__ == "__main__":
    main(sys.argv[1])
