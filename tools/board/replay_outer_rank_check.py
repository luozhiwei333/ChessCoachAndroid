"""Same-match check of frozen outer-rank geometry. No runtime or training output."""
from collections import Counter
from pathlib import Path
import sys

import numpy as np

from formation_cells import panel_risk, stable_cells
from replay_formation_pairs import read

# Manual before_long_timer foot estimates, team-local column digits.
# Each side is (front, rear). Unlabelled ranks are outside this experiment.
# Annotated before running the cell projector on these windows. Four orange
# centre lists were already known to the detector, so this is not a test split.
CHECK = {
    426: ("B", ("", "0"), ("01", "012")),
    493: ("B", ("123", "0"), ("12", "04")),
    606: ("B", ("", "0"), ("2", "01")),
    863: ("B", ("", "0"), ("12", "01")),
    1318: ("A", ("123456", "016"), ("0123", "013")),
    1504: ("A", ("0123456", "016"), ("0123", "0134")),
}


def compare(ranks, observed):
    expected = {(rank, int(col)) for rank, cols in zip((0, 3), ranks) for col in cols}
    found = set(observed)
    return (Counter(expected=len(expected), matched=len(expected & found),
                    missing=len(expected - found), extra=len(found - expected)),
            sorted(expected - found), sorted(found - expected))


def inspect(key, image, risks):
    if key[1] not in ("before_long_timer", "long_timer", "early_motion"):
        return
    # A wide edge can also reveal a bright shop that escapes a darkness check.
    region = np.asarray(image.crop((520, 120, 1220, 400)).convert("RGB"))
    fractions = (region.sum(axis=2) < 3 * 65).reshape(280, 7, 100).mean(axis=(0, 2))
    band = np.asarray(image.crop((520, 235, 1220, 420)).convert("RGB"), dtype=np.int16)
    edge = (np.abs(band[3:] - band[:-3]).mean(axis=2) > 40).mean(axis=1).max()
    risks[key] = panel_risk(fractions, edge)


def audit(frames, risks):
    for anchor in ("before_long_timer", "long_timer", "early_motion"):
        flags = sorted(w for (w, a), flag in risks.items() if a == anchor and flag)
        print(anchor, "panel risk", flags)
    groups = {"flagged": Counter(), "other": Counter()}
    totals = [Counter(), Counter()]
    for window, (profile, green, orange) in CHECK.items():
        blocked = any(risks.get((window, a), True)
                      for a in ("before_long_timer", "long_timer"))
        for index, (color, ranks) in enumerate((("green", green), ("orange", orange))):
            before = frames[window, "before_long_timer"][index]
            opening = frames[window, "long_timer"][index]
            cells = stable_cells(profile, color, before, opening)
            result, missing, extra = compare(ranks, cells)
            totals[index].update(result)
            groups["flagged" if blocked else "other"].update(result)
            print(window, color, dict(result), "missing", missing, "extra", extra)
    both = totals[0].copy()
    both.update(totals[1])
    for name, total in (("green", totals[0]), ("orange", totals[1]), ("both", both), *groups.items()):
        print(name, dict(total))


if __name__ == "__main__":
    risks = {}
    frames = read(Path(sys.argv[1]), extra_openings=CHECK,
                  on_frame=lambda key, image: inspect(key, image, risks))
    audit(frames, risks)
