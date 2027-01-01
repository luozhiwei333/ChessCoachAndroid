"""One 1600x720 source and its fixed 1280 reduction. No future-frame voting."""
from collections import Counter, defaultdict
from hashlib import sha256
from pathlib import Path
import sys
from zipfile import ZipFile

from paired_scale import pair
from replay_temporal_identity import ARCHIVE, SHA, replay


def audit(native, more, stress):
    def collect(width):
        rows = {}
        def add(key, truth, *observation):
            if key in rows:
                raise ValueError("duplicate query")
            rows[key] = truth, observation
        replay(native, more, width, stress=stress, observe=add)
        return rows

    large, small = collect(1600), collect(1280)
    if large.keys() != small.keys() or len(large) != (404 if stress else 155):
        raise ValueError("missing or unequal query sets; do not score")
    counts = defaultdict(Counter)
    for key, (truth, left) in large.items():
        other, right = small[key]
        if truth != other:
            raise ValueError("inconsistent labels")
        result, reason = pair(left, right)
        ct = counts[key[0], key[5]]
        ct["total"] += 1
        ct[reason] += 1
        for method, choice in (("native", left[2][1]), ("reduced", right[2][1]), ("paired", result)):
            if choice is not None:
                correct = choice == truth and key[5] != "absent" and truth != "-"
                ct[method + ("_hit" if correct else "_err")] += 1
    for key, ct in sorted(counts.items()):
        print("PAIRED", *key, dict(ct), flush=True)


if __name__ == "__main__":
    a, b = map(Path, sys.argv[1:3])
    if sha256(a.read_bytes()).hexdigest() != SHA or sha256(b.read_bytes()).hexdigest() != ARCHIVE:
        raise SystemExit("Expected artifacts 18359981046 and 18205172072")
    with ZipFile(a) as native, ZipFile(b) as more:
        audit(native, more, stress="--withheld" in sys.argv[3:])
