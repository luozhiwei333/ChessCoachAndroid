"""Bounded offline geometry sensitivity audit, not an alternate ring recognizer."""
from collections import Counter
from pathlib import Path
import subprocess
import sys

if __package__:
    from .replay_ring_lag import HZ, SIZE, WIDTH, ring_candidates
else:
    from replay_ring_lag import HZ, SIZE, WIDTH, ring_candidates

HEIGHT = SIZE // (WIDTH * 3)
ROW_CENTERS = (108, 167, 226)
ORIGIN_X, ORIGIN_Y = 1432, 64
DX, DY = 6, 8


def integral(rgb):
    if len(rgb) != SIZE:
        raise ValueError("Truncated ring crop")
    # Prefix sum of the exact existing yellow predicate, with one zero border.
    table = [[0] * (WIDTH + 1)]
    for y in range(HEIGHT):
        row, running = [0], 0
        above = table[-1]
        for x in range(WIDTH):
            i = (y * WIDTH + x) * 3
            r, g, b = rgb[i:i+3]
            running += r > 175 and g > 130 and b < 80 and r-b > 120
            row.append(above[x+1] + running)
        table.append(row)
    return table


def support(table, cy, dx=0, dy=0):
    """Return the four 5x5 counts; never clip probes at the crop boundary."""
    if cy not in ROW_CENTERS or not -DX <= dx <= DX or not -DY <= dy <= DY:
        raise ValueError("Outside bounded experiment")
    output = []
    for x, y in ((1567,cy),(1532,cy+34),(1508,cy+24),(1556,cy+24)):
        x0, y0 = x+dx-ORIGIN_X-2, y+dy-ORIGIN_Y-2
        x1, y1 = x0+5, y0+5
        if not (0 <= x0 < x1 <= WIDTH and 0 <= y0 < y1 <= HEIGHT):
            raise ValueError("Partial probe")
        output.append(table[y1][x1]-table[y0][x1]-table[y1][x0]+table[y0][x0])
    return tuple(output)


def geometry(rgb):
    """Return fixed rows and all rows with a qualifying offset; no identity is assigned."""
    table = integral(rgb)
    fixed, shifted = [], []
    for row, cy in enumerate(ROW_CENTERS, 1):
        counts = support(table,cy)
        if min(counts) >= 10:
            fixed.append(row)
        hits = []
        for dx in range(-DX, DX+1):
            for dy in range(-DY, DY+1):
                score = min(support(table,cy,dx,dy))
                if score >= 10:
                    hits.append((dx,dy,score))
        if hits:
            # Deterministic diagnostic tie break only. More than one hit is not identity.
            dx,dy,score = min(hits,key=lambda h:(-h[2],abs(h[0])+abs(h[1]),h[0],h[1]))
            shifted.append((row,len(hits),dx,dy,score))
    return tuple(fixed), tuple(shifted)


def bucket(fixed, shifted):
    rows = tuple(row for row, *_ in shifted)
    if not set(fixed).issubset(rows):
        raise ValueError("Zero-offset support lost")
    if fixed:
        return "FIXED_UNIQUE" if len(fixed) == 1 else "FIXED_MULTIPLE"
    if not rows:
        return "NO_OFFSET_SUPPORT"
    return "SHIFT_ONLY_UNIQUE" if len(rows) == 1 else "SHIFT_ONLY_MULTIPLE"


def raw_series(source,start,count):
    raw = subprocess.check_output([
        "ffmpeg","-v","error","-nostdin","-xerror","-ss",str(start),"-i",str(source),
        "-map","0:v:0","-an","-frames:v",str(count),"-vf","fps=4,crop=160:208:1432:64",
        "-pix_fmt","rgb24","-f","rawvideo","-"])
    if len(raw) != count*SIZE:
        raise ValueError("Incomplete geometry window")
    return (raw[i:i+SIZE] for i in range(0,len(raw),SIZE))


def main(source):
    from extract_formation_windows import WINDOWS
    from extract_purchase_windows import SOURCE,digest
    if source.stat().st_size != 1951853732 or digest(source) != SOURCE:
        raise ValueError("Wrong recording")
    totals = Counter()
    for s,_,e in WINDOWS:
        if s not in (333,606,863,1146):
            continue
        start=e-10
        counts=Counter()
        shift_only=[]
        for tick,rgb in enumerate(raw_series(source,start,21*HZ)):
            fixed,shifted=geometry(rgb)
            if fixed != tuple(row for row,_,_ in ring_candidates(rgb)):
                raise ValueError("Original fixed probe discrepancy")
            category=bucket(fixed,shifted)
            counts[category]+=1
            if category.startswith("SHIFT_ONLY"):
                shift_only.append((tick,shifted))
        totals.update(counts)
        print("RING_GEOMETRY4",s,start,dict(sorted(counts.items())), "offset_only",shift_only,flush=True)
    print("GEOMETRY_ONLY",dict(sorted(totals.items())), "identity_claims",0, "outcomes",0)


if __name__ == "__main__":
    main(Path(sys.argv[1]))
