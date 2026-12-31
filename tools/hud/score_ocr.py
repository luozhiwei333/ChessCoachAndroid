"""Recognition-only replay on the Android crop coordinates. Logs aggregate counts only."""
import csv
import math
import sys
from collections import Counter
from pathlib import Path

import cv2
import numpy as np
import onnxruntime as ort
import yaml


def recognize(session, alphabet, crop):
    # Mirrors RecPreprocessor (one crop), RGB NCHW and the app's greedy CTC.
    height, width = crop.shape[:2]
    image = cv2.resize(crop, (math.ceil(48 * width / height), 48), interpolation=cv2.INTER_LINEAR)
    tensor = image[:, :, ::-1].astype(np.float32) / 127.5 - 1.0
    feed = np.ascontiguousarray(tensor.transpose(2, 0, 1)[None])
    output = session.run(None, {session.get_inputs()[0].name: feed})[0][0]
    chars, confidences = [], []
    last = -1
    for row in output:
        best = int(row.argmax())
        if best and best != last and best <= len(alphabet):
            chars.append(alphabet[best - 1])
            confidences.append(float(row[best]))
        last = best
    text = "".join("".join(chars).split()).replace("／", "/")
    return text, sum(confidences) / len(confidences) if confidences else 0.0


def main(folder):
    rec = Path("app/src/main/assets/models/rec")
    alphabet = yaml.safe_load((rec / "inference.yml").read_text(encoding="utf-8"))["PostProcess"]["character_dict"]
    if alphabet[-1] != " ":
        alphabet.append(" ")
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = 2
    session = ort.InferenceSession(str(rec / "inference.onnx"), opts, providers=["CPUExecutionProvider"])
    stats = {k: Counter() for k in ("PURCHASE", "GOLD", "LEVEL", "XP")}
    joint = visible = 0
    with Path("tools/hud/timeline.csv").open(encoding="utf-8") as stream:
        for row in csv.DictReader(stream):
            readable = all(row[k] not in ("-", "?") for k in ("gold", "level", "xp"))
            visible += readable
            matched = set()
            for field, counts in stats.items():
                file = folder / (row["second"] + "-" + field + ".png")
                if not file.exists():
                    continue
                text, confidence = recognize(session, alphabet, cv2.imread(str(file)))
                expected = ("购买经验", "买经验") if field == "PURCHASE" else (row[field.lower()],)
                counts["crops"] += 1
                if field == "GOLD" and text.startswith(("·", "•")):
                    text = text[1:]
                if not 0.90 <= confidence <= 1:
                    counts["uncertain"] += 1
                elif text not in expected:
                    counts["disagree"] += 1
                else:
                    counts["agree"] += 1
                    matched.add(field)
            joint += int(readable and len(matched) == 4)
    for field, counts in stats.items():
        print("PP_ROI", field, dict(counts))
    print(f"PP_ROI marker_and_all_counters={joint}/{visible}")
    if any(stats[field]["crops"] == 0 for field in stats):
        raise RuntimeError("Incomplete crop replay")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
