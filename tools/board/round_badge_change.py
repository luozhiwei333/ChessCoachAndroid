"""Chronological HUD change probe, fixed recording only. No outcome prediction."""
from dataclasses import dataclass
from pathlib import Path
import subprocess
import sys

if __package__:
    from .audit_round_alignment import normalized, similarity
else:
    from audit_round_alignment import normalized, similarity


@dataclass(frozen=True)
class Change:
    first_tick: int
    confirmed_tick: int


def detect(samples, opening, hz):
    """Take (colour, normalized digits) starting at s. No later template or tail time."""
    if hz not in (1, 4) or type(opening) is not int or opening < 1:
        raise ValueError("Unsupported cadence or opening")
    baseline = []
    pending = []
    for i, sample in enumerate(samples):
        usable = sample[0] in ("orange", "blue") and bool(sample[1])
        if i <= opening:
            if usable:
                baseline.append(sample)
            if i == opening:
                if len(baseline) < hz+1 or i+1-len(baseline) > 2:
                    return None
                old = baseline[-1]
                if not usable or any(similarity(p, old) < .92 for p in baseline):
                    return None
            continue
        if not usable or similarity(sample, old) >= .85:
            pending.clear()
            continue
        if pending and similarity(sample, pending[0]) < .92:
            pending.clear()
        pending.append(sample)
        # One second of sustained change, never backdate the confirmation.
        if len(pending) == hz+1:
            return Change(i-hz, i)
    return None


def measure(crop):
    """48x24 RGB crop at (576,216) in 640x288 coordinates."""
    if len(crop) != 48 * 24 * 3:
        raise ValueError("Truncated crop")
    def pixel(x, y):
        i = (y*48 + x)*3
        return crop[i:i+3]
    colours = [pixel(x, y) for y in range(9, 17) for x in range(14, 30)]
    r, g, b = [sum(v)/len(v) for v in zip(*colours)]
    colour = None
    if 60 <= max(r,g,b) <= 115:
        colour = "orange" if r-b > 40 else "blue" if r-b < -20 else None
    gray = []
    for y in range(9, 19):
        for x in range(21, 30):
            r,g,b = pixel(x,y)
            gray.append((299*r + 587*g + 114*b + 500)//1000)
    if max(gray) - min(gray) < 50:
        return None, ()
    return colour, normalized(gray)


def source_series(path, start, stop):
    count = (stop-start)*4
    rgb = subprocess.check_output([
        "ffmpeg", "-v", "error", "-nostdin", "-xerror", "-ss", str(start),
        "-i", str(path), "-map", "0:v:0", "-an", "-frames:v", str(count),
        "-vf", "fps=4,crop=120:60:1440:540,scale=48:24:flags=bicubic",
        "-pix_fmt", "rgb24", "-f", "rawvideo", "-"])
    size = 48*24*3
    if len(rgb) != count*size:
        raise ValueError("Incomplete window")
    return [measure(rgb[i:i+size]) for i in range(0,len(rgb),size)]


def dense_replay(path):
    from audit_battle_outcome_metadata import load_inputs
    from replay_round_markers import DIGEST
    from extract_purchase_windows import digest
    from zipfile import ZipFile
    from PIL import Image

    if digest(path) != DIGEST:
        raise ValueError("Wrong dense archive")
    windows, _ = load_inputs()
    with ZipFile(path) as z:
        last = None
        for s, c, _ in windows:
            samples = []
            for t in range(s, min(1933, c+41)):
                if last != t // 16:
                    last = t // 16
                    with z.open(f"sheets/dense-{last+1:03}.jpg") as f, Image.open(f) as src:
                        sheet = src.convert("RGB")
                x, y = (t%4)*640+576, (t%16//4)*380+216
                samples.append(measure(sheet.crop((x,y,x+48,y+24)).tobytes()))
            result = detect(samples, c-s, 1)
            print("BADGE1", s, len(samples), result.first_tick if result else -1,
                  result.confirmed_tick if result else -1)


def main(path):
    from extract_purchase_windows import SOURCE, digest
    from extract_formation_windows import WINDOWS
    if path.stat().st_size != 1951853732 or digest(path) != SOURCE:
        raise ValueError("Wrong recording")
    for s,c,_ in WINDOWS:
        # Stop at the pinned recording boundary. Only s and c are inputs.
        series = source_series(path, s, min(c+41, 1933))
        change = detect(series, (c-s)*4, 4)
        print("BADGE4", s, len(series),
              change.first_tick if change else -1,
              change.confirmed_tick if change else -1, flush=True)


if __name__ == "__main__":
    if len(sys.argv) == 3 and sys.argv[1] == "--dense":
        dense_replay(Path(sys.argv[2]))
    else:
        main(Path(sys.argv[1]))
