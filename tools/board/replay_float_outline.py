"""Separate offline motion probe for the outlined mark LEFT of some floating text."""
from pathlib import Path
import sys

if __package__:
    from .replay_impact_timing import audit
else:
    from replay_impact_timing import audit

# Local 333.rgb references (tick, left, top). No glyph bitmaps in the repository.
REFERENCES = {"43": (18, 123, 59), "41": (20, 174, 72), "67": (39, 185, 58)}


def suppress(hits):
    """One lower-right corner per scale cluster, strongest correlation first."""
    out = []
    for score, x, y, side in sorted(hits, reverse=True):
        if not any(abs(x-u) <= 7 and abs(y-v) <= 7 for u, v, _ in out):
            out.append((x, y, side))
    return out


def segments(frames):
    """Expose rejected fragments for offline review as well as complete paths."""
    active = []
    for tick, hits in enumerate([*frames, []]):
        edges = [(i, j) for i, path in enumerate(active)
                 for _, x, y, n in [path[-1]]
                 for j, (u, v, m) in enumerate(hits)
                 if abs(x-u) <= 7 and abs(y-v) <= 6 and n-7 <= m <= n]
        links = {j: i for i, j in edges
                 if sum(a == i for a, _ in edges) == sum(b == j for _, b in edges) == 1}
        for i, path in enumerate(active):
            if i not in links.values():
                yield path
        active = [(active[links[j]] if j in links else []) + [(tick, *p)]
                  for j, p in enumerate(hits)]


def accepted(path):
    return len(path) >= 3 and path[0][3] >= 21 and path[0][3] - path[-1][3] >= 6


def follow(frames):
    return (path for path in segments(frames) if accepted(path))


def detect(images, template, threshold=.55):
    import numpy as np
    from PIL import Image
    from scipy.ndimage import maximum_filter
    from scipy.signal import fftconvolve

    # Contrast in the green channel separates the dark outline from orange fill.
    g = images[:, :, :, 1].astype(np.float32)
    hits = [[] for _ in g]

    def integral(a):
        return np.pad(a.cumsum(1, dtype=np.float64).cumsum(2), ((0, 0), (1, 0), (1, 0)))

    def sums(table, n):
        return table[:, n:, n:] + table[:, :-n, :-n] - table[:, n:, :-n] - table[:, :-n, n:]

    total, squared = integral(g), integral(g*g)
    for n in (24, 21, 18, 16, 14):
        ref = np.asarray(Image.fromarray(template).resize((n, n), Image.Resampling.BICUBIC),
                         dtype=np.float32)[:, :, 1].copy()
        ref -= ref.mean()
        energy = sums(squared, n) - sums(total, n)**2 / (n*n)
        numerator = fftconvolve(g, ref[None, ::-1, ::-1], mode="valid", axes=(1, 2))
        corr = numerator / np.sqrt(np.maximum(energy, n*n*30**2) * (ref*ref).sum())
        maxima = (corr >= threshold) & (corr == maximum_filter(corr, size=(1, 9, 9)))
        for i, y, x in zip(*np.where(maxima)):
            hits[i].append((float(corr[i, y, x]), int(x+n), int(y+n), n))
    return list(follow(map(suppress, hits)))


def compare(window, reference, paths):
    """Exclude self matches from the matched list. Never pool different template outputs."""
    matched, other = [], []
    for path in paths:
        tick, x, y, n = path[0]
        labels = [name for name, (t, u, v) in REFERENCES.items()
                  if window == 333 and t == tick and abs(x-u-24) <= 4 and abs(y-v-24) <= 4]
        if len(labels) != 1:
            other.append(path[0])
        elif labels[0] != reference:
            matched.append(labels[0])
    return sorted(matched), other


def read(window, name):
    import numpy as np
    data = Path(name).read_bytes()
    list(audit(window, data))  # existing exact crop checks
    return np.frombuffer(data, dtype=np.uint8).reshape(48, 200, 300, 3)


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit("Expected 333.rgb 699.rgb 932.rgb")
    crops = {w: read(w, name) for w, name in zip((333, 699, 932), sys.argv[1:])}
    for reference, (t, x, y) in REFERENCES.items():
        template = crops[333][t, y:y+24, x:x+24]
        for window, images in crops.items():
            paths = detect(images, template)
            print(reference, window, "total", len(paths), "nonself, other", compare(window, reference, paths))
