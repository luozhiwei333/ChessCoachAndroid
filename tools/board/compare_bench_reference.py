"""Held-out bench index 6 comparison. Run beside replay_empty.py."""
from hashlib import sha256
from pathlib import Path
import sys
from zipfile import ZipFile

import numpy as np
from PIL import Image

from replay_empty import CENTERS, descriptor, gates

ARCHIVE = "66cc00cc52d77dafee74e46803df59f94f12956e1769b8fbfafa914744134fe9"
REFERENCE = ["11m07-11m13", "11m24-11m30", "29m38-29m44"]
CASES = {
    "pink-empty": [("07m28-07m44", 32), ("10m08-10m24", 1)] +
                  [("29m20-29m36", n) for n in range(27, 33)],
    "other-theme-unit": [("10m08-10m24", n) for n in range(4, 8)],
    "transition": [("29m20-29m36", n) for n in range(24, 27)] + [("10m08-10m24", 2)],
}


def compare(archive, w):
    def patch(folder, n):
        with archive.open(f"{folder}/frame-{n:02}.jpg") as stream, Image.open(stream) as im:
            if im.size != (1600, 720):
                raise ValueError(folder)
            rgb = im.convert("RGB").resize((w, w * 9 // 20), Image.Resampling.BILINEAR)
            return descriptor(np.asarray(rgb), CENTERS[13])

    sources = [patch(folder, 9) for folder in REFERENCE]
    candidates = [sources[0], np.mean(sources, axis=0), np.median(sources, axis=0)]
    for group, frames in CASES.items():
        samples = [patch(*frame) for frame in frames]
        accepted = [sum(gates(np.abs(p - ref))[1] for p in samples) for ref in candidates]
        print(w, group, len(frames), *accepted)


if __name__ == "__main__":
    path = Path(sys.argv[1])
    if sha256(path.read_bytes()).hexdigest() != ARCHIVE:
        raise SystemExit("Expected GitHub Actions artifact 18205172072")
    print("width case total singleEmpty meanEmpty medianEmpty")
    with ZipFile(path) as archive:
        for width in (1600, 1280, 640):
            compare(archive, width)
