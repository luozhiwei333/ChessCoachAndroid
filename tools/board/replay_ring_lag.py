"""Fixed-source offline audit of display lag. No image, player or outcome export."""
from itertools import groupby
from pathlib import Path
import subprocess
import sys

if __package__:
    from .audit_round_alignment import normalized, similarity
else:
    from audit_round_alignment import normalized, similarity

WIDTH = 160
SIZE = WIDTH * 208 * 3
HZ = 4


def observe(rgb):
    """Return a row, icon and numeral appearance for a single visible yellow ring."""
    if len(rgb) != SIZE:
        raise ValueError("Truncated ring crop")

    def pixel(x, y):
        i = ((y-64)*WIDTH + (x-1432))*3
        return rgb[i:i+3]

    def yellow(x,y):
        r,g,b = pixel(x,y)
        return r > 175 and g > 130 and b < 80 and r-b > 120

    def patch(box):
        x1,y1,x2,y2 = box
        return normalized([sum(pixel(x,y)) for y in range(y1,y2) for x in range(x1,x2)])

    found = []
    for row, cy in enumerate((108,167,226), 1):
        # The upper arc shrinks with HP. Require all four lower/right probes. Leave the left edge open for the HP tab.
        support = [sum(yellow(x+dx, y+dy) for dx in range(-2,3) for dy in range(-2,3))
                   for x,y in ((1567,cy),(1532,cy+34),
                               (1508,cy+24),(1556,cy+24))]
        if min(support) >= 10:
            found.append((row, patch((1512,cy-18,1552,cy+18)),
                          patch((1449,cy-11,1498,cy+12))))
    return found[0] if len(found) == 1 else None


def corr(a,b):
    return similarity((True,a), (True,b))


def classify(observed, old, new):
    if not observed or min(corr(observed[1], v[1]) for v in (old,new)) < .85:
        return "?"
    a,b = (corr(observed[2], v[2]) for v in (old,new))
    if max(a,b) < .85 or abs(a-b) < .12:
        return "?"
    return "A" if a>b else "B"


def confirmed(states):
    """First sustained later appearance; reject a return to A after any B."""
    if "B" not in states or "A" in states[states.index("B"):]:
        return None
    start = states.find("B" * (HZ+1))
    return None if start < 0 else start+HZ


def series(source, start, count):
    raw = subprocess.check_output([
        "ffmpeg", "-v", "error", "-nostdin", "-xerror", "-ss", str(start),
        "-i", str(source), "-map", "0:v:0", "-an", "-frames:v", str(count),
        "-vf", "fps=4,crop=160:208:1432:64", "-pix_fmt", "rgb24", "-f", "rawvideo", "-"])
    if len(raw) != count * SIZE:
        raise ValueError("Incomplete window")
    return [observe(raw[i:i+SIZE]) for i in range(0,len(raw),SIZE)]


def main(source):
    from extract_formation_windows import WINDOWS
    from extract_purchase_windows import SOURCE, digest
    from replay_round_markers import REVIEW
    if source.stat().st_size != 1951853732 or digest(source) != SOURCE:
        raise ValueError("Wrong recording")
    for s,c,e in WINDOWS:
        if s not in (333,606,863,1146):
            continue
        old = series(source, c-1, 1)[0]
        new = series(source, REVIEW[s][3], 1)[0]
        if not old or not new or corr(old[1],new[1]) < .85 or corr(old[2],new[2]) > .73:
            print("RING_REF_UNKNOWN", s, "before", bool(old), "after", bool(new))
            continue
        start = e-10
        states = "".join(classify(obs,old,new) for obs in series(source,start,21*HZ))
        runs = [(state,len(list(g))) for state,g in groupby(states)]
        print("RING4", s, old[0], new[0], start, runs, "confirmed_tick", confirmed(states),
              flush=True)


if __name__ == "__main__":
    main(Path(sys.argv[1]))
