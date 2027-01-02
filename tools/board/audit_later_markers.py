"""Fixed follow-up clips. Approximate hand labels for a subset of visible markers."""
from pathlib import Path
import sys

if __package__:
    from .audit_masked_markers import detect_rgb, templates
    from .audit_outline_windows import checked
    from .replay_float_outline import REFERENCES, detect, read
else:
    from audit_masked_markers import detect_rgb, templates
    from audit_outline_windows import checked
    from replay_float_outline import REFERENCES, detect, read

# Integer part of seek time at .40. Selected before running either detector.
# (tick, approximate right, bottom) of the mark, not the adjacent text.
POINTS = {
    340: [(10, 148, 82), (34, 197, 84), (36, 209, 86)],
    432: [],
    500: [(12, 227, 97), (14, 218, 92)],
    613: [(16, 228, 85), (40, 209, 100)],
    706: [(29, 227, 97)],
    773: [(28, 112, 90), (30, 106, 97)],
    869: [(21, 216, 91), (37, 167, 34)],
    939: [(9, 131, 101), (17, 146, 83)],
}

DIGESTS = {
    340: "57c5535ba370b70b18cfbe12cc2070907f816496e5f13457089e7df73128ed74",
    432: "b3df1e313aaeb8e657c04dde87763e03c7bb8f23854294add1f8ee414cb6303f",
    500: "a964f915cb9f650e9dfc2e8d22aa5ac93c807b4c68d8abac53a687c2f57e7def",
    613: "75005e2304083630f7d2b885ba3834c031aa8c96989662c72dcab9d32c03458c",
    706: "cb281e02bb9aa06ab4ed0f3d3c28d3436add51bd673ebec8bb15eb82918863a0",
    773: "730319e8b0781040248b423d5b8564ff9bf6bdfba092f14fe2b77081e0103d31",
    869: "9ed2da878f4d78a9c70505211a0d1e38f8b63e819f8018c1bb8698bd890be45f",
    939: "8f22c60832d1c13575bafb128c68d336afdc0cf47ef1d4eec5e36f66d28d12cb",
}


def compare(points, paths):
    starts = [path[0] for path in paths]
    edges = [(i, j) for i, (tick, x, y) in enumerate(points)
             for j, (t, u, v, _) in enumerate(starts)
             if tick == t and abs(x-u) <= 6 and abs(y-v) <= 6]
    matches = [(i, j) for i, j in edges
               if sum(a == i for a, _ in edges) == sum(b == j for _, b in edges) == 1]
    return ([points[i][0] for i, _ in matches],
            [start for j, start in enumerate(starts) if all(j != b for _, b in matches)])


def report(root):
    import numpy as np
    reference = read(333, root / "333.rgb")
    t, x, y = REFERENCES["43"]
    template = reference[t, y:y+24, x:x+24]
    models = list(templates(reference))
    for second, points in POINTS.items():
        data = checked((root / f"late{second}.rgb").read_bytes(), DIGESTS[second])
        images = np.frombuffer(data, dtype=np.uint8).reshape(48, 200, 300, 3)
        yield second, compare(points, detect(images, template)), compare(points, detect_rgb(images, models))


if __name__ == "__main__":
    for second, original, rgb in report(Path(sys.argv[1])):
        print(second, "single", original, "masked", rgb)
