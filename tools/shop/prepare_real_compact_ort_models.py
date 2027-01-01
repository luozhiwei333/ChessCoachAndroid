#!/usr/bin/env python3
"""Temporary test-only real recognizer variants; never put them in APK assets."""
import base64
import copy
import hashlib
import sys
from pathlib import Path

import onnx
from onnx import TensorProto
import yaml
from score_compact_ctc_finite import finite_model, CLASSES
from score_full_frame_compact_ctc import MODEL_SHA

def main(directory):
    model, config = directory / "inference.onnx", directory / "inference.yml"
    for f in (model, config):
        if hashlib.sha256(f.read_bytes()).hexdigest() != MODEL_SHA["rec/" + f.name]:
            raise RuntimeError("Pinned recognition asset mismatch")
    raw = onnx.load(model)
    onnx.checker.check_model(raw)
    if len(raw.graph.input) != 1:
        raise RuntimeError("Unexpected recognizer inputs")
    info = raw.graph.input[0].type.tensor_type
    dims = info.shape.dim
    if info.elem_type != TensorProto.FLOAT or len(dims) != 4 or dims[1].dim_value != 3 or dims[2].dim_value != 48:
        raise RuntimeError("Unexpected recognizer input type or shape")
    alphabet = yaml.safe_load(config.read_text(encoding="utf8"))["PostProcess"]["character_dict"]
    if alphabet[-1] != " ":
        alphabet.append(" ")
    if len(alphabet) + 1 != CLASSES or any(not isinstance(s, str) for s in alphabet):
        raise RuntimeError("Unexpected alphabet")
    # Base64 lines preserve exact UTF-8 characters including whitespace, newlines,
    # and supplementary code points. No character or result text is logged.
    (directory / "alphabet.b64").write_text(
        "".join(base64.b64encode(s.encode("utf8")).decode("ascii") + "\n" for s in alphabet),
        encoding="ascii",
    )
    for mode in ("explicit", "sum"):
        derived = finite_model(copy.deepcopy(raw), mode)
        onnx.checker.check_model(derived)
        path = directory / (mode + ".onnx")
        onnx.save(derived, path)
        print("MODEL_VARIANT_IN_TEMP", mode, hashlib.sha256(path.read_bytes()).hexdigest(), flush=True)

if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Provide temporary test directory")
    main(Path(sys.argv[1]))
