"""Compare two cadences and review-frame choices. No model inputs or labels."""
from collections import Counter
from pathlib import Path
import sys


def parse_native(lines, windows):
    """Validate BADGE4 stdout in order, with no dropped or truncated windows."""
    if len(lines) != len(windows):
        raise ValueError("Missing or extra windows")
    result = {}
    for line, (s, c, _) in zip(lines, windows):
        tag, key, n, first, confirmed = line.split()
        n, first, confirmed = int(n), int(first), int(confirmed)
        if tag != "BADGE4" or int(key) != s or s in result or n != 4*(min(1933,c+41)-s):
            raise ValueError("Unexpected probe index")
        if (first, confirmed) == (-1, -1):
            result[s] = None
        elif (c-s)*4 < first and confirmed == first+4 and confirmed < n:
            result[s] = confirmed
        else:
            raise ValueError("Invalid change times")
    return result


def compare(t1, t4):
    """Inputs are confirmation ticks from the same s. No trigger is not zero."""
    if t1 is None or t4 is None:
        return None
    return abs(t1*4-t4)


def dense_features(path, seconds):
    from PIL import Image
    from zipfile import ZipFile
    from replay_round_markers import DIGEST
    from extract_purchase_windows import digest
    from round_badge_change import measure

    if digest(path) != DIGEST:
        raise ValueError("Unexpected timeline")
    values = {}
    with ZipFile(path) as z:
        for sheet in sorted({t//16 for t in seconds}):
            with z.open(f"sheets/dense-{sheet+1:03}.jpg") as f, Image.open(f) as src:
                for t in range(16*sheet, 16*sheet+16):
                    if t in seconds:
                        x, y = (t%4)*640+576, (t%16//4)*380+216
                        values[t] = measure(src.crop((x,y,x+48,y+24)).convert("RGB").tobytes())
    return values


def audit(dense, results):
    from audit_battle_outcome_metadata import load_inputs
    from audit_round_alignment import phase
    from replay_round_markers import REVIEW
    from round_badge_change import detect

    windows, _ = load_inputs()
    native = parse_native(results.read_text(encoding="ascii").splitlines(), windows)
    seconds = {t for s,c,_ in windows for t in range(s-15, min(c+41,1933))}
    seconds.update(row[3] for row in REVIEW.values())
    samples = dense_features(dense, seconds)
    differences, coverage, choices = Counter(), Counter(), Counter()
    controls = 0
    for s,c,e in windows:
        # Shifted earlier window as a control. An unreadable baseline can abstain.
        early = [samples[t] for t in range(s-15,s)]
        controls += int(detect(early, 4, 1) is not None)
        observed = (samples[t] for t in range(s, min(c+41,1933)))
        event = detect(observed, c-s, 1)
        tick = event.confirmed_tick if event else None
        coverage[tick is not None, native[s] is not None] += 1
        offset = compare(tick, native[s])
        if offset is not None:
            differences[offset] += 1

        # Only the retrospective audit below can see the later reference.
        if s in REVIEW and event is not None:
            old, later = samples[s], samples[REVIEW[s][3]]
            fixed = phase(samples[e+4], old, later)
            adaptive = phase(samples[s+tick], old, later)
            choices[fixed, adaptive] += 1
            print("COMPARE", s, "old_tail", e+4, fixed, "confirmed", s+tick, adaptive)
    print("CONTROL_TRIGGERS", controls, "windows", len(windows))
    print("COVERAGE_1HZ_4HZ", dict(coverage))
    print("ABS_DIFF_QUARTER_SECONDS", dict(differences))
    print("FIXED_TO_CONFIRMED", dict(choices))


if __name__ == "__main__":
    default = Path(__file__).resolve().parents[2] / "docs/BADGE4_53244479819.txt"
    audit(Path(sys.argv[1]), Path(sys.argv[2]) if len(sys.argv)>2 else default)
