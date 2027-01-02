"""Offline sensitivity only. Manual points are not recognition ground truth."""
from itertools import product
from pathlib import Path
import sys

if __package__:
    from .replay_float_tracks import review
else:
    from replay_float_tracks import review


# Manual approximate (onset tick, centre x, centre y) of selected visible text.
ANCHORS = {
    333: {"43": (18, 164, 70), "41": (20, 210, 88), "67": (39, 223, 71)},
    699: {"31": (29, 198, 111), "35": (38, 180, 122)},
    932: {"35": (34, 206, 106), "53": (38, 104, 124)},
}
SETTINGS = tuple(product((165, 190, 210), (48, 72, 90, 100)))


def match(anchors, starts):
    """Exact tick and small spatial tolerance; refuse ambiguous reuse."""
    edges = [(name, i) for name, (t, x, y) in anchors.items()
             for i, (s, u, v, _) in enumerate(starts)
             if s == t and abs(u-x) <= 6 and abs(v-y) <= 6]
    return {name for name, i in edges if sum(a == name for a, _ in edges) == 1
            and sum(b == i for _, b in edges) == 1}


def sweep(window, data):
    for red, gap in SETTINGS:
        starts = [track[0] for track, _, _ in review(window, data, red=red, gap=gap)]
        supported = match(ANCHORS[window], starts)
        yield red, gap, sorted(supported), len(starts) - len(supported)


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit("Expected 333.rgb 699.rgb 932.rgb")
    print("window red gap supported unmatched")
    for window, path in zip((333, 699, 932), sys.argv[1:]):
        for result in sweep(window, Path(path).read_bytes()):
            print(window, *result)
