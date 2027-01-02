"""Pure offline audit helper for a deliberately substituted current crop."""
from math import isfinite

if __package__:
    from .temporal_identity import accept_temporal
else:
    from temporal_identity import accept_temporal


def switch_evidence(direct,anchors,minimum_link):
    """Mirror the existing causal decision on fixed geometry; no ownership claim."""
    if direct is not None:
        return direct,"direct"
    prior=accept_temporal(anchors)
    if prior is None or not isfinite(minimum_link) or minimum_link<.50:
        return None,"unknown"
    return prior,"causal"
