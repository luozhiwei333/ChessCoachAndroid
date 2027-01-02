"""Audit timing and coverage only, never attach outcome labels to board inputs."""
from collections import Counter
import json
from math import sqrt
from pathlib import Path
import sys
from zipfile import ZipFile


def normalized(values):
    mean = sum(values) / len(values)
    offsets = tuple(x - mean for x in values)
    length = sqrt(sum(x*x for x in offsets))
    return tuple(x / length for x in offsets) if length else ()


def feature(image):
    from replay_round_markers import badge
    digits = image.crop((597, 225, 606, 235)).convert("L")
    return badge(image), normalized(digits.tobytes())


def similarity(a, b):
    if not a[0] or a[0] != b[0] or not a[1] or len(a[1]) != len(b[1]):
        return -1
    return sum(x*y for x,y in zip(a[1], b[1]))


def phase(sample, old, new):
    left, right = similarity(sample, old), similarity(sample, new)
    if max(left, right) < .85 or abs(left-right) < .10:
        return "?"
    return "A" if left > right else "B"


def transition(sequence):
    """Unique adjacent AA->BB with no earlier B or later A, else abstain."""
    start = sequence.find("AABB")
    if start < 0 or "B" in sequence[:start] or "A" in sequence[start+4:]:
        return None
    return start + 2


def check_index(index, source, windows):
    if index["sourceSha256"] != source:
        raise ValueError("Source mismatch")
    times = {}
    for s, c, e in windows:
        times[s, "before_long_timer"] = c-1
        times[s, "long_timer"] = c
        times[s, "tail_after"] = e+4
    actual = {}
    for row in index["frames"]:
        key = row["candidate"], row["anchor"]
        if key[1] in ("before_long_timer", "long_timer", "tail_after"):
            if key in actual:
                raise ValueError("Repeated anchor")
            actual[key] = row["approx_source_second"]
    if actual != times:
        raise ValueError("Anchors do not match candidate index")


def inventory(native, windows):
    """Only c-1 and c may reach stable_cells. Other roles never supply positions."""
    from extract_purchase_windows import SOURCE
    from formation_cells import stable_cells, PROFILES
    from replay_formation_pairs import read
    from replay_outer_rank_check import CHECK, inspect

    risks, tails = {}, {}
    def collect(key, image):
        if key[1] == "tail_after":
            tails[key[0]] = feature(image.resize((640, 288)))
        elif key[1] in ("before_long_timer", "long_timer"):
            inspect(key, image, risks)

    frames = read(native, extra_openings=CHECK, on_frame=collect)
    with ZipFile(native) as z:
        check_index(json.loads(z.read("frame-index.json")), SOURCE, windows)
    coverage = {}
    for s, _, _ in windows:
        before, opening = (s, "before_long_timer"), (s, "long_timer")
        profile = PROFILES.get(s) or (CHECK[s][0] if s in CHECK else None)
        if risks.get(before, True) or risks.get(opening, True):
            coverage[s] = "panel_risk"
        elif not profile:
            coverage[s] = "no_profile"
        else:
            counts = tuple(len(stable_cells(profile, color, frames[before][i], frames[opening][i]))
                           for i, color in enumerate(("green", "orange")))
            coverage[s] = "partial_both" if all(counts) else "missing_side"
    return coverage, tails


def badge_series(archive, times):
    from PIL import Image
    # Caller has already checked the dense ZIP with replay_round_markers.replay.
    result = {}
    with ZipFile(archive) as z:
        for sheet in sorted({t//16 for t in times}):
            with z.open(f"sheets/dense-{sheet+1:03}.jpg") as f, Image.open(f) as image:
                for t in range(16*sheet, 16*sheet+16):
                    if t in times:
                        r, col = divmod(t%16, 4)
                        x, y = col * 640, r * 380
                        result[t] = feature(image.crop((x,y,x+640,y+288)).convert("RGB"))
    return result


def main(dense, native):
    from audit_battle_outcome_metadata import load_inputs
    from replay_round_markers import replay, REVIEW
    windows, _ = load_inputs()
    coverage, tails = inventory(native, windows)
    markers = replay(dense)
    selected = [(s,c,e) for s,c,e in windows if markers[s] != "UNKNOWN"]
    times = set()
    for s,c,e in selected:
        times.update((s, REVIEW[s][3]))
        times.update(range(c-1, e+15))
    features = badge_series(dense, times)
    offsets = []
    tail_counts = Counter()
    joint = Counter()
    for s,c,e in selected:
        old, new = features[s], features[REVIEW[s][3]]
        states = "".join(phase(features[t], old, new) for t in range(c-1, e+15))
        edge = transition(states)
        offset = None if edge is None else c-1 + edge - e
        if offset is not None:
            offsets.append(offset)
        native_state = phase(tails[s], old, new)
        dense_state = states[e+4-(c-1)]
        tail = native_state if native_state == dense_state else "?"
        tail_counts[tail] += 1
        joint[coverage[s], markers[s]] += 1
        print("REVIEW", s, "first_B_minus_e", offset, "tail_pair", tail, coverage[s])
    print("OFFSETS", len(offsets), (min(offsets), max(offsets)) if offsets else None)
    print("TAIL_PAIRS", dict(tail_counts))
    print("COVERAGE", dict(joint), "unknown_results", len(windows), "trainable", 0)


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
