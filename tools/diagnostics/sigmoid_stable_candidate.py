"""Synthetic-only stable Sigmoid expression experiment. Never rewrites the detector."""
import hashlib
from itertools import chain
import platform

import numpy as np
import onnx
import onnxruntime as ort
from onnx import helper

from tools.arm_spin.sigmoid_grid import SHAPE, SCALE, model_bytes

N = 522240


def candidate_model():
    tensor = lambda name: helper.make_tensor_value_info(name, onnx.TensorProto.FLOAT, SHAPE)
    one = helper.make_tensor("one", onnx.TensorProto.FLOAT, [], [1.0])
    zero = helper.make_tensor("zero", onnx.TensorProto.FLOAT, [], [0.0])
    nodes = [
        helper.make_node("Abs", ["x"], ["absx"]),
        helper.make_node("Neg", ["absx"], ["minus_abs"]),
        helper.make_node("Exp", ["minus_abs"], ["z"]),
        helper.make_node("Add", ["one","z"], ["den"]),
        helper.make_node("Div", ["one","den"], ["positive"]),
        helper.make_node("Div", ["z","den"], ["negative"]),
        helper.make_node("GreaterOrEqual", ["x","zero"], ["nonnegative"]),
        helper.make_node("Where", ["nonnegative","positive","negative"], ["y"]),
    ]
    graph = helper.make_graph(nodes, "stable_candidate", [tensor("x")], [tensor("y")], [one,zero])
    model = helper.make_model(graph, opset_imports=[helper.make_opsetid("",14)], ir_version=10)
    onnx.checker.check_model(model)
    return model.SerializeToString()


def grids():
    ticks = np.arange(N)-N//2
    yield "coarse", ticks.astype(np.float32)/SCALE, N
    start,stop=np.array([14,20],dtype=np.float32).view(np.uint32).tolist()
    for index,offset in enumerate(range(start,stop,N)):
        bits=np.arange(offset,offset+N,dtype=np.uint32)
        for sign,suffix in ((-1,"n"),(1,"p")):
            yield f"dense{index:02d}{suffix}", sign*bits.view(np.float32), min(stop-offset,N)


def threshold_neighbors(prob):
    """Directed binary32 neighbors of the logit of the actual float32 threshold."""
    center=np.float32(np.log(float(prob)/(1-float(prob))))
    bits=int(np.array(center,dtype=np.float32).view(np.uint32))
    return np.arange(bits-256,bits+257,dtype=np.uint32).view(np.float32)


def directed():
    # Live adapter overrides library defaults .3/.6 to .20/.45;
    # box comparisons here are numerical probes, not actual box means.
    yield "live_pixel020",threshold_neighbors(np.float32(.20))
    yield "live_numeric045",threshold_neighbors(np.float32(.45))
    yield "default_pixel03",threshold_neighbors(np.float32(.3))
    yield "default_numeric06",threshold_neighbors(np.float32(.6))
    yield "extreme",np.array([0.,-0.,np.finfo(np.float32).tiny,-np.finfo(np.float32).tiny,
        np.nextafter(np.float32(0),np.float32(1)),np.nextafter(np.float32(0),np.float32(-1)),
        -1000.,1000.,-100.,100.,-90.,90.,
        -np.finfo(np.float32).max,np.finfo(np.float32).max],dtype=np.float32)


def checked(session,x,count):
    if x.shape!=(N,) or not np.isfinite(x).all() or not 0<count<=N:
        raise ValueError("Invalid synthetic input")
    baseline=None
    for shift in (0,0,1,7):
        y,=session.run(None,{"x":np.roll(x,shift).reshape(SHAPE)})
        if y.shape!=SHAPE or y.dtype!=np.float32 or not np.isfinite(y).all():
            raise ValueError("Invalid output")
        y=np.roll(y.ravel(),-shift)
        if baseline is None:
            baseline=y
        elif not np.array_equal(y.view(np.uint32),baseline.view(np.uint32)):
            raise ValueError("Repeat/lane mismatch")
    return baseline[:count]


def compare_values(x,old,new):
    if not (x.shape==old.shape==new.shape) or any(v.dtype!=np.float32 for v in (x,old,new)):
        raise ValueError("Shape mismatch")
    if not (np.isfinite(x).all() and np.isfinite(old).all() and np.isfinite(new).all()):
        raise ValueError("Nonfinite values")
    z=np.exp(-np.abs(x.astype(np.float64)))
    ref=np.where(x>=0,1/(1+z),z/(1+z))
    old_out=(old<0)|(old>1)
    new_out=(new<0)|(new>1)
    bitdiff=old.view(np.uint32)!=new.view(np.uint32)
    # No parity on downstream box means or coordinates is claimed by these comparisons.
    return dict(n=x.size,base_out=int(old_out.sum()),candidate_out=int(new_out.sum()),
                bit_diff=int(bitdiff.sum()),in_range_bit_diff=int((bitdiff&~old_out).sum()),
                live_mask020_diff=int(((old>np.float32(.20))!=(new>np.float32(.20))).sum()),
                live_numeric045_diff=int(((old>=np.float32(.45))!=(new>=np.float32(.45))).sum()),
                mask03_diff=int(((old>np.float32(.3))!=(new>np.float32(.3))).sum()),
                numeric06_diff=int(((old>=np.float32(.6))!=(new>=np.float32(.6))).sum()),
                old_max_abs=float(np.max(abs(old-ref))),new_max_abs=float(np.max(abs(new-ref))))


def measure():
    if ort.__version__!="1.21.1":
        raise RuntimeError("Expected ORT 1.21.1")
    options=ort.SessionOptions()
    options.intra_op_num_threads=4
    original=model_bytes()
    original_sha=hashlib.sha256(original).hexdigest()
    if original_sha!="cfc0767971d9baf2d04e1afb29950e329510db5b09d52d160bdd9525e0fe0866":
        raise ValueError("Unexpected original tail graph")
    candidate=candidate_model()
    print("STABLE_GRAPH_ONLY",platform.machine(),ort.__version__,original_sha,
          hashlib.sha256(candidate).hexdigest(),flush=True)
    old=ort.InferenceSession(original,options,providers=["CPUExecutionProvider"])
    new=ort.InferenceSession(candidate,options,providers=["CPUExecutionProvider"])
    sums={}
    for name,x,count in chain(grids(), ((name,np.resize(v,N),v.size) for name,v in directed())):
        result=compare_values(x[:count],checked(old,x,count),checked(new,x,count))
        print("STABLE_CANDIDATE_ONLY",name,result,flush=True)
        sums[name]=result
    total=lambda key:sum(v[key] for v in sums.values())
    print("NO_DEPLOYMENT", "samples",total("n"),"base_out",total("base_out"),
          "candidate_out",total("candidate_out"),"bit_differences",total("bit_diff"),
          "in_range_bit_differences",total("in_range_bit_diff"),
          "threshold_differences",sum(total(k) for k in ("live_mask020_diff","live_numeric045_diff","mask03_diff","numeric06_diff")),
          "STRICT_PARITY_REJECTED" if total("bit_diff") or total("base_out") or total("candidate_out")
          else "SYNTHETIC_PARITY_ONLY",flush=True)


if __name__ == "__main__":
    measure()
