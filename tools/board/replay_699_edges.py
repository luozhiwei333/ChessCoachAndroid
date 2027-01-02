"""Fixed 699 replay crop. Describe visible edges only, never assign attacks."""
from hashlib import sha256
from pathlib import Path
import sys

SIZE = 300 * 200 * 3
DIGEST = "e05e2171446c6516dd37f029f968d8b82a91e2a6724e1538e0186e713d8359c6"


def pixel(frame, x, y):
    start = 3 * (300 * y + x)
    return frame[start:start + 3]


def green(r, g, b):
    return g > 110 and g - r > 25 and g - b > 20


def yellow(r, g, b):
    return r > 150 and g > 120 and b < 80


def edge(frame, x, y):
    """Seven columns: two interior, two terminal, three exterior. Check left too."""
    def column(dx, predicate):
        return sum(predicate(*pixel(frame, x + dx, y + dy)) for dy in range(3))

    def dark(r, g, b):
        return g < 70 and r < 100 and b < 100

    if (any(column(dx, green) for dx in (-54, -53))
            or any(column(dx, green) < 2 for dx in (-52, -51, -50, -49, 0, 1))
            or any(column(dx, dark) < 2 for dx in (4, 5, 6))):
        return "?"
    if all(column(dx, green) >= 2 for dx in (2, 3)):
        return "G"
    if column(2, yellow) >= 2 and max(column(dx, green) for dx in (2, 3)) <= 1:
        return "Y"
    if all(column(dx, dark) >= 2 for dx in (2, 3)):
        return "D"
    return "?"


def flash(frame, x, y):
    return sum(r > 190 and g > 145 and b < 100
               for i in range(x, x + 50) for j in range(y, y + 36)
               for r, g, b in [pixel(frame, i, j)])


def trace(data):
    if len(data) != 48 * SIZE or sha256(data).hexdigest() != DIGEST:
        raise ValueError("Expected the exact 699 RGB crop")
    rows = []
    for tick in range(20, 41):
        frame = memoryview(data)[tick * SIZE:(tick + 1) * SIZE]
        rows.append((tick, edge(frame, 140, 125), edge(frame, 226, 114),
                     flash(frame, 88, 136), flash(frame, 184, 136)))
    return rows


if __name__ == "__main__":
    print("tick edge0 edge1 yellow0 yellow1")
    for row in trace(Path(sys.argv[1]).read_bytes()):
        print(*row)
