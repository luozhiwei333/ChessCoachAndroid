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


def ring_candidates(rgb):
    """Return all probe-supported rows, not a claim that a ring is visible or owned."""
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
    return found


def observe(rgb):
    """Return a row, icon and numeral appearance for a single visible yellow ring."""
    found = ring_candidates(rgb)
    return found[0] if len(found) == 1 else None


def corr(a,b):
    return similarity((True,a), (True,b))


def classify_reason(observed, old, new):
    """Keep the original gates; record the first unmet gate without guessing a cause."""
    if not observed:
        return "?", "NO_UNIQUE_RING"
    if min(corr(observed[1], v[1]) for v in (old,new)) < .85:
        return "?", "ICON_MISMATCH"
    a,b = (corr(observed[2], v[2]) for v in (old,new))
    if max(a,b) < .85:
        return "?", "NUMERAL_LOW_SIMILARITY"
    if abs(a-b) < .12:
        return "?", "NUMERAL_AMBIGUOUS"
    return ("A" if a>b else "B"), "MATCH"


def classify(observed, old, new):
    return classify_reason(observed, old, new)[0]


def trace_sample(candidates, old, new):
    """Only return anonymous candidate-row and gate information, never image data."""
    rows = tuple(row for row, _, _ in candidates)
    if len(candidates) != 1:
        return "?", "NO_RING_SUPPORT" if not candidates else "MULTIPLE_RING_SUPPORT", rows
    state, reason = classify_reason(candidates[0], old, new)
    return state, reason, rows


def trace_runs(samples, old, new):
    """Run lengths preserve ordering and every unknown; row movement is not identity."""
    return [(state, reason, rows, len(list(group)))
            for (state, reason, rows), group in groupby(
                trace_sample(candidates, old, new) for candidates in samples)]


def confirmed(states):
    """First sustained later appearance; reject a return to A after any B."""
    if "B" not in states or "A" in states[states.index("B"):]:
        return None
    start = states.find("B" * (HZ+1))
    return None if start < 0 else start+HZ


def candidate_series(source, start, count):
    raw = subprocess.check_output([
        "ffmpeg", "-v", "error", "-nostdin", "-xerror", "-ss", str(start),
        "-i", str(source), "-map", "0:v:0", "-an", "-frames:v", str(count),
        "-vf", "fps=4,crop=160:208:1432:64", "-pix_fmt", "rgb24", "-f", "rawvideo", "-"])
    if len(raw) != count * SIZE:
        raise ValueError("Incomplete window")
    return [ring_candidates(raw[i:i+SIZE]) for i in range(0,len(raw),SIZE)]


def series(source, start, count):
    return [found[0] if len(found) == 1 else None
            for found in candidate_series(source, start, count)]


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
        samples = candidate_series(source,start,21*HZ)
        trace = trace_runs(samples, old, new)
        states = "".join(state * count for state, _, _, count in trace)
        runs = [(state,len(list(g))) for state,g in groupby(states)]
        print("RING4", s, old[0], new[0], start, runs, "confirmed_tick", confirmed(states),
              flush=True)
        print("RING_TRACE4", s, start, trace, flush=True)


if __name__ == "__main__":
    main(Path(sys.argv[1]))
