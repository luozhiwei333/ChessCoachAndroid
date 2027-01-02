"""Use the already-reviewed whole-group audit with one fixed diagnostic detector.
No production asset mutation; both full and scoped passes receive the same candidate.
"""
import argparse
from pathlib import Path

if __package__:
    from . import replay_whole_group_scope as base
else:
    import replay_whole_group_scope as base

ORIGINAL={
    "det/inference.onnx":"d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e",
    "rec/inference.onnx":"5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634",
    "rec/inference.yml":"ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1",
}
CANDIDATE="929c56a377baf3c1980a6bdcbf6d5ac0beece38cde287e2823543237e830d4f3"


def replay(archive,models):
    if base.MODEL_SHA!=ORIGINAL:
        raise ValueError("Reviewed reference model contract changed")
    # Refuse a production model directory; no checked-in asset can be changed here.
    if models.resolve().is_relative_to(Path(__file__).resolve().parents[2]):
        raise ValueError("Diagnostic model path must be outside the checkout")
    original=base.MODEL_SHA
    candidate={**original,"det/inference.onnx":CANDIDATE}
    try:
        base.MODEL_SHA=candidate
        # Existing replay verifies every input SHA and all kept group bits.
        return base.real_replay(archive,models)
    finally:
        base.MODEL_SHA=original


if __name__=="__main__":
    args=argparse.ArgumentParser()
    args.add_argument("--archive",required=True,type=Path)
    args.add_argument("--models",required=True,type=Path)
    a=args.parse_args()
    replay(a.archive,a.models)
