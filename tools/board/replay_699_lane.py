"""A fixed rear-to-front strip in the 699 crop. No projectile or source labels."""
from hashlib import sha256
from pathlib import Path
import sys

if __package__:
    from .replay_699_edges import trace
else:
    from replay_699_edges import trace

STRIDE = 720 * 3
SIZE = STRIDE * 320
DIGEST = "7be78d9db458c5801a1202be92bd6d378395b14885776ebf2bd1d7f8549d2aae"


def red_patch(frame, margin=40):
    """Count and centroid in 1600x720 coordinates. Retain empty samples."""
    count = sx = sy = 0
    for y in range(139, 182):
        for x in range(135, 210):
            start = STRIDE * y + 3 * x
            r, g, b = frame[start:start + 3]
            if r > 125 and r - g > margin and r - b > 35:
                count += 1
                sx += x + 420
                sy += y + 50
    return (count, round(sx / count, 1), round(sy / count, 1)) if count else (0, None, None)


def inner_crop(frame):
    return b"".join(frame[y * STRIDE + 42:y * STRIDE + 942] for y in range(114, 314))


def audit(data):
    if len(data) != 48 * SIZE or sha256(data).hexdigest() != DIGEST:
        raise ValueError("Expected the exact wide 699 RGB crop")
    frames = [memoryview(data)[i:i + SIZE] for i in range(0, len(data), SIZE)]
    # Also require exact equality with the original narrow crop digest.
    bars = {row[0]: row[1:3] for row in trace(b"".join(map(inner_crop, frames)))}
    for t in range(20, 46):
        yield (t, *bars.get(t, ("-", "-")), red_patch(frames[t], 30)[0],
               *red_patch(frames[t]), red_patch(frames[t], 50)[0])


if __name__ == "__main__":
    print("tick edge0 edge1 n30 n40 x40 y40 n50")
    for row in audit(Path(sys.argv[1]).read_bytes()):
        print(*row)
