"""Research-only historical occupancy brackets across manually labelled panel masks.

No opening-time reconstruction, empty-cell inference, identity or action evidence.
"""
from collections import Counter

if __package__:
    from .formation_cells import pairs, project
else:
    from formation_cells import pairs, project


def historical_brackets(profile, color, before, opening, after, *,
                        seconds, panel_flags, masks):
    """Return cells independently observed at both visible endpoint frames.

    The central frame is *unknown*, not filled from history. Require exact
    one-second neighbours and documented occlusion at both endpoint centres;
    any centre or cell contention at the target frame prevents a bracket.
    For the audited fixed 1600x720 recording only; no gesture coordinates.
    """
    if (len(seconds) != 3 or seconds[1] - seconds[0] != 1
            or seconds[2] - seconds[1] != 1
            or tuple(panel_flags) != (False, True, False)
            or any(flag is None for flag in panel_flags)
            or not masks
            or any(len(rect) != 4 or not (0 <= rect[0] < rect[2] <= 1600
                                         and 0 <= rect[1] < rect[3] <= 720)
                   for rect in masks)):
        return []

    a = [project(profile, color, p) for p in before]
    b = [project(profile, color, p) for p in opening]
    c = [project(profile, color, p) for p in after]
    counts_a, counts_c = Counter(a), Counter(c)
    result = []
    for i, j in pairs(before, after):
        cell = a[i]
        if (cell is None or cell != c[j]
                or counts_a[cell] != 1 or counts_c[cell] != 1 or cell in b):
            continue
        first, last = before[i], after[j]
        # Both independently observed positions must lie inside the same
        # known opaque panel footprint in the central frame. With an unknown
        # or partial footprint, abstain (no widening to fill gaps).
        if not any(all(x0 <= x < x1 and y0 <= y < y1 for x, y in (first, last))
                   for x0, y0, x1, y1 in masks):
            continue
        # A centre close to either endpoint but outside the projected cell
        # can be evidence of motion or ambiguity. Do not force a recovery.
        if any(abs(x-u) <= 14 and abs(y-v) <= 6
               for x, y in opening for u, v in (first, last)):
            continue
        result.append(cell)
    return sorted(result)
