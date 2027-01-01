"""Pure, bounded offline short-track matching helpers."""
from math import isfinite

# Fixed offline geometry: circa half a bench slot, bounded adjacent frames only.
# Do not bridge clips, missing crops, duplicate candidates or reuse propagated labels.
def adjacent_indices(centers, center, dx=24, dy=18):
    return [i for i, (x, y) in enumerate(centers)
            if all(map(isfinite, (x, y, *center)))
            and abs(x-center[0]) <= dx and abs(y-center[1]) <= dy]


def unique_neighbor(centers_a, centers_b, i):
    near = adjacent_indices(centers_b, centers_a[i])
    if len(near) != 1:
        return None
    j = near[0]
    return j if adjacent_indices(centers_a, centers_b[j]) == [i] else None


def accept_temporal(pairs):
    """Two *direct*, non-conflicting anchors; never one propagated vote."""
    if len(pairs) != 2 or any(anchor is None for anchor in pairs):
        return None
    return pairs[0] if pairs[0] == pairs[1] else None

