#!/usr/bin/env python3
"""Fail-closed parser for ONLY anonymous x86 ART compact timing aggregates."""
import re
import sys
from pathlib import Path

CASES = {"b1w48": (1, 48), "b1w128": (1, 128), "b1w677": (1, 677),
         "b2w95": (2, 95), "b3w191": (3, 191), "b4w320": (4, 320)}
MODES = ("dense", "explicit", "sum")
PHASES = ("input", "run", "extract", "close", "decode", "host", "total")
BLOCKS = ("1", "2")


def need(cond):
    if not cond:
        raise ValueError("Malformed or incomplete diagnostic benchmark report")


def uint(s):
    need(re.fullmatch(r"0|[1-9]\d*", s) is not None)
    n = int(s)
    need(n < 2**63)
    return n


def sint(s):
    need(re.fullmatch(r"0|-?[1-9]\d*", s) is not None)
    n = int(s)
    need(-(2**63) < n < 2**63)
    return n


def boolean(s):
    need(s in ("true", "false"))
    return s == "true"


def fields(line):
    prefix, *items = line.split(" ")
    d = {}
    for item in items:
        need(item.count("=") == 1)
        k, v = item.split("=", 1)
        need(k and v and k not in d)
        d[k] = v
    return prefix, d


def exact(d, keys):
    need(set(d) == set(keys))


def parse(raw):
    raw = raw.splitlines()
    need([x for x in raw if x.startswith("INSTRUMENTATION_CODE:")] == ["INSTRUMENTATION_CODE: -1"])
    kv = {}
    for line in raw:
        if line.startswith("INSTRUMENTATION_RESULT: benchmark_"):
            k, v = line.removeprefix("INSTRUMENTATION_RESULT: ").split("=", 1)
            need(k not in kv)
            kv[k] = v
    # Header + six shape + 36 mode + 24 paired + two screen + study = 70.
    need(set(kv) == {"benchmark_status"} | {f"benchmark_line_{i}" for i in range(70)})
    need(kv["benchmark_status"] == "PASS")
    lines = [kv[f"benchmark_line_{i}"] for i in range(70)]
    need(lines[0] == "ART_CTC_BENCHMARK sdk=35 abi=x86_64 permissions=0 assets_sha256=PASS count=5 ORT=1.21.1")
    shape, mode, pair, screen = {}, {}, {}, {}
    study = None
    for line in lines[1:]:
        kind, d = fields(line)
        if kind == "ART_CTC_SHAPE":
            exact(d, ("shape", "batch", "width", "time_steps", "winner_steps"))
            key = d["shape"]
            need(key in CASES and key not in shape)
            b, w = CASES[key]
            need((uint(d["batch"]), uint(d["width"])) == (b, w))
            t = uint(d["time_steps"])
            need(1 <= t <= 3200 and uint(d["winner_steps"]) == b*t)
            shape[key] = b*t
        elif kind == "ART_CTC_MODE":
            metrics = {f"{p}_{s}_ns" for p in PHASES for s in ("med", "p90")}
            exact(d, metrics | {"shape", "block", "mode", "samples", "owned_dense_samples"})
            key = (d["shape"], d["block"], d["mode"])
            need(key[0] in CASES and key[1] in BLOCKS and key[2] in MODES and key not in mode)
            need(uint(d["samples"]) == 12)
            need(uint(d["owned_dense_samples"]) == (12 if key[2] == "dense" else 0))
            values = {k: uint(d[k]) for k in metrics}
            for p in PHASES:
                need(values[f"{p}_med_ns"] <= values[f"{p}_p90_ns"])
                for s in ("med", "p90"):
                    need(values[f"{p}_{s}_ns"] <= values[f"total_{s}_ns"])
            need(values["host_med_ns"] > 0 and values["total_med_ns"] > 0)
            mode[key] = values
        elif kind == "ART_CTC_PAIRED":
            exact(d, ("shape", "block", "mode", "samples", "host_ratio_permille", "host_saving_med_ns",
                      "host_wins", "total_ratio_permille", "total_saving_med_ns", "total_wins",
                      "host_signal", "total_signal"))
            key = (d["shape"], d["block"], d["mode"])
            need(key[0] in CASES and key[1] in BLOCKS and key[2] in MODES[1:] and key not in pair)
            need(uint(d["samples"]) == 12)
            vals = {k: uint(d[k]) for k in ("host_ratio_permille", "host_wins", "total_ratio_permille", "total_wins")}
            need(vals["host_wins"] <= 12 and vals["total_wins"] <= 12)
            for k in ("host_saving_med_ns", "total_saving_med_ns"):
                vals[k] = sint(d[k])
            for k in ("host_signal", "total_signal"):
                vals[k] = boolean(d[k])
            pair[key] = vals
        elif kind == "ART_CTC_SCREEN":
            exact(d, ("mode", "shapes", "repeat_host_shapes", "repeat_total_shapes", "repeat_both_shapes"))
            key = d["mode"]
            need(key in MODES[1:] and key not in screen and uint(d["shapes"]) == 6)
            screen[key] = {k: uint(d[k]) for k in ("repeat_host_shapes", "repeat_total_shapes", "repeat_both_shapes")}
        elif kind == "ART_CTC_STUDY":
            need(study is None)
            exact(d, ("cases", "blocks", "warm_rounds", "measure_rounds", "modes", "measured_runs", "warmup_runs",
                      "initial_dense_runs", "measured_owned_dense_runs", "per_shape_pass_steps",
                      "per_shape_dense_bytes", "per_shape_compact_bytes", "winner_ctc_gate_mismatch"))
            study = {k: uint(v) for k, v in d.items()}
        else:
            need(False)
    need(set(shape) == set(CASES))
    need(set(mode) == {(c, b, m) for c in CASES for b in BLOCKS for m in MODES})
    need(set(pair) == {(c, b, m) for c in CASES for b in BLOCKS for m in MODES[1:]})
    need(set(screen) == set(MODES[1:]))
    for (c, b, m), p in pair.items():
        a, d = mode[(c,b,m)], mode[(c,b,"dense")]
        host = p["host_ratio_permille"] <= 800 and p["host_saving_med_ns"] >= 200_000 and p["host_wins"] >= 10 and a["host_p90_ns"] <= d["host_p90_ns"]
        total = p["total_ratio_permille"] <= 900 and p["total_wins"] >= 9 and a["total_p90_ns"] * 100 <= d["total_p90_ns"] * 105
        need(p["host_signal"] == host and p["total_signal"] == total)
    for m in MODES[1:]:
        need(screen[m] == {
            "repeat_host_shapes": sum(all(pair[(c,b,m)]["host_signal"] for b in BLOCKS) for c in CASES),
            "repeat_total_shapes": sum(all(pair[(c,b,m)]["total_signal"] for b in BLOCKS) for c in CASES),
            "repeat_both_shapes": sum(all(pair[(c,b,m)]["host_signal"] and pair[(c,b,m)]["total_signal"] for b in BLOCKS) for c in CASES),
        })
    steps = sum(shape.values())
    need(study == {"cases":6, "blocks":2, "warm_rounds":6, "measure_rounds":12, "modes":3,
                   "measured_runs":432, "warmup_runs":216, "initial_dense_runs":6,
                   "measured_owned_dense_runs":144, "per_shape_pass_steps":steps,
                   "per_shape_dense_bytes":steps*18710*4, "per_shape_compact_bytes":steps*12+6*8,
                   "winner_ctc_gate_mismatch":0})
    # Return only validated closed-vocabulary aggregates, never raw log text.
    return lines


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Expected instrumentation report file")
    try:
        raw = Path(sys.argv[1]).read_text()
        validated = parse(raw)
    except (ValueError, KeyError, OverflowError):
        for line in raw.splitlines():
            if re.fullmatch(r"INSTRUMENTATION_RESULT: benchmark_line_\d+=ART_CTC_BENCHMARK_FAILURE stage=[a-z0-9_]+(?: error=[A-Za-z0-9_]+)?",line):
                print(line)
        raise SystemExit("ART_CTC_BENCHMARK report rejected; no timing conclusions")
    print("\n".join(validated))
    print("ANDROID_ART_X86_64_CTC_BENCHMARK_VALIDATED (synthetic parity only; not phone performance)")
