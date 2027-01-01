#!/usr/bin/env python3
"""Generate tiny deterministic ONNX files for offline ORT-Java bridge tests.

No model assets, recordings or user data; the fixtures are synthetic and saved
only to a caller-selected transient directory. Never imported by Android.
"""
import argparse
from pathlib import Path

import numpy as np
import onnx
from onnx import TensorProto, helper, numpy_helper

INDEX = "cc_ctc_first_argmax"
PROBABILITY = "cc_ctc_max_probability"
FINITE = "cc_ctc_all_finite"


def checked_model(name, nodes, inputs, outputs, initializers=()):
    graph = helper.make_graph(nodes, name, inputs, outputs, initializer=list(initializers))
    model = helper.make_model(graph, opset_imports=[helper.make_opsetid("", 11)], ir_version=8)
    onnx.checker.check_model(model)
    return model


def valid_graph():
    # Reversed output order is intentional: the reader must use exact names.
    nodes = [
        helper.make_node("ArgMax", ["dense"], [INDEX], axis=2, keepdims=0),
        helper.make_node("ReduceMax", ["dense"], [PROBABILITY], axes=[2], keepdims=0),
        helper.make_node("IsNaN", ["dense"], ["nan"]),
        helper.make_node("IsInf", ["dense"], ["inf"]),
        helper.make_node("Or", ["nan", "inf"], ["bad"]),
        helper.make_node("Cast", ["bad"], ["bad_i64"], to=TensorProto.INT64),
        helper.make_node("ReduceMax", ["bad_i64"], ["any_bad"], axes=[0, 1, 2], keepdims=0),
        helper.make_node("Sub", ["one", "any_bad"], ["all_finite"]),
        helper.make_node("Unsqueeze", ["all_finite"], [FINITE], axes=[0]),
    ]
    inputs = [helper.make_tensor_value_info("dense", TensorProto.FLOAT, [2, 5, 5])]
    outputs = [
        helper.make_tensor_value_info(FINITE, TensorProto.INT64, [1]),
        helper.make_tensor_value_info(PROBABILITY, TensorProto.FLOAT, [2, 5]),
        helper.make_tensor_value_info(INDEX, TensorProto.INT64, [2, 5]),
    ]
    return checked_model("compact_dynamic_fixture", nodes, inputs, outputs,
                         [numpy_helper.from_array(np.array(1, dtype=np.int64), "one")])


def constant_graph(name, arrays):
    nodes, outputs = [], []
    for output, array in arrays.items():
        # numpy_helper preserves the numeric type, shape (including scalar), and bits.
        tensor = numpy_helper.from_array(array)
        nodes.append(helper.make_node("Constant", [], [output], value=tensor))
        outputs.append(helper.make_tensor_value_info(output, tensor.data_type, list(array.shape)))
    return checked_model(name, nodes, [], outputs)


def fixtures():
    index = np.array([[1, 1, 0, 1, 2], [0, 3, 3, 4, 0]], dtype=np.int64)
    prob = np.array([[.9, .85, 1, .85, .9], [.85, .85, .9, .9, 1]], dtype=np.float32)
    finite = np.array([1], dtype=np.int64)
    baseline = {FINITE: finite, PROBABILITY: prob, INDEX: index}

    def override(**updates):
        return {**baseline, **updates}

    def replace_at(array, row, col, value):
        copy = array.copy()
        copy[row, col] = value
        return copy

    cases = {
        "missing": {FINITE: finite, PROBABILITY: prob},
        "unknown_name": {FINITE: finite, PROBABILITY: prob, "unexpected_index": index},
        "extra": {**baseline, "unexpected": np.array([1], dtype=np.int64)},
        "index_int32": override(**{INDEX: index.astype(np.int32)}),
        "prob_float64": override(**{PROBABILITY: prob.astype(np.float64)}),
        "prob_float16": override(**{PROBABILITY: prob.astype(np.float16)}),
        "flag_float32": override(**{FINITE: finite.astype(np.float32)}),
        "index_rank1": override(**{INDEX: index.reshape(10)}),
        "prob_rank3": override(**{PROBABILITY: prob.reshape(2, 5, 1)}),
        "steps_disagree": override(**{PROBABILITY: prob[:, :4].copy()}),
        "batch_disagree": override(**{INDEX: index[:1].copy(), PROBABILITY: prob[:1].copy()}),
        "steps_exceed_cap": override(**{
            INDEX: np.zeros((2, 3201), dtype=np.int64),
            PROBABILITY: np.zeros((2, 3201), dtype=np.float32),
        }),
        "flag_scalar": override(**{FINITE: np.array(1, dtype=np.int64)}),
        "flag_long": override(**{FINITE: np.array([1, 1], dtype=np.int64)}),
        "flag_zero": override(**{FINITE: np.array([0], dtype=np.int64)}),
        "flag_two": override(**{FINITE: np.array([2], dtype=np.int64)}),
        "flag_negative": override(**{FINITE: np.array([-1], dtype=np.int64)}),
        "negative_index": override(**{INDEX: replace_at(index, 1, 4, -1)}),
        "out_of_class": override(**{INDEX: replace_at(index, 1, 4, 5)}),
        "long_index": override(**{INDEX: replace_at(index, 1, 4, np.iinfo(np.int64).max)}),
        "prob_nan_blank": override(**{PROBABILITY: replace_at(prob, 1, 4, np.nan)}),
        "prob_inf": override(**{PROBABILITY: replace_at(prob, 1, 4, np.inf)}),
        "prob_neg_inf": override(**{PROBABILITY: replace_at(prob, 1, 4, -np.inf)}),
        "prob_negative": override(**{PROBABILITY: replace_at(prob, 1, 4, -.01)}),
        "prob_above_one": override(**{PROBABILITY: replace_at(prob, 1, 4, 1.01)}),
    }
    sequence_nodes = [
        helper.make_node("Constant", [], ["raw_index"], value=numpy_helper.from_array(index)),
        helper.make_node("SequenceConstruct", ["raw_index"], [INDEX]),
        helper.make_node("Constant", [], [PROBABILITY], value=numpy_helper.from_array(prob)),
        helper.make_node("Constant", [], [FINITE], value=numpy_helper.from_array(finite)),
    ]
    sequence_outputs = [
        helper.make_tensor_value_info(FINITE, TensorProto.INT64, [1]),
        helper.make_tensor_value_info(PROBABILITY, TensorProto.FLOAT, [2, 5]),
        helper.make_tensor_sequence_value_info(INDEX, TensorProto.INT64, [2, 5]),
    ]
    return {
        "valid": valid_graph(),
        "index_sequence": checked_model("index_sequence", sequence_nodes, [], sequence_outputs),
        **{name: constant_graph(name, arrays) for name, arrays in cases.items()},
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("output_dir", type=Path)
    args = parser.parse_args()
    args.output_dir.mkdir(parents=True, exist_ok=True)
    models = fixtures()
    for name, model in models.items():
        onnx.save(model, args.output_dir / (name + ".onnx"))
    print("COMPACT_ORT_FIXTURES generated", len(models))


if __name__ == "__main__":
    main()
