"""Find front-rank replay windows for manual targeting review. No outcome labels."""
from collections import Counter
from pathlib import Path
import sys

if __package__:
    from .formation_cells import PROFILES, stable_cells
else:
    from formation_cells import PROFILES, stable_cells

COLORS = ("green", "orange")
ANCHORS = ("before_long_timer", "long_timer", "early_motion")


def ties(green, orange):
    """Team-local columns on both sides. A key identifies an occupied cell only."""
    found = {}
    for color, attackers, targets in zip(COLORS, (green, orange), (orange, green)):
        for col in sorted(attackers):
            center = 6 - col
            if center not in targets:
                continue
            odd = center + 1 in targets
            even = center - 1 in targets
            if odd or even:
                found[color, col] = "both" if odd and even else ("odd" if odd else "even")
    return found


def screen(window, profile, frames, risks):
    """Return opening and persistent hypotheses. Unknown clearance excludes that stage."""
    keys = [(window, anchor) for anchor in ANCHORS]
    if not profile or any(risks.get(k, True) or not frames.get(k) for k in keys[:2]):
        return None, None

    def fronts(i, left, right):
        return {c for r, c in stable_cells(profile, COLORS[i], frames[left][i],
                                            frames[right][i]) if r == 0}

    a, b, c = keys
    opening = [fronts(i, a, b) for i in range(2)]
    initial = ties(*opening)
    if risks.get(c, True) or not frames.get(c):
        return initial, None
    return initial, ties(*(cols & fronts(i, b, c) for i, cols in enumerate(opening)))


def audit(frames, risks, checks):
    totals = [Counter(), Counter()]
    for window in sorted({w for w, _ in frames}):
        profile = PROFILES.get(window) or (checks[window][0] if window in checks else None)
        stages = screen(window, profile, frames, risks)
        print(window, profile, *stages)
        for total, stage in zip(totals, stages):
            if stage is not None:
                total.update(clear=1, with_ties=int(bool(stage)))
                total.update(stage.values())
    for label, counts in zip(("opening", "persistent"), totals):
        print(label, dict(counts))


if __name__ == "__main__":
    from replay_formation_pairs import read
    from replay_outer_rank_check import CHECK, inspect

    risks = {}
    frames = read(Path(sys.argv[1]), extra_openings=CHECK,
                  on_frame=lambda key, image: inspect(key, image, risks))
    audit(frames, risks, CHECK)
