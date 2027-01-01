"""Pinned preparation grid replay and rejected battle-view negatives."""
import argparse
from collections import Counter
from hashlib import sha256
from io import BytesIO
import json
from pathlib import Path
from zipfile import ZipFile

import numpy as np
from PIL import Image

from formation_ground_projection import PROFILE, RANKS, SIZE, project_ground, supported_cells

THEME_ARCHIVE = "66cc00cc52d77dafee74e46803df59f94f12956e1769b8fbfafa914744134fe9"
FORMATION_ARCHIVE = "5a29528bc53c9529a1067923405daa57c8a6ee880b1236c348cf3eef7fe3d285"
OUTCOME_ARCHIVE = "d0c4f9f72a3212a237fcc4ba46ab1376ffc08093bc1aede5c51b9a00817c6427"

# Same-recording manual review. A05 and earlier published geometry form the
# static prior. D05 is development, D12 is same-window held-out replay (not a
# blind or independent match split). No dragged unit is a ground-contact label.
PREPARATION = {
    "A05": ("11m07-11m13", 5, True),
    "B07": ("11m24-11m30", 7, True),
    "C08": ("18m23-18m30", 8, True),
    "C10": ("18m23-18m30", 10, True),
    "D05": ("29m38-29m44", 5, True),
    "D12": ("29m38-29m44", 12, True),
    "A09": ("11m07-11m13", 9, False),
    "D11": ("29m38-29m44", 11, False),
}

# Manually observed ground contact/shadow centres, approximate integer pixels
# read from the corresponding visible hex outlines, not detector outputs.
# Only these clear middle-row candidates scored. Others remain unlabelled.
GROUND_CASES = {
    "D05": [((650,411),(1,1)), ((746,419),(1,2)), ((844,417),(1,3)),
            ((939,414),(1,4)), ((1038,410),(1,5)), ((598,475),(2,1))],
    "D12": [((652,412),(1,1)), ((747,420),(1,2)), ((843,417),(1,3)),
            ((940,414),(1,4)), ((1037,410),(1,5)), ((597,474),(2,1))],
}


def digest_file(path):
    h = sha256()
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def read_rgb(raw):
    with Image.open(BytesIO(raw)) as image:
        if image.size != SIZE:
            raise ValueError("Unexpected native resolution")
        return np.asarray(image.convert("RGB"))


def edge_support(rgb):
    """Conservative cyan vertical-edge support around the reviewed static grid.

    Colour alone is NOT a camera or placement-overlay classifier.
    """
    if rgb.shape != (720, 1600, 3):
        raise ValueError("Expected native RGB")
    r, g, b = rgb.astype(np.int16).transpose(2, 0, 1)
    mask = (g-r >= 16) & (b-r >= 20) & (g > 95) & (b > 105)
    result = {}
    for row, y, first, pitch in RANKS:
        support = mask[y-10:y+11].sum(0)
        pooled = np.maximum.reduce([np.roll(support, shift) for shift in (-1,0,1)])
        accepted = set()
        for j in range(8):
            edge = round(first - pitch/2 + j*pitch)
            local = pooled[edge-10:edge+11]
            strong = np.flatnonzero(local >= 18)
            # A thin contiguous local peak only, reject disconnected or broad
            # cyan patches even if they cover many rows.
            if 2 <= len(strong) <= 15 and strong[-1]-strong[0]+1 == len(strong):
                accepted.add(j)
        result[row] = accepted
    return result


def preparation(path):
    if digest_file(path) != THEME_ARCHIVE:
        raise ValueError("Expected theme/phase artifact 18205172072")
    with ZipFile(path) as z:
        for tag, (folder, number, visible) in PREPARATION.items():
            rgb = read_rgb(z.read(f"{folder}/frame-{number:02d}.jpg"))
            edges = edge_support(rgb)
            cells = supported_cells(edges)
            totals = Counter(row for row, _ in cells)
            print(tag, "manual_grid", visible, "two_sided_row_counts",
                  [totals[r] for r in range(4)])
            counts = Counter()
            for point, truth in GROUND_CASES.get(tag, []):
                result = project_ground(point, profile=PROFILE, size=SIZE,
                    placement_overlay=visible, panel_clear=True,
                    ground_reviewed=True, edges=edges)
                counts["correct" if result == truth else "unknown" if result is None else "wrong"] += 1
                print(tag, "ground", point, "manual_cell", truth, "hypothesis", result)
            if tag in GROUND_CASES:
                print(tag, "middle-ground", dict(counts), "n", len(GROUND_CASES[tag]))
            if not visible:
                assert not cells, "Unflagged colour support requires negative review"


def battle_negatives(path, expected_sha, count):
    """All reviewed frames lack a complete confirmed placement overlay.

    Log how often a colour-only prior would be misleading, then reject ALL
    because real battle/special/occluded camera contexts are not calibrated.
    """
    if digest_file(path) != expected_sha:
        raise ValueError("Unexpected candidate archive")
    total = Counter()
    seen = set()
    with ZipFile(path) as z:
        index = json.loads(z.read("frame-index.json"))
        if len(index["frames"]) != count:
            raise ValueError("Unexpected frame count")
        for entry in index["frames"]:
            raw = z.read(entry["file"])
            if entry["file"] in seen or sha256(raw).hexdigest() != entry["sha256"]:
                raise ValueError("Invalid frame index")
            seen.add(entry["file"])
            if "bytes" in entry and len(raw) != entry["bytes"]:
                raise ValueError("Frame length")
            edges = edge_support(read_rgb(raw))
            cells = supported_cells(edges)
            middle = {(row,col) for row,col in cells if row in (1,2)}
            total.update(frames=1, raw_any=int(bool(cells)), raw_cells=len(cells),
                         raw_middle_any=int(bool(middle)), raw_middle_cells=len(middle))
            # Evidence cannot assign a combat point, even if coincidentally the
            # same pixels meet the cyan edge heuristic.
            assert project_ground((556,411), profile=None, size=SIZE,
                placement_overlay=False, panel_clear=False, ground_reviewed=False,
                edges=edges) is None
    print("battle negatives", count, dict(total), "gated_hypotheses", 0)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("theme", type=Path, help="artifact 18205172072")
    parser.add_argument("formation", type=Path, help="artifact 18391756846")
    parser.add_argument("--outcome", type=Path, help="optional artifact 18408212941")
    args = parser.parse_args()
    preparation(args.theme)
    battle_negatives(args.formation, FORMATION_ARCHIVE, 132)
    if args.outcome:
        battle_negatives(args.outcome, OUTCOME_ARCHIVE, 38)
