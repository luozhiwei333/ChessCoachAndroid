"""Pinned HUD-label metadata audit of candidate battles, never outcome labels.

No video pixels, inferred player identity or runtime/action/training output.
"""
import ast
import csv
from collections import Counter, defaultdict
from dataclasses import dataclass
from hashlib import sha1
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]
# Exact Git blob IDs of the reviewed inputs; deliberately fail on source drift.
PINNED = {
    "tools/hud/timeline.csv": "e2f269fe07bcd1d1ecb012ee4d55e3b5c89b57ce",
    "tools/hud/labels.csv": "12996c5347345ba43522b8eb000e491080ddad66",
    "tools/board/extract_formation_windows.py": "d3a870c9c70e65f50dec5ddd5979bb207f79ac98",
}


@dataclass(frozen=True)
class Reading:
    half_second: int
    hp: int
    source: str


def pinned_text(root, name):
    raw = (root / name).read_bytes()
    blob = sha1(f"blob {len(raw)}\0".encode("ascii") + raw).hexdigest()
    if blob != PINNED[name]:
        raise ValueError(f"Input drift: {name}")
    return raw.decode("utf-8")


def parse_hp(label):
    if label in ("-", "?"):
        return None
    if not re.fullmatch(r"[0-9]{1,3}", label) or not 0 <= int(label) <= 100:
        raise ValueError("Invalid HP label")
    return int(label)


def resolve_samples(rows):
    """Merge exact timestamp duplicates only when all labels agree and are usable."""
    by_time = defaultdict(list)
    for half_second, hp, source in rows:
        if half_second < 0:
            raise ValueError("Unexpected source timestamp")
        by_time[half_second].append((hp, source))
    resolved = []
    for half_second, seen in sorted(by_time.items()):
        values = {hp for hp, _ in seen}
        if len(values) != 1 or None in values:
            continue
        resolved.append(Reading(half_second, next(iter(values)),
                                "+".join(sorted({src for _, src in seen}))))
    return resolved


def load_inputs(root=ROOT):
    dense = list(csv.DictReader(pinned_text(root, "tools/hud/timeline.csv").splitlines()))
    native = list(csv.DictReader(pinned_text(root, "tools/hud/labels.csv").splitlines()))
    if len(dense) != 113 or len({r["second"] for r in dense}) != 113:
        raise ValueError("Unexpected dense labels")
    rows = [(2 * int(r["second"]), parse_hp(r["hp"]), "dense") for r in dense]
    native_keys = set()
    for row in native:
        m = re.fullmatch(r"(\d\d)m(\d\d)-(\d\d)m(\d\d)", row["window"])
        if not m:
            raise ValueError("Invalid native window")
        minute, second, end_min, end_sec = map(int, m.groups())
        start, end = minute * 60 + second, end_min * 60 + end_sec
        first, last = int(row["first"]), int(row["last"])
        if not 0 <= second < 60 or not 0 <= end_sec < 60 or not 1 <= first <= last <= 2 * (end - start):
            raise ValueError("Invalid labelled native interval")
        hp = parse_hp(row["hp"])
        for index in range(first, last + 1):
            key = row["window"], index
            if key in native_keys:
                raise ValueError("Duplicate native label")
            native_keys.add(key)
            rows.append((start * 2 + index - 1, hp, "native"))
    if len(native_keys) != 242:
        raise ValueError("Unexpected native labels")

    # Read the extractor's literal candidate index, without executing extractor code.
    source = pinned_text(root, "tools/board/extract_formation_windows.py")
    assignments = [node.value for node in ast.parse(source).body if isinstance(node, ast.Assign)
                   and any(isinstance(t, ast.Name) and t.id == "WINDOWS" for t in node.targets)]
    if len(assignments) != 1:
        raise ValueError("Missing candidate index")
    windows = ast.literal_eval(assignments[0])
    if (len(windows) != 22 or any(not (0 <= s < c < e) for s,c,e in windows)
            or windows != sorted(windows) or len({w[0] for w in windows}) != 22):
        raise ValueError("Invalid candidate index")
    return windows, resolve_samples(rows)


def bracket(window, windows, readings, wide=False):
    """Numbers only, from explicitly readable samples within bounded windows.

    The low-timer candidate is not a verified combat result/end. Even a drop
    can span unidentified contexts. No missing data interpolation.
    """
    s, c, e = window
    before_min = c - 17 if wide else s - 3
    after_max = e + 20 if wide else e + 10
    earlier = [r for r in readings if before_min * 2 <= r.half_second <= (c - 1) * 2]
    later = [r for r in readings if (e + 4) * 2 <= r.half_second <= after_max * 2]
    if not earlier or not later:
        return None, None, "missing_pair"
    before = max(earlier, key=lambda r: r.half_second)
    after = min(later, key=lambda r: r.half_second)
    # Reject brackets which cross another indexed candidate; the index may still
    # miss other rounds, and this check does not establish phase or ownership.
    if any(other != window and other[0] * 2 <= after.half_second
           and (other[2] + 4) * 2 >= before.half_second for other in windows):
        return None, None, "other_candidate_overlap"
    if after.hp < before.hp:
        kind = "ring_decreased"
    elif after.hp > before.hp:
        kind = "ring_increased"
    else:
        kind = "ring_unchanged"
    return before, after, kind


def audit(windows, readings):
    strict, wide = Counter(), Counter()
    for window in windows:
        a,b,kind = bracket(window, windows, readings)
        aa,bb,other = bracket(window, windows, readings, wide=True)
        strict[kind] += 1
        wide[other] += 1
        def show(r):
            return "-" if r is None else f"{r.half_second/2:g}s:{r.hp}({r.source})"
        print(window[0], f"strict={kind} {show(a)} -> {show(b)}",
              f"wide={other} {show(aa)} -> {show(bb)}", "outcome=UNKNOWN")
    print("strict",dict(sorted(strict.items())))
    print("wide",dict(sorted(wide.items())))
    print("admitted_outcomes",0,"explicit_result_pixel_review=INCOMPLETE")
    return strict, wide


if __name__ == "__main__":
    windows, readings = load_inputs()
    print("windows", len(windows), "readable_unique_ring_samples", len(readings))
    audit(windows, readings)
