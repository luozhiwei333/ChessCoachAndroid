"""Create a candidate only in an external diagnostic directory; never modify original bytes."""
import hashlib
from pathlib import Path
import sys

import onnx
from onnx import helper

from tools.diagnostics.replay_invalid_only_detector import MODEL, prefix_graph
from tools.diagnostics.sigmoid_invalid_only_hypothesis import hypothesis_model

PREFIX="cc_diag_conditional_"


def make_full_candidate(raw):
    if hashlib.sha256(raw).hexdigest()!=MODEL:
        raise ValueError("Unexpected original detector")
    model=onnx.load_from_string(raw)
    graph=model.graph
    last=graph.node[-1]
    if len(graph.node)!=242 or len(graph.output)!=1 or last.op_type!="Sigmoid" or last.domain or last.attribute or list(last.input)!=["Add.221"] or list(last.output)!=["fetch_name_0"]:
        raise ValueError("Unexpected original Sigmoid")
    original_prefix=tuple(n.SerializeToString() for n in graph.node[:-1])
    original_weights=tuple(w.SerializeToString() for w in graph.initializer)
    original_output=graph.output[0].SerializeToString()
    names={name for node in graph.node for name in (*node.input,*node.output)}
    names.update(x.name for x in (*graph.input,*graph.output,*graph.value_info,*graph.initializer))
    if any(n.startswith(PREFIX) for n in names):
        raise ValueError("Diagnostic name collision")
    name=lambda n:PREFIX+n
    last.output[0]=name("baseline")
    graph.initializer.extend([
        helper.make_tensor(name("one"),onnx.TensorProto.FLOAT,[],[1.0]),
        helper.make_tensor(name("zero"),onnx.TensorProto.FLOAT,[],[0.0]),
    ])
    def node(op,inputs,output):
        return helper.make_node(op,inputs,[output])
    x="Add.221"
    graph.node.extend([
        node("Abs",[x],name("abs")),
        node("Neg",[name("abs")],name("minus_abs")),
        node("Exp",[name("minus_abs")],name("z")),
        node("Add",[name("one"),name("z")],name("den")),
        node("Div",[name("one"),name("den")],name("positive")),
        node("Div",[name("z"),name("den")],name("negative")),
        node("GreaterOrEqual",[x,name("zero")],name("nonnegative")),
        node("Where",[name("nonnegative"),name("positive"),name("negative")],name("stable")),
        node("Less",[name("baseline"),name("zero")],name("below")),
        node("Greater",[name("baseline"),name("one")],name("above")),
        node("Or",[name("below"),name("above")],name("outside")),
        node("Where",[name("outside"),name("stable"),name("baseline")],"fetch_name_0"),
    ])
    if (tuple(n.SerializeToString() for n in graph.node[:241])!=original_prefix or
            tuple(w.SerializeToString() for w in graph.initializer[:len(original_weights)])!=original_weights or
            graph.output[0].SerializeToString()!=original_output or len(graph.node)!=254):
        raise ValueError("Unexpected prefix, weight or output-contract change")
    onnx.checker.check_model(model)
    return model.SerializeToString()


def main(root):
    root=root.resolve()
    if root.is_relative_to(Path.cwd().resolve()):
        raise ValueError("No diagnostic graphs inside checkout")
    if {p.name for p in root.iterdir()}!={"inference.onnx"}:
        raise ValueError("Expected only original detector")
    original=(root/"inference.onnx").read_bytes()
    expected=(
        ("pre.onnx",prefix_graph(original),"5764b08bf05b098ed82d3f9895a51669089f48f904bf50d0b5279130d588d996"),
        ("conditional-tail.onnx",hypothesis_model(),"915ee79c00c194b07a8b0806babd7d7b570f5a627871743ec991d2653181c0f4"),
        ("candidate.onnx",make_full_candidate(original),"929c56a377baf3c1980a6bdcbf6d5ac0beece38cde287e2823543237e830d4f3"),
    )
    for filename,data,sha in expected:
        digest=hashlib.sha256(data).hexdigest()
        if sha is not None and digest!=sha:
            raise ValueError("Pinned diagnostic graph mismatch")
        with (root/filename).open("xb") as f:
            f.write(data)
        print("FULL_DET_DIAGNOSTIC_GRAPH",filename,digest)
    if hashlib.sha256((root/"inference.onnx").read_bytes()).hexdigest()!=MODEL:
        raise ValueError("Original detector changed")


if __name__=="__main__":
    main(Path(sys.argv[1]))
