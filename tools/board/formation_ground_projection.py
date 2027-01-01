"""Offline, single-recording pink preparation-grid ground projection.

The manually reviewed ground point must NOT be a unit health bar, body centre,
or click target. No runtime camera inference, occupancy, identity, or action.
"""
from math import isfinite

PROFILE = "pink_own_placement_1600x720"
SIZE = (1600, 720)
# (team-local row, manual y centre, manual first centre, horizontal pitch).
# Previous visible grid labels fixed rows 0,1,3; row 2 centre/spacing read from
# A05's actual visible hex outlines. Only this recording's own placement view.
RANKS = ((0, 351, 520.0, 91.6), (1, 411, 556.0, 96.0),
         (2, 475, 500.0, 100.0), (3, 541, 536.2, 104.8))
X_TOLERANCE = 16
Y_TOLERANCE = 14


def grid_centers():
    return {(row, col): (first + pitch * col, y)
            for row, y, first, pitch in RANKS for col in range(7)}


def supported_cells(edges):
    """Local two-sided support and at least four independently visible row edges."""
    return {(row, col) for row in range(4) for col in range(7)
            if len(edges.get(row, set())) >= 4 and
            col in edges.get(row, set()) and col + 1 in edges.get(row, set())}


def project_ground(point, *, profile, size, placement_overlay, panel_clear,
                   ground_reviewed, edges):
    """A single static cell hypothesis; UNKNOWN when any evidence is missing.

    All boolean gates are manually established for this replay. No inference
    about other camera views, movement, unseen cells, or actual unit identity.
    """
    if (profile != PROFILE or size != SIZE or placement_overlay is not True
            or panel_clear is not True or ground_reviewed is not True
            or point is None or len(point) != 2 or not all(isfinite(v) for v in point)
            or any(row not in range(4) or any(edge not in range(8) for edge in indices)
                   for row, indices in edges.items())):
        return None
    x, y = point
    if not 0 <= x < SIZE[0] or not 0 <= y < SIZE[1]:
        return None
    candidates = [cell for cell, (cx, cy) in grid_centers().items()
                  if abs(x-cx) <= X_TOLERANCE and abs(y-cy) <= Y_TOLERANCE]
    if len(candidates) != 1 or candidates[0] not in supported_cells(edges):
        return None
    return candidates[0]
