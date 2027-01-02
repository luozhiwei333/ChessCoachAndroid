"""Offline, read-only audit of a missing third marker sample; never repairs paths."""
from pathlib import Path
import sys

if __package__:
    from .audit_later_markers import DIGESTS, checked
    from .audit_masked_markers import errors, read, rgb_candidates, templates
    from .audit_marker_overlap import inspect
    from .replay_float_outline import suppress
else:
    from audit_later_markers import DIGESTS, checked
    from audit_masked_markers import errors, read, rgb_candidates, templates
    from audit_marker_overlap import inspect
    from replay_float_outline import suppress


def compatible(last, candidate):
    """Exactly the existing adjacent-frame geometry/scale constraints."""
    x, y, n = last
    u, v, m = candidate
    return abs(x-u) <= 7 and abs(y-v) <= 6 and n-7 <= m <= n


def loss_stage(last, threshold_hits, minima_hits, retained):
    """Report first stage with no compatible candidate, not an occlusion label."""
    counts = tuple(sum(compatible(last, p) for p in stage)
                   for stage in (threshold_hits, minima_hits, retained))
    if not counts[0]:
        return "threshold_or_geometry", counts
    if not counts[1]:
        return "local_minimum", counts
    if not counts[2]:
        return "cross_scale_suppression", counts
    return "candidate_available", counts


def inspect_next(image, models, last):
    import numpy as np
    from scipy.ndimage import minimum_filter

    gate, minima, ranked = [], [], []
    nearby = []
    for ref, mask in models:
        n = len(mask)
        rms = errors(image[None].astype(np.float32), ref, mask)[0]
        g = rms <= 40
        local = g & (rms == minimum_filter(rms, size=(9, 9)))
        for y, x in zip(*np.where(g)):
            gate.append((int(x+n), int(y+n), n))
        for y, x in zip(*np.where(local)):
            point = (int(x+n), int(y+n), n)
            minima.append(point)
            ranked.append((n-float(rms[y, x]), *point))
        x, y, side = last
        if side-7 <= n <= side:
            x0, x1 = max(0, x-7-n), min(rms.shape[1], x+8-n)
            y0, y1 = max(0, y-6-n), min(rms.shape[0], y+7-n)
            if x0 < x1 and y0 < y1:
                cut = rms[y0:y1, x0:x1]
                iy, ix = np.unravel_index(cut.argmin(), cut.shape)
                nearby.append((n, round(float(cut[iy, ix]), 4),
                               int(x0+ix+n), int(y0+iy+n)))
    retained = suppress(ranked)
    stage, counts = loss_stage(last, gate, minima, retained)
    return stage, counts, nearby, retained


def report(root):
    import numpy as np
    models = list(templates(read(333, root / "333.rgb")))
    for second in (340, 773):
        data = checked((root / f"late{second}.rgb").read_bytes(), DIGESTS[second])
        images = np.frombuffer(data, dtype=np.uint8).reshape(48, 200, 300, 3)
        frames = rgb_candidates(images, models)
        _, warnings = inspect(frames)
        if len(warnings) != 1:
            raise ValueError("Expected exactly one original overlap warning")
        path, successor = warnings[0]
        t, *last = path[-1]
        stage, counts, nearby, retained = inspect_next(images[t+1], models, last)
        if retained != frames[t+1]:
            raise ValueError("Audit candidates differ from frozen detector")
        yield second, path, successor, stage, counts, nearby


if __name__ == "__main__":
    for row in report(Path(sys.argv[1])):
        print(*row)
