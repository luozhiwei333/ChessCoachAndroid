"""Verify fixed offline tail-anchor observations, never infer round outcomes."""
import csv
from collections import Counter
from hashlib import sha256
import json
from pathlib import Path
import re
import sys
from zipfile import ZipFile

ARCHIVE = "5a29528bc53c9529a1067923405daa57c8a6ee880b1236c348cf3eef7fe3d285"
SOURCE = "a8b1bbccc009645feb87d8008ad8e34e2e36fd4c72cf3b48a28a71bb48b3479b"
TABLE = Path(__file__).with_name("tail_anchor_review.csv")
STAGE = re.compile(r"[1-9][0-9]*-[1-7]")


def validate_rows(rows, expected):
    """Validate coverage/anchor binding; glyphs are display-only observations."""
    seen = set()
    counts = Counter()
    for row in rows:
        s = int(row["candidate"])
        if s in seen or s not in expected:
            raise ValueError("Unexpected candidate or duplicate")
        seen.add(s)
        if (int(row["before_second"]), int(row["after_second"])) != expected[s]:
            raise ValueError("Unexpected tail timestamps")
        before, after = row["before_stage"], row["after_stage"]
        head, glyph, explicit = row["after_header"], row["ordinal_glyph"], row["explicit_text"]
        if not STAGE.fullmatch(before):
            raise ValueError("Missing before stage")
        b = int(row["before_timer"])
        a = int(row["after_timer"]) if row["after_timer"] else None
        if not 0 <= b <= 90 or (a is not None and not 0 <= a <= 90):
            raise ValueError("Invalid visible timer")
        if head == "terminal":
            if after or a is not None or explicit != "match_victory" or glyph != "unknown":
                raise ValueError("Contradictory terminal evidence")
            counts["terminal_match_text"] += 1
        else:
            if not STAGE.fullmatch(after) or explicit != "none":
                raise ValueError("Unexpected stage or explicit result")
            if head not in ("expanded", "collapsed", "notification", "overlapping_bar"):
                raise ValueError("Unknown header")
            if (a is None) != (head == "overlapping_bar"):
                raise ValueError("Uncertain timer must remain unknown")
            if head == "expanded":
                if glyph not in ("check", "cross", "unknown"):
                    raise ValueError("Unexpected visible glyph")
                counts[f"expanded_{glyph}"] += 1
            elif glyph != "unknown":
                raise ValueError("A hidden glyph cannot be labeled")
            counts["same_stage" if before == after else "stage_changed"] += 1
            if a is not None:
                counts["after_timer_0_to_2" if a <= 2 else "after_timer_above_2"] += 1
            else:
                counts["after_timer_unknown"] += 1
        counts["before_timer_0_to_5" if b <= 5 else "before_timer_above_5"] += 1
    if seen != set(expected):
        raise ValueError("Incomplete review")
    counts["round_outcomes_unknown"] = len(seen)
    return counts


def read_archive(path):
    from PIL import Image
    from io import BytesIO
    if sha256(path.read_bytes()).hexdigest() != ARCHIVE:
        raise ValueError("Wrong fixed archive")
    with ZipFile(path) as z:
        index = json.loads(z.read("frame-index.json"))
        if index["sourceSha256"] != SOURCE or len(index["windows"]) != 22:
            raise ValueError("Wrong source scope")
        expected = {w["short_timer_candidate"]: (w["low_timer_candidate"]-1,w["low_timer_candidate"]+4)
                    for w in index["windows"]}
        seen = set()
        for f in index["frames"]:
            key = (f["candidate"],f["anchor"])
            if key in seen or key[0] not in expected:
                raise ValueError("Duplicate or unexpected frame")
            seen.add(key)
            raw = z.read(f["file"])
            if sha256(raw).hexdigest()!=f["sha256"]:
                raise ValueError("Frame integrity")
            with Image.open(BytesIO(raw)) as im:
                if im.size != (1600,720):
                    raise ValueError("Frame size")
            if key[1] in ("tail_before","tail_after") and f["approx_source_second"] != expected[key[0]][key[1]=="tail_after"]:
                raise ValueError("Tail anchor mismatch")
        required={(s,role) for s in expected for role in ("pre","before_long_timer","long_timer","early_motion","tail_before","tail_after")}
        if seen!=required:
            raise ValueError("Incomplete six-anchor coverage")
    return expected


def report(path):
    expected = read_archive(path)
    with TABLE.open(newline="",encoding="utf-8") as f:
        result = validate_rows(list(csv.DictReader(f)),expected)
    print("TAIL_DISPLAY_EVIDENCE_ONLY",dict(sorted(result.items())))
    print("NO_ROUND_OUTCOME_OR_TRAINING_LABELS")


if __name__ == "__main__":
    report(Path(sys.argv[1]))
