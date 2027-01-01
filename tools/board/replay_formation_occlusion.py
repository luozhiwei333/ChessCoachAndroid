"""Same-match panel-occlusion evidence audit, without current-state inference."""
import json
import sys
from collections import Counter
from pathlib import Path
from zipfile import ZipFile

from formation_cells import stable_cells
from formation_occlusion_evidence import historical_brackets
from replay_formation_pairs import ANCHORS, read
from replay_outer_rank_check import CHECK, compare, inspect

# Manually inspected opaque panel rectangles on the opening frames.
# These are not an automatic detector and apply only to the pinned archive.
MASKS = {
    1318: ((837, 0, 1306, 397),),
    1504: ((900, 100, 1180, 550), (1255, 66, 1570, 452)),
}


def simulate_masked_opening(profile, color, before, opening, after, seconds, masks):
    """Drop centre candidates under artificial masks; not a pixel detector test."""
    visible = [(x, y) for x, y in opening
               if not any(x0 <= x < x1 and y0 <= y < y1
                          for x0, y0, x1, y1 in masks)]
    unmasked = set(stable_cells(profile, color, before, opening))
    masked = set(stable_cells(profile, color, before, visible))
    bracketed = set(historical_brackets(
        profile, color, before, visible, after, seconds=seconds,
        panel_flags=(False, True, False), masks=masks))
    return unmasked, masked, bracketed


def stress(frames, risks, seconds):
    totals = Counter()
    # Fixed artificial centre-candidate masks on the four unflagged check
    # windows. Independent of the two actual panel geometries above.
    masks = [((x, 0, x + 300, 500),) for x in (500, 800, 1100)]
    for w, (profile, green, orange) in CHECK.items():
        keys = [(w, a) for a in ANCHORS]
        if any(risks.get(key, True) for key in keys):
            continue
        for i, (color, ranks) in enumerate((("green", green), ("orange", orange))):
            before, opening, after = [frames[key][i] for key in keys]
            for mask in masks:
                unmasked, masked, bracketed = simulate_masked_opening(
                    profile, color, before, opening, after,
                    [seconds[key] for key in keys], mask)
                labels = {(rank, int(c)) for rank, cols in zip((0, 3), ranks)
                          for c in cols}
                hidden = (unmasked - masked) & labels
                totals.update(cases=1, previously_direct_hidden=len(hidden),
                              prior_brackets=len(bracketed),
                              previously_direct_historical=len(hidden & bracketed),
                              brackets_match_reference=len(bracketed & labels),
                              brackets_extra_reference=len(bracketed - labels))
    print("artificial centre dropout (NOT pixel robustness)", dict(totals))


def audit(path):
    risks = {}
    frames = read(path, extra_openings=CHECK,
                  on_frame=lambda key, im: inspect(key, im, risks))
    # read() has already checked archive and per-frame hashes.
    with ZipFile(path) as z:
        index = json.loads(z.read("frame-index.json"))
    seconds = {(entry["candidate"], entry["anchor"]): entry["approx_source_second"]
               for entry in index["frames"]}
    baseline, bracketed, reference_union = Counter(), Counter(), Counter()
    for w, (profile, green, orange) in CHECK.items():
        keys = [(w, anchor) for anchor in ANCHORS]
        for i, (color, ranks) in enumerate((("green", green), ("orange", orange))):
            a, b, c = [frames[key][i] for key in keys]
            direct = stable_cells(profile, color, a, b)
            historical = historical_brackets(
                profile, color, a, b, c, seconds=[seconds[key] for key in keys],
                panel_flags=[bool(risks.get(key, True)) for key in keys],
                masks=MASKS.get(w, ()))
            assert not set(historical) & set(direct)
            original, _, _ = compare(ranks, direct)
            added, _, extra = compare(ranks, historical)
            combined, _, _ = compare(ranks, set(direct) | set(historical))
            baseline.update(original)
            bracketed.update(candidates=len(historical), matched=added["matched"], extra=len(extra))
            reference_union.update(combined)
            print(w, color, "direct", dict(original), "historical", historical,
                  "extra", extra, "flags", [bool(risks[key]) for key in keys])
    print("baseline", dict(baseline))
    print("historical-only", dict(bracketed))
    print("reference union (NOT current formation)", dict(reference_union))
    stress(frames, risks, seconds)


if __name__ == "__main__":
    audit(Path(sys.argv[1]))
