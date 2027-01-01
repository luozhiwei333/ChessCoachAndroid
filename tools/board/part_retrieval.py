"""Offline part-wise retrieval. No new identity labels or action predicates."""
PARTS=((2,12),(7,17),(12,22))
# Require torso plus an agreeing adjacent part; any competing qualified part
# vetoes. A single part cannot accept a candidate.
def part_consensus(votes):
    if len(votes)!=3 or votes[1] is None:
        return None
    label=votes[1]
    if any(x is not None and x!=label for x in votes):
        return None
    return label if votes[0]==label or votes[2]==label else None


def eligible_gallery(references, query_window, expected_names):
    """Only independent-window reference images; require full label set."""
    names=set(expected_names)
    eligible={name:[] for name in names}
    for name,folder,vector in references:
        if name in names and folder!=query_window and vector is not None:
            eligible[name].append(vector)
    return eligible if names and all(eligible.values()) else None
