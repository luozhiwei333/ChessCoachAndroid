"""Fixed 1 Hz native samples for candidate 606 outcome evidence, research only.

No sound, inferred outcome, identity, real-time or execution interface. The
source is the existing user's explicitly supplied, hash-pinned recording.
"""
import json
from pathlib import Path
import subprocess
import sys

if __package__:
    from .extract_purchase_windows import SOURCE, digest
else:
    from extract_purchase_windows import SOURCE, digest

SOURCE_BYTES = 1951853732
START_SECOND = 611
END_SECOND = 648
EXPECTED_SIZE = (1600, 720)


def sample_seconds():
    return tuple(range(START_SECOND, END_SECOND + 1))


def verify_source(source):
    if source.stat().st_size != SOURCE_BYTES or digest(source) != SOURCE:
        raise ValueError("Expected pinned original user recording")


def extract(source, out):
    verify_source(source)
    out.mkdir(parents=True, exist_ok=False)
    index = []
    for second in sample_seconds():
        name = f"t{second:04d}.jpg"
        path = out / name
        subprocess.run(["ffmpeg", "-nostdin", "-hide_banner", "-loglevel", "error",
                        "-ss", str(second), "-i", str(source), "-map", "0:v:0",
                        "-an", "-sn", "-dn", "-frames:v", "1", "-q:v", "2",
                        str(path)], check=True, timeout=60)
        if not path.is_file() or path.stat().st_size <= 0:
            raise RuntimeError("Missing native outcome candidate frame")
        metadata = json.loads(subprocess.check_output(
            ["ffprobe", "-v", "error", "-select_streams", "v:0",
             "-show_entries", "stream=width,height", "-of", "json", str(path)], timeout=10))
        if metadata["streams"] != [{"width": EXPECTED_SIZE[0], "height": EXPECTED_SIZE[1]}]:
            raise RuntimeError("Unexpected autorotated resolution")
        index.append({"file": name, "approx_source_second": second,
                      "width": EXPECTED_SIZE[0], "height": EXPECTED_SIZE[1],
                      "bytes": path.stat().st_size, "sha256": digest(path)})
    if (len(index) != 38 or set(out.glob("*.jpg")) != {out / entry["file"] for entry in index}):
        raise RuntimeError("Incomplete or unexpected sample set")

    manifest = {
        "schemaVersion": 1,
        "sourceSha256": SOURCE,
        "sourceBytes": SOURCE_BYTES,
        "sampleHz": 1,
        "window": {"candidate": 606, "short_timer_candidate": 606,
                   "long_timer_candidate": 612, "low_timer_candidate": 639,
                   "first_approx_source_second": START_SECOND,
                   "last_approx_source_second": END_SECOND,
                   "ring_before_candidate": 95, "ring_after_candidate": 86,
                   "round_outcome": None, "formation_identity": None,
                   "explicit_result_review": "PENDING_MANUAL_REVIEW"},
        "frames": index,
    }
    (out / "frame-index.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print("Outcome evidence candidate", 606, "native frames", len(index),
          "approximate seconds", START_SECOND, END_SECOND, "outcome UNKNOWN")


if __name__ == "__main__":
    extract(Path(sys.argv[1]), Path(sys.argv[2]))
