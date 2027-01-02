"""Offline ORT probe. A successful measurement may report RANGE_REJECTED."""
import hashlib
import platform

import numpy as np
import onnx
import onnxruntime as ort
from onnx import helper

if __package__:
    from .grid_digest import Block, parse_report
else:
    from grid_digest import Block, parse_report

SHAPE = (1, 1, 480, 1088)
SCALE = 8192


def model_bytes():
    def tensor(name):
        return helper.make_tensor_value_info(name, onnx.TensorProto.FLOAT, SHAPE)

    graph = helper.make_graph([helper.make_node("Sigmoid", ["x"], ["y"])],
                              "tail", [tensor("x")], [tensor("y")])
    model = helper.make_model(graph, opset_imports=[helper.make_opsetid("", 14)], ir_version=10)
    onnx.checker.check_model(model)
    return model.SerializeToString()


def measure():
    if ort.__version__ != "1.21.1":
        raise RuntimeError("Expected ORT 1.21.1")
    model = model_bytes()
    digest = hashlib.sha256(model).hexdigest()
    if digest != "cfc0767971d9baf2d04e1afb29950e329510db5b09d52d160bdd9525e0fe0866":
        raise ValueError("Unexpected tail graph")
    options = ort.SessionOptions()
    options.intra_op_num_threads = 4
    session = ort.InferenceSession(model, options, providers=["CPUExecutionProvider"])
    print(platform.system(), platform.machine(), ort.__version__, digest)
    ticks = np.arange(np.prod(SHAPE)) - np.prod(SHAPE) // 2
    blocks = [scan(session, ticks.astype(np.float32) / SCALE, name="coarse")]
    # Consecutive binary32 values on both sides of sigmoid saturation.
    start, stop = np.array([14, 20], dtype=np.float32).view(np.uint32).tolist()
    for index, offset in enumerate(range(start, stop, ticks.size)):
        bits = np.arange(offset, offset + ticks.size, dtype=np.uint32)
        for sign, suffix in ((-1, "n"), (1, "p")):
            blocks.append(scan(session, sign * bits.view(np.float32),
                               min(stop - offset, ticks.size), f"dense{index:02d}{suffix}"))
    for block in parse_report(";".join(b.wire() for b in blocks)):
        print("GRID_DIGEST_V1", block.wire())


def scan(session, x, count=None, name="coarse"):
    reference = 1 / (1 + np.exp(-x.astype(np.float64)))
    baseline = None
    for shift in (0, 0, 1, 7):
        y, = session.run(None, {"x": np.roll(x, shift).reshape(SHAPE)})
        if y.shape != SHAPE or y.dtype != np.float32 or not np.isfinite(y).all():
            raise ValueError("Invalid output")
        y = np.roll(y.ravel(), -shift)
        if baseline is None:
            baseline = y
        elif not np.array_equal(y.view(np.uint32), baseline.view(np.uint32)):
            raise ValueError("Repeat or lane mismatch")
    x, y, reference = x[:count], y[:count], reference[:count]
    neg = y < 0
    high = y > 1
    print(float(x.min()), float(x.max()), "RANGE_REJECTED" if (neg | high).any() else "GRID_IN_RANGE",
          "negative", neg.sum(), "high", high.sum(), "zero", (y == 0).sum(),
          "decreases", (np.diff(y) * np.sign(x[-1] - x[0]) < 0).sum(), "max_abs", abs(y-reference).max())
    for mask in (neg, high):
        if mask.any():
            print("sampled extrema (not continuous)", *map(float, (
                x[mask].min(), x[mask].max(), y[mask].min(), y[mask].max())),
                "reference_inside", ((reference[mask] > 0) & (reference[mask] < 1)).sum())
            if not ((reference[mask] > 0) & (reference[mask] < 1)).all():
                raise ValueError("Out-of-range reference")
    # Valid prefix only; IEEE-754 float32 bits in fixed little-endian order.
    # One range byte per element: 0=in range, 1=negative, 2=above one.
    digest = lambda value: hashlib.sha256(value).hexdigest()
    ranges = neg.astype(np.uint8) + 2 * high.astype(np.uint8)
    return Block(name, y.size, int(neg.sum()), int(high.sum()),
                 digest(x.astype("<f4", copy=False).tobytes()),
                 digest(y.astype("<f4", copy=False).tobytes()), digest(ranges.tobytes()))


if __name__ == "__main__":
    measure()
