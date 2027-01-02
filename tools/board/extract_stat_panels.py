"""Offline right-side panel candidates only. No identity or combat inference."""
import json
from pathlib import Path
import subprocess
import sys

WIDTH, HEIGHT, HZ = 336, 608, 4
SIZE = WIDTH * HEIGHT * 3


def candidate(frame):
    if len(frame) != SIZE:
        raise ValueError("Short RGB frame")
    # Full-frame origin (1248,48). Require a broad dark card plus a green HP band.
    dark = 0
    for y in range(36, 576, 20):
        for x in range(24, 312, 16):
            i = (y * WIDTH + x) * 3
            dark += max(frame[i:i+3]) < 96
    if dark < 345:
        return False
    for y in (170, 176, 182):
        green = 0
        for x in range(32, 300, 4):
            i = (y * WIDTH + x) * 3
            r, g, b = frame[i:i+3]
            green += g - r > 30 and g - b > 12
        if green >= 12:
            return True
    return False


def main(source, out):
    from extract_purchase_windows import SOURCE, digest
    if source.stat().st_size != 1951853732 or digest(source) != SOURCE:
        raise ValueError("Expected pinned original recording")
    out.mkdir(exist_ok=False)
    frames = []
    cmd = ["ffmpeg", "-v", "error", "-xerror", "-i", str(source), "-an",
           "-vf", f"fps={HZ},crop={WIDTH}:{HEIGHT}:1248:48", "-pix_fmt", "rgb24",
           "-f", "rawvideo", "-"]
    n = 0
    with subprocess.Popen(cmd, stdout=subprocess.PIPE) as decoder:
        while frame := decoder.stdout.read(SIZE):
            if candidate(frame):
                if len(frames) >= 240:
                    raise ValueError("Unexpected panel count")
                path = out / f"{n:05}.ppm"
                path.write_bytes(f"P6\n{WIDTH} {HEIGHT}\n255\n".encode() + frame)
                frames.append([n, path.name, digest(path)])
            n += 1
    if decoder.returncode or not 7720 <= n <= 7740:
        raise ValueError("Incomplete decoding")
    print("PANEL_SCAN", n, "samples", len(frames), "candidates")
    (out / "index.json").write_text(json.dumps(dict(source=SOURCE, hz=HZ, samples=n,
        candidates=frames, scope="approximate ticks, offline review only")), encoding="utf8")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
