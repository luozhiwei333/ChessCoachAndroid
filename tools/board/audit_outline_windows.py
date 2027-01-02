"""Fixed out-of-window replay comparison. All samples are from one recording."""
from hashlib import sha256
from pathlib import Path
import sys

if __package__:
    from .replay_float_outline import REFERENCES, detect, read
    from .replay_float_tracks import SIZE, components, pairs, tracks
else:
    from replay_float_outline import REFERENCES, detect, read
    from replay_float_tracks import SIZE, components, pairs, tracks

# (window, integer part of seek time at .80, sha256 of 48 RGB frames).
WINDOWS = (
    (426, 430, "ac694af56030afe56bc08c39a2a6ce37603df4558597c5c9f7656bf8d7d24833"),
    (493, 498, "c8ecf171a48d3aae9afaf764a0484c32fbded5cef577326e70d13a50cae7aabf"),
    (606, 611, "b873396c88d37ab722ed316324d5f003dd10f99000f9ff64d3b227c90a1c7945"),
    (766, 771, "0b04ffd3ea920f73f71ce869ffcc303d2b4cf93582ea491b301df7e7e5ccddb7"),
    (863, 867, "ecb3eb0155b730b9de8c0b890a3aead41440fd02e46be0ead5c73d1d192325ad"),
    (1146, 1151, "98eb5d40918e4b40d1adc45baf92879760f5e8226903af3f04d4add5d6cbb5b3"),
    (1387, 1392, "ed2311788ecdf39d4ed0092c42fbd68d18241c0496444926f33866245c7e11c1"),
    (1574, 1579, "602599095c5e88f13a48689a11543f65ea623b6735fc1a3a5f0592ae6456b6ba"),
)


def checked(data, digest):
    if len(data) != 48 * SIZE or sha256(data).hexdigest() != digest:
        raise ValueError("Unexpected window")
    return data


def report(root):
    import numpy as np

    tick, x, y = REFERENCES["43"]
    template = read(333, root / "333.rgb")[tick, y:y+24, x:x+24]
    for window, second, digest in WINDOWS:
        data = checked((root / f"mark{second}.rgb").read_bytes(), digest)
        images = np.frombuffer(data, dtype=np.uint8).reshape(48, 200, 300, 3)
        glyphs = tracks(pairs(components(data[i:i+SIZE])) for i in range(0, len(data), SIZE))
        yield window, [p[0] for p in glyphs], [p[0] for p in detect(images, template)]


if __name__ == "__main__":
    for window, glyphs, marks in report(Path(sys.argv[1])):
        print(window, "glyphs", glyphs, "marks", marks)
