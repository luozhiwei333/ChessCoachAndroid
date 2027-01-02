"""Post-hoc RGB foreground comparison. Separate from the frozen outline detector."""
from pathlib import Path
import sys

if __package__:
    from .audit_outline_windows import WINDOWS, checked
    from .replay_float_outline import REFERENCES, follow, read, suppress
else:
    from audit_outline_windows import WINDOWS, checked
    from replay_float_outline import REFERENCES, follow, read, suppress


def foreground(x, y):
    """Approximate mark interior and dark outline on the 24-unit reference grid."""
    left = min(3 + .39*y, 30 - 1.2*y)
    return (left < x < 22 and 3 < y < 23 and
            (y > 10 or x > 19 or (13 < x < 16 and y > 6) or x < y + 2))


def region(side):
    if side not in (24, 21, 18, 16, 14):
        raise ValueError("Unknown scale")
    axis = [(i + .5)*24/side for i in range(side)]
    return [[foreground(x, y) for x in axis] for y in axis]


def templates(images):
    import numpy as np
    from PIL import Image
    refs = [Image.fromarray(images[t, y:y+24, x:x+24]) for t, x, y in REFERENCES.values()]
    for n in (24, 21, 18, 16, 14):
        resized = [np.asarray(im.resize((n, n), Image.Resampling.BICUBIC)) for im in refs]
        yield np.mean(resized, axis=0, dtype=np.float32), np.array(region(n), dtype=np.float32)


def errors(images, ref, mask):
    """Masked per-channel RMS difference for every valid translation."""
    import numpy as np
    from scipy.signal import fftconvolve

    def corr(frames, kernel):
        return fftconvolve(frames, kernel[None, ::-1, ::-1], mode="valid", axes=(1, 2))

    total = corr((images*images).sum(axis=-1), mask)
    for ch in range(3):
        values = ref[:, :, ch]
        total += ((values*values)*mask).sum() - 2*corr(images[:, :, :, ch], values*mask)
    return np.sqrt(np.maximum(total, 0)/(3*mask.sum()))


def rgb_candidates(images, models):
    import numpy as np
    from scipy.ndimage import minimum_filter
    frames = images.astype(np.float32)
    hits = [[] for _ in frames]
    for ref, mask in models:
        n = len(mask)
        rms = errors(frames, ref, mask)
        minima = (rms <= 40) & (rms == minimum_filter(rms, size=(1, 9, 9)))
        for t, y, x in zip(*np.where(minima)):
            # Small subregions also match parts of larger marks. Prefer a larger
            # scale in near ties, never use this ranking bonus to pass the gate.
            hits[t].append((n - float(rms[t, y, x]), int(x+n), int(y+n), n))
    return list(map(suppress, hits))


def detect_rgb(images, models):
    return list(follow(rgb_candidates(images, models)))


def report(root):
    import numpy as np
    reference = read(333, root / "333.rgb")
    models = list(templates(reference))
    for w in (333, 699, 932):
        images = reference if w == 333 else read(w, root / f"{w}.rgb")
        yield w, detect_rgb(images, models)
    for window, second, digest in WINDOWS:
        data = checked((root / f"mark{second}.rgb").read_bytes(), digest)
        images = np.frombuffer(data, dtype=np.uint8).reshape(48, 200, 300, 3)
        yield window, detect_rgb(images, models)


if __name__ == "__main__":
    for window, paths in report(Path(sys.argv[1])):
        print(window, [(p[0], p[-1]) for p in paths])
