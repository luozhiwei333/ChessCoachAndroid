"""Stage only the three SHA-pinned offline diagnostic graphs in an external temp dir."""
from hashlib import sha256
from pathlib import Path
import sys

from tools.diagnostics.replay_invalid_only_detector import prefix_graph, MODEL
from tools.diagnostics.sigmoid_invalid_only_hypothesis import hypothesis_model


def main(root):
    root=root.resolve()
    if root.is_relative_to(Path.cwd().resolve()):
        raise ValueError("Never stage graphs inside repository")
    if {p.name for p in root.iterdir()}!={"det.onnx"}:
        raise ValueError("Expected original detector only")
    original=(root/"det.onnx").read_bytes()
    if sha256(original).hexdigest()!=MODEL:
        raise ValueError("Original detector mismatch")
    models=(
        ("pre.onnx",prefix_graph(original),"5764b08bf05b098ed82d3f9895a51669089f48f904bf50d0b5279130d588d996"),
        ("conditional.onnx",hypothesis_model(),"915ee79c00c194b07a8b0806babd7d7b570f5a627871743ec991d2653181c0f4"),
    )
    for filename,data,sha in models:
        if sha256(data).hexdigest()!=sha:
            raise ValueError("Unexpected diagnostic graph")
        with (root/filename).open("xb") as f:
            f.write(data)
    print("DIAGNOSTIC_GRAPHS_VERIFIED",len(models)+1, "NO_DEPLOYMENT")


if __name__=="__main__":
    main(Path(sys.argv[1]))
