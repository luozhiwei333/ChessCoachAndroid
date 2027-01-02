"""Flag alternative front-rank sources for each persistent tie. Offline only."""
from collections import Counter
from pathlib import Path
import sys

if __package__:
    from .formation_cells import PROFILES, project
    from .replay_front_ties import COLORS, screen
else:
    from formation_cells import PROFILES, project
    from replay_front_ties import COLORS, screen


def alternatives(col, offset, observed):
    """Map each possible target to OTHER possible attackers at distance one."""
    sums = {"odd": (6, 7), "even": (6, 5)}[offset]
    targets = [s - col for s in sums]
    if any(not 0 <= t <= 6 for t in targets):
        raise ValueError("Tie crosses the board boundary")
    return {t: sorted(a for a in observed if a != col and a + t in sums)
            for t in targets}


def sources(profile, color, points):
    # Single-frame projections only add warnings. Never promote them to ties.
    cells = (project(profile, color, point) for point in points)
    return {cell[1] for cell in cells if cell and cell[0] == 0}


def review(window, profile, frames, risks, manual_orange):
    _, persistent = screen(window, profile, frames, risks)
    if persistent is None:
        return None
    rows = []
    for (color, col), label in persistent.items():
        i = COLORS.index(color)
        observed = sources(profile, color, frames[window, "before_long_timer"][i])
        observed.update(sources(profile, color, frames[window, "long_timer"][i]))
        extra = sources(profile, color, manual_orange) if color == "orange" else set()
        for offset in (("odd", "even") if label == "both" else (label,)):
            auto = alternatives(col, offset, observed)
            combined = alternatives(col, offset, observed | extra)
            rows.append((color, col, offset, auto, combined))
    return rows


if __name__ == "__main__":
    from replay_formation_pairs import read, ORANGE, CHECKS
    from replay_outer_rank_check import CHECK, inspect

    risks = {}
    frames = read(Path(sys.argv[1]), extra_openings=CHECK,
                  on_frame=lambda key, image: inspect(key, image, risks))
    counts = Counter()
    for window in sorted({w for w, _ in frames}):
        profile = PROFILES.get(window) or (CHECK[window][0] if window in CHECK else None)
        manual = ORANGE.get(window, CHECKS.get(window, ()))
        rows = review(window, profile, frames, risks, manual)
        if rows is None:
            counts.update(skipped=1)
            continue
        counts.update(screened=1)
        for color, col, offset, auto, combined in rows:
            counts.update(cases=1, auto_shared=int(any(auto.values())),
                          combined_shared=int(any(combined.values())),
                          added_warning=int(auto != combined))
            print(window, color, col, offset, auto, combined)
    print(dict(counts))
