"""Produce x86-only diagnostic graphs from the pinned detector; never ship these."""
from hashlib import sha256
from pathlib import Path
import sys

import onnx
from onnx import helper, TensorProto

root = Path(sys.argv[1])
src = (root / "det.onnx").read_bytes()
assert sha256(src).hexdigest() == "d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e"
model = onnx.load_model_from_string(src)
graph = model.graph
assert len(graph.node) == 242 and len(graph.output) == 1
last = graph.node[-1]
assert last.op_type == "Sigmoid" and not last.domain and not last.attribute
assert list(last.input) == ["Add.221"] and list(last.output) == [graph.output[0].name] == ["fetch_name_0"]
graph.output[0].name = last.input[0]
del graph.node[-1]
onnx.checker.check_model(model)
onnx.save_model(model, root / "pre.onnx")

def tensor(name):
    return helper.make_tensor_value_info(name, TensorProto.FLOAT, [1, 1, 480, 1088])

tail = helper.make_graph([helper.make_node("Sigmoid", ["x"], ["y"])],
                         "tail", [tensor("x")], [tensor("y")])
opset = next(op for op in model.opset_import if not op.domain)
only = helper.make_model(tail, opset_imports=[opset], ir_version=model.ir_version)
onnx.checker.check_model(only)
onnx.save_model(only, root / "tail.onnx")
for name in ("pre.onnx", "tail.onnx"):
    print("X86_SPLIT_ASSET", name, sha256((root / name).read_bytes()).hexdigest())
