"""Pure offline decision rule. Inputs are scores per gallery entry, not probabilities."""
from math import isfinite


def vote(scores):
    if len(scores) < 2 or not all(map(isfinite, scores.values())):
        return None
    first, second = sorted(scores, key=scores.get, reverse=True)[:2]
    if scores[first] >= .50 and scores[first] - scores[second] >= .15:
        return first
    return None


def decide(scores):
    base = vote(scores(0))
    if base is not None:
        return base, base
    choices = set()
    for i, j in ((1, 2), (3, 4)):
        first = vote(scores(i))
        if first is not None and first == vote(scores(j)):
            choices.add(first)
    return None, next(iter(choices)) if len(choices) == 1 else None
