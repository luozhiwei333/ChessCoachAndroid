"""Report rejected two-frame fragments before overlapping accepted starts."""
from pathlib import Path
import sys

if __package__:
    from .audit_later_markers import DIGESTS, POINTS, checked, compare
    from .audit_masked_markers import read, rgb_candidates, templates
    from .replay_float_outline import accepted, segments
else:
    from audit_later_markers import DIGESTS, POINTS, checked, compare
    from audit_masked_markers import read, rgb_candidates, templates
    from replay_float_outline import accepted, segments


def overlapping(before, after):
    t, x, y, n = before
    s, u, v, m = after
    return (s == t + 1 and m > n and max(x-n, u-m) < min(x, u)
            and max(y-n, v-m) < min(y, v))


def inspect(frames):
    paths = list(segments(frames))
    kept = [path for path in paths if accepted(path)]
    warnings = []
    for path in paths:
        if len(path) != 2 or path[0][3] < 21 or path[0][3] - path[1][3] < 6:
            continue
        later = [p[0] for p in kept if overlapping(path[-1], p[0])]
        if later:
            warnings.append((path, later))
    return kept, warnings


def report(root):
    import numpy as np
    models = list(templates(read(333, root / "333.rgb")))
    for second, points in POINTS.items():
        data = checked((root / f"late{second}.rgb").read_bytes(), DIGESTS[second])
        images = np.frombuffer(data, dtype=np.uint8).reshape(48, 200, 300, 3)
        kept, warnings = inspect(rgb_candidates(images, models))
        yield second, compare(points, kept), warnings


if __name__ == "__main__":
    for row in report(Path(sys.argv[1])):
        print(*row)
