"""Offline partial cell hypotheses for the audited 1600x720 opening frames only."""
from collections import Counter

# Manually grouped camera views from artifact 18391756846. No extrapolation to
# other recordings or the likely neutral encounter at 1864.
PROFILES = {
    **dict.fromkeys((333, 766, 1574, 1911), "A"),
    **dict.fromkeys((699, 932, 1146, 1387, 1645, 1732), "B"),
}

# (team-local row, bar top range inclusive, first x, mean x pitch).
# Restrict the search to the two outer ranks. Height varies with unit art.
# These are approximate bar centres, never ground coordinates or touch points.
RANKS = {
    ("A", "green"): ((0, 220, 285, 517, 94), (3, 400, 455, 522, 109)),
    ("A", "orange"): ((0, 180, 235, 490, 89), (3, 65, 100, 559, 80)),
    ("B", "green"): ((0, 225, 295, 549, 88), (3, 400, 455, 557, 102)),
    ("B", "orange"): ((0, 185, 245, 517, 84), (3, 65, 120, 585, 75)),
}


def pairs(a, b):
    # No greedy reuse, no inferred identities. Reject any ambiguous neighbour.
    edges = [(i, j) for i, (x, y) in enumerate(a) for j, (u, v) in enumerate(b)
             if abs(x - u) <= 14 and abs(y - v) <= 6]
    return [(i, j) for i, j in edges if sum(k == i for k, _ in edges) == 1
            and sum(k == j for _, k in edges) == 1]


def project(profile, color, point):
    """Return (row, column) from that team's perspective or None."""
    x, y = point
    candidates = [(row, col if color == "green" else 6 - col)
                  for row, low, high, first, pitch in RANKS.get((profile, color), ())
                  if low <= y <= high
                  for col in range(7) if abs(x - first - col * pitch) <= 16]
    return candidates[0] if len(candidates) == 1 else None


def stable_cells(profile, color, before, opening):
    """Require a unique centre match AND unique cell support in both frames."""
    left = [project(profile, color, p) for p in before]
    right = [project(profile, color, p) for p in opening]
    counts_a, counts_b = Counter(left), Counter(right)
    return sorted(left[i] for i, j in pairs(before, opening)
                  if left[i] is not None and left[i] == right[j]
                  and counts_a[left[i]] == counts_b[right[j]] == 1)


def report(frames, windows):
    """Output partial evidence only. Missing cells have unknown occupancy."""
    totals = [Counter(), Counter()]
    for window in windows:
        profile = PROFILES.get(window)
        if profile is None:
            print(window, "unsupported")
            continue
        for index, color in enumerate(("green", "orange")):
            before = frames[window, "before_long_timer"][index]
            opening = frames[window, "long_timer"][index]
            cells = stable_cells(profile, color, before, opening)
            totals[index].update(pairs=len(pairs(before, opening)), cells=len(cells),
                                 front=sum(r == 0 for r, _ in cells),
                                 back=sum(r == 3 for r, _ in cells))
            print(window, profile, color, cells)
    for color, total in zip(("green", "orange"), totals):
        print(color, dict(total))


def panel_risk(fractions, edge):
    """Seven screen strips in [0,1]. Missing or invalid samples cannot clear."""
    return (not 0 <= edge < .65 or len(fractions) != 7 or any(not 0 <= f <= 1 for f in fractions)
            or max(fractions) >= .65 or sum(f >= .30 for f in fractions) >= 4)
