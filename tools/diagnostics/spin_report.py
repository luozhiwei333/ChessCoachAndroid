"""Validate one SPIN_V1 or REC_V1 synthetic run. No real-screen speed or deployment verdict."""
import json
import re
import sys

CASES = ("rec_1x48", "rec_1x128", "rec_1x677", "rec_2x95", "det_480x1088")
HEADER = re.compile(
    r"(SPIN_V1|REC_V1) abi=(arm64-v8a|x86_64) sdk=([1-9][0-9]{1,2}) PASS "
    r"(calls=[0-9]+ cross=[0-9]+ off=[0-9]+ same=[0-9]+) second_run_ns=([1-9][0-9,/]*)"
)


def summarize(report: str) -> dict:
    """Only accept a complete, single-line report from the isolated runner."""
    if len(report) > 512:
        raise ValueError("length")
    match = HEADER.fullmatch(report.removesuffix("\n"))
    if match is None:
        raise ValueError("not a complete SPIN_V1 pass")
    suite, abi, sdk, counts, times = match.groups()
    shapes = CASES if suite == "SPIN_V1" else CASES[:-1]
    k = len(shapes)
    if counts != f"calls={8*k} cross={7*k} off={4*k} same={6*k}":
        raise ValueError("counts do not match suite")
    if int(sdk) < 35 or (abi == "x86_64" and sdk != "35"):
        raise ValueError("unsupported runtime")
    blocks = times.split("/")
    if len(blocks) != 4:
        raise ValueError("expected ABBA")
    matrix = []
    for block in blocks:
        row = block.split(",")
        if len(row) != len(shapes) or any(not re.fullmatch(r"[1-9][0-9]{0,11}", n) for n in row):
            raise ValueError("invalid samples")
        matrix.append(list(map(int, row)))
    if sum(map(sum, matrix)) >= 120_001_000_000:
        raise ValueError("outside runner budget")
    info = dict(suite=suite, abi=abi, sdk=int(sdk), scope="synthetic_session_run_only")
    # Neither an ABI string nor counters authenticate hardware. No extrapolation.
    if abi == "x86_64":
        return dict(info, mode="emulator_correctness_only")
    cases = {}
    for case, (a1, b1, b2, a2) in zip(shapes, zip(*matrix)):
        delta = [a1 - b1, a2 - b2]
        cases[case] = dict(default_ns=[a1, a2], off_ns=[b1, b2],
                           saved_ns=delta, off_lower_pairs=sum(d > 0 for d in delta))
    return dict(info, mode="arm64_report_only", cases=cases)


if __name__ == "__main__":
    try:
        print(json.dumps(summarize(sys.stdin.read(513)), indent=2))
    except ValueError:
        sys.exit("Rejected incomplete or invalid diagnostic report. No timings.")
