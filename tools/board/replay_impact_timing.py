"""Offline colour transitions, not damage or attacker labels. Three fixed 30 Hz crops."""
from hashlib import sha256
from pathlib import Path
import sys

if __package__:
    from .replay_699_edges import DIGEST, SIZE, green, pixel, yellow
else:
    from replay_699_edges import DIGEST, SIZE, green, pixel, yellow

# Opening calibration: first green column, first sample row, visible width.
CROPS = {
    333: ("9381117759e173bc2d6ab18d05fb66e37eef5ed57dc8776c19c65b63421283eb",
          {3: (120, 88, 57), 4: (214, 94, 57)}),
    699: (DIGEST, {0: (88, 125, 56), 1: (174, 114, 56)}),
    932: ("a234609999da1c46d9d96e1cd2b7f6c25928c9d0f7ab932d2dde19143be6f61e",
          {2: (44, 92, 57), 3: (132, 99, 58), 4: (222, 82, 56)}),
}


def terminal(frame, x, y, width):
    def majority(dx, predicate):
        return sum(predicate(*pixel(frame, x + dx, y + dy)) for dy in range(3)) >= 2

    def dark(r, g, b):
        return r < 100 and g < 70 and b < 100

    if (any(majority(dx, green) for dx in (-2, -1))
            or not all(majority(dx, green) for dx in (0, 1, 2, 3, 45, 46, 47))
            or not all(majority(dx, dark) for dx in (width + 1, width + 2))):
        return "????"
    return "".join("G" if majority(dx, green) else "Y" if majority(dx, yellow)
                   else "D" if majority(dx, dark) else "?" for dx in range(width - 4, width))


def pulses(states):
    """Same column: three green samples, >=2 yellow, then >=2 dark. No gap filling."""
    found = {}
    for column, sequence in enumerate(zip(*states)):
        s = "".join(sequence)
        for i in range(3, len(s) - 3):
            if s[i-3:i+2] != "GGGYY":
                continue
            end = i + 2
            while end < len(s) and s[end] == "Y":
                end += 1
            if s[end:end+2] == "DD":
                found.setdefault(i, []).append((column - 4, end))
    return dict(sorted(found.items()))


def audit(window, data):
    digest, bars = CROPS[window]
    if len(data) != 48 * SIZE or sha256(data).hexdigest() != digest:
        raise ValueError("Unexpected crop")
    frames = [memoryview(data)[i:i+SIZE] for i in range(0, len(data), SIZE)]
    for col, point in bars.items():
        states = [terminal(f, *point) for f in frames]
        yield col, states, pulses(states)


def peer_warnings(rows):
    """Other sampled bars with missing or changing endpoints near each onset.
    An empty list does not identify a target, source, or floating number.
    """
    rows = list(rows)
    warnings = {}
    for col, _, events in rows:
        for tick in events:
            reasons = {}
            for other, states, _ in rows:
                if other == col:
                    continue
                ends = states[tick-1:tick+2]
                if len(ends) != 3 or any("?" in s for s in ends):
                    reasons[other] = "unknown"
                elif len(set(ends)) != 1 or any("Y" in s for s in ends):
                    reasons[other] = "changing"
            warnings[col, tick] = reasons
    return warnings


if __name__ == "__main__":
    if len(sys.argv) not in (3, 4):
        sys.exit("Expected 333.rgb and 699.rgb, optionally 932.rgb")
    for window, name in zip((333, 699, 932), sys.argv[1:]):
        rows = list(audit(window, Path(name).read_bytes()))
        for col, states, events in rows:
            print(window, col, events, "masked", [i for i, s in enumerate(states) if s == "????"])
        print("peer warnings", peer_warnings(rows))
