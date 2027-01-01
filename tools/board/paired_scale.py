"""Pair only unambiguous detections of the same source frame. Offline only."""
from math import isfinite

if __package__:
    from .temporal_identity import unique_neighbor
else:
    from temporal_identity import unique_neighbor


def pair(large, small):
    """Inputs contain native-coordinate centres, selected index, direct/causal labels."""
    for centers, i, votes in (large, small):
        if (type(i) is not int or not 0 <= i < len(centers) or len(votes) != 2 or
                any(not (isfinite(x) and isfinite(y) and 0 <= x < 1600 and 0 <= y < 720)
                    for x, y in centers)):
            return None, "invalid"
    a, i, first = large
    b, j, second = small
    if unique_neighbor(a, b, i) != j:
        return None, "ambiguous"
    if abs(a[i][0]-b[j][0]) > 6 or abs(a[i][1]-b[j][1]) > 6:
        return None, "offset"
    labels = {v for v in (*first, *second) if v is not None}
    if len(labels) > 1:
        return None, "conflict"
    if not labels:
        return None, "unrecognized"
    return labels.pop(), "both" if first[1] and second[1] else ("large" if first[1] else "small")
