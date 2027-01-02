"""Offline orange glyph-pair motion. No number recognition or target assignment."""
from collections import Counter
from pathlib import Path
import sys

if __package__:
    from .replay_impact_timing import CROPS, SIZE, audit
else:
    from replay_impact_timing import CROPS, SIZE, audit


def components(frame, *, red=165, gap=48):
    if len(frame) != SIZE:
        raise ValueError("Expected 300x200 RGB")
    points = {(i % 300, i // 300) for i, (r, g, b) in
              enumerate(zip(frame[::3], frame[1::3], frame[2::3]))
              if r > red and r - g > gap and g - b > 25 and 60 < g < 175}
    boxes = []
    while points:
        stack = [points.pop()]
        group = []
        while stack:
            x, y = stack.pop()
            group.append((x, y))
            for u in range(x - 1, x + 2):
                for v in range(y - 1, y + 2):
                    if (u, v) in points:
                        points.remove((u, v))
                        stack.append((u, v))
        xs, ys = zip(*group)
        w, h = max(xs) - min(xs) + 1, max(ys) - min(ys) + 1
        if 4 <= w <= 18 and 8 <= h <= 22 and w <= h and len(group) >= w*h*.25:
            boxes.append((min(xs), min(ys), w, h))
    return sorted(boxes)


def pairs(boxes):
    candidates = []
    for i, (x, y, w, h) in enumerate(boxes):
        for j, (u, v, a, b) in enumerate(boxes):
            if 0 <= u-x-w <= 5 and abs(y-v) <= 2 and abs(h-b) <= 2:
                candidates.append((i, j, ((x+u+a-1)/2, (min(y,v)+max(y+h,v+b)-1)/2, max(h,b))))
    degree = Counter(k for i, j, _ in candidates for k in (i, j))
    return [p for i, j, p in candidates if degree[i] == degree[j] == 1]


def tracks(frames):
    """Require mutual uniqueness at each consecutive step, never bridge a miss."""
    active = []
    for tick, points in enumerate([*frames, []]):
        edges = [(i, j) for i, path in enumerate(active)
                 for x, y, h in [path[-1][1:]]
                 for j, (u, v, a) in enumerate(points)
                 if abs(x-u) <= 12 and -12 <= v-y <= 2 and h/2 <= a <= h+2]
        left = Counter(i for i, _ in edges)
        right = Counter(j for _, j in edges)
        links = {j: i for i, j in edges if left[i] == right[j] == 1}
        for i, path in enumerate(active):
            if i not in links.values() and len(path) >= 3 and path[0][3] >= 15 and path[-1][3] <= 12:
                yield path
        active = [(active[links[j]] if j in links else []) + [(tick, *p)]
                  for j, p in enumerate(points)]


def nearest(point, bars):
    """Compare two naive baselines against opening bars. Preserve exact ties."""
    _, x, y, _ = point
    d = {}
    for col, (left, top, width) in bars.items():
        dx = x - (left + (width-1)/2)
        d[col] = (dx*dx, dx*dx + (y-top-1)**2)
    return tuple(tuple(c for c, v in d.items() if v[i] == min(a[i] for a in d.values()))
                 for i in (0, 1))


def review(window, data, *, red=165, gap=48):
    onsets = {t for _, _, events in audit(window, data) for t in events}
    frames = (pairs(components(data[k:k+SIZE], red=red, gap=gap)) for k in range(0, len(data), SIZE))
    for path in tracks(frames):
        yield path, path[0][0] in onsets, [nearest(p, CROPS[window][1]) for p in path]


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit("Expected 333.rgb 699.rgb 932.rgb")
    for window, name in zip((333, 699, 932), sys.argv[1:]):
        print(window, list(review(window, Path(name).read_bytes())))
