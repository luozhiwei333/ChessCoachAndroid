"""Offline full-frame-rate scan of the pinned recording's right-side stats UI."""
from fractions import Fraction
import json
from pathlib import Path
import re
import subprocess
import sys
import tempfile

WIDTH, HEIGHT = 336, 608
SIZE = WIDTH * HEIGHT * 3
# Coarse UI colours at fixed icon centres, independent of current HP.
# Chosen on the four 4 Hz panel windows. No independent recall claim.
ICONS = ((105,236, (220,125,60)), (170,236, (125,105,240)),
         (236,236, (235,190,100)), (300,236, (75,225,240)),
         (40,276, (235,230,165)), (105,276, (160,70,55)),
         (236,276, (230,230,225)), (300,276, (100,215,145)))


def icon_count(rgb):
    if len(rgb) != SIZE:
        raise ValueError("Truncated crop")
    hits = 0
    for x, y, color in ICONS:
        pos = (y * WIDTH + x) * 3
        if all(abs(rgb[pos+k] - color[k]) <= 52 for k in range(3)):
            hits += 1
    return hits


def timestamps(lines, count):
    """Join by decoded index, using integer PTS instead of nominal FPS."""
    unit = None
    result = []
    for line in lines:
        if "showinfo" not in line:
            continue
        config = re.search(r"config in time_base:\s*(\d+/\d+)", line)
        if config:
            if unit is not None:
                raise ValueError("Unexpected time base change")
            unit = Fraction(config[1])
        frame = re.search(r"\bn:\s*(\d+)\s+pts:\s*(-?\d+)\s", line)
        if frame:
            if not unit or int(frame[1]) != len(result):
                raise ValueError("Missing frame metadata")
            pts = int(frame[2])
            if result and pts <= result[-1]:
                raise ValueError("Non-increasing PTS")
            result.append(pts)
    if not result or len(result) != count:
        raise ValueError("Incomplete timing")
    return unit, result


def scan(source, out):
    from extract_purchase_windows import SOURCE, digest
    if source.stat().st_size != 1951853732 or digest(source) != SOURCE:
        raise ValueError("Wrong recording")
    out.mkdir(exist_ok=False)
    cmd = ["ffmpeg", "-nostats", "-xerror", "-i", str(source), "-map", "0:v:0",
           "-vf", f"crop={WIDTH}:{HEIGHT}:1248:48,showinfo=checksum=0",
           "-fps_mode", "passthrough", "-pix_fmt", "rgb24", "-f", "rawvideo", "-"]
    n = 0
    saved = []
    with tempfile.TemporaryFile(mode="w+t", encoding="utf8", errors="replace") as log:
        with subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=log) as decoder:
            while frame := decoder.stdout.read(SIZE):
                hits = icon_count(frame)
                if hits >= 5:
                    if len(saved) >= 600:
                        raise ValueError("Unexpected number of panels")
                    path = out / f"{n:06d}.ppm"
                    path.write_bytes(f"P6\n{WIDTH} {HEIGHT}\n255\n".encode() + frame)
                    saved.append(dict(index=n, icons=hits, file=path.name, sha256=digest(path)))
                n += 1
        log.seek(0)
        if decoder.returncode:
            raise RuntimeError("Decoder failure: " + log.read()[-500:])
        unit, pts = timestamps(log, n)
    if not 1930 <= (pts[-1] - pts[0]) * unit <= 1935:
        raise ValueError("Incomplete recording")
    for row in saved:
        row["pts"] = pts[row["index"]]
    # Require at least one hit in each previously reviewed window.
    for tick in (2209, 2277, 5471, 6982):
        if not any(abs(r["pts"] * unit - Fraction(tick, 4)) <= Fraction(1, 2) for r in saved):
            raise ValueError("Missing known window")
    print("PANEL_SCAN", n, "decoded", len(saved), "candidates")
    (out / "index.json").write_text(json.dumps(dict(
        source=SOURCE, timeBase=str(unit), frames=n, first=pts[0], last=pts[-1],
        candidates=saved, scope="manual review only; repeated frames are not independent"
    ), indent=2) + "\n", encoding="utf8")


if __name__ == "__main__":
    scan(Path(sys.argv[1]), Path(sys.argv[2]))
