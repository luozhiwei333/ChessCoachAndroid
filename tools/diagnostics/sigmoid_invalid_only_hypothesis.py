"""Independent synthetic hypothesis; never correct or accept original production outputs."""
import hashlib
from itertools import chain
import platform

import numpy as np
import onnx
import onnxruntime as ort
from onnx import helper

from tools.arm_spin.sigmoid_grid import SHAPE, model_bytes
from tools.diagnostics.sigmoid_stable_candidate import (
    N, candidate_model, grids, directed, checked, compare_values)


def hypothesis_model():
    model=onnx.load_from_string(candidate_model())
    graph=model.graph
    tensor=lambda name:helper.make_tensor_value_info(name,onnx.TensorProto.FLOAT,SHAPE)
    graph.node.extend([
        helper.make_node("Sigmoid",["x"],["baseline"]),
        helper.make_node("Less",["baseline","zero"],["below"]),
        helper.make_node("Greater",["baseline","one"],["above"]),
        helper.make_node("Or",["below","above"],["outside"]),
        helper.make_node("Where",["outside","y","baseline"],["hypothesis"]),
    ])
    # Preserve baseline output so that original-path parity can be measured separately.
    del graph.output[:]
    graph.output.extend([tensor("baseline"),tensor("hypothesis")])
    graph.name="invalid_only_hypothesis"
    onnx.checker.check_model(model)
    return model.SerializeToString()


def paired_output(session,x,count):
    if x.shape!=(N,) or x.dtype!=np.float32 or not np.isfinite(x).all() or not 0<count<=N:
        raise ValueError("Invalid synthetic input")
    baseline=None
    for shift in (0,0,1,7):
        outputs=session.run(["baseline","hypothesis"],{"x":np.roll(x,shift).reshape(SHAPE)})
        if len(outputs)!=2 or any(y.shape!=SHAPE or y.dtype!=np.float32 or not np.isfinite(y).all()
                                  for y in outputs):
            raise ValueError("Invalid dual output, still rejected")
        pair=tuple(np.roll(y.ravel(),-shift) for y in outputs)
        if baseline is None:
            baseline=pair
        elif any(not np.array_equal(a.view(np.uint32),b.view(np.uint32)) for a,b in zip(pair,baseline)):
            raise ValueError("Dual output repeat/lane mismatch")
    return tuple(y[:count] for y in baseline)


def measure_block(x,original,dual_base,candidate):
    if not(x.shape==original.shape==dual_base.shape==candidate.shape) or any(
            v.dtype!=np.float32 for v in (x,original,dual_base,candidate)):
        raise ValueError("Shape or type mismatch")
    if not all(np.isfinite(v).all() for v in (x,original,dual_base,candidate)):
        raise ValueError("Nonfinite original or candidate")
    result=compare_values(x,original,candidate)
    base_diff=int((original.view(np.uint32)!=dual_base.view(np.uint32)).sum())
    result["dual_base_bit_diff"]=base_diff
    bad=(original<0)|(original>1)
    result["old_invalid_unchanged"]=int((bad&(candidate.view(np.uint32)==original.view(np.uint32))).sum())
    # Original invalids remain invalid evidence; candidate never reclassifies original acceptance.
    return result


def measure():
    if ort.__version__!="1.21.1":
        raise RuntimeError("Expected ORT 1.21.1")
    original=model_bytes()
    if hashlib.sha256(original).hexdigest()!="cfc0767971d9baf2d04e1afb29950e329510db5b09d52d160bdd9525e0fe0866":
        raise ValueError("Wrong original tail graph")
    hypothesis=hypothesis_model()
    print("INVALID_ONLY_GRAPH",platform.machine(),ort.__version__,
          hashlib.sha256(hypothesis).hexdigest(),flush=True)
    opts=ort.SessionOptions()
    opts.intra_op_num_threads=4
    old=ort.InferenceSession(original,opts,providers=["CPUExecutionProvider"])
    dual=ort.InferenceSession(hypothesis,opts,providers=["CPUExecutionProvider"])
    stats=[]
    for name,x,count in chain(grids(),((name,np.resize(v,N),v.size) for name,v in directed())):
        base=checked(old,x,count)
        saved,new=paired_output(dual,x,count)
        result=measure_block(x[:count],base,saved,new)
        stats.append(result)
        print("INVALID_ONLY_HYPOTHESIS",name,result,flush=True)
    total=lambda key:sum(v[key] for v in stats)
    fails=total("dual_base_bit_diff")+total("in_range_bit_diff")+total("candidate_out")+total("old_invalid_unchanged")
    print("NO_DEPLOYMENT","samples",total("n"),"original_out",total("base_out"),
          "candidate_out",total("candidate_out"),"dual_base_bit_diff",total("dual_base_bit_diff"),
          "in_range_bit_diff",total("in_range_bit_diff"),"old_invalid_unchanged",total("old_invalid_unchanged"),
          "threshold_differences",sum(total(k) for k in ("live_mask020_diff","live_numeric045_diff","mask03_diff","numeric06_diff")),
          "HYPOTHESIS_REJECTED" if fails else "SYNTHETIC_CONDITIONAL_PARITY_ONLY",
          "ORIGINAL_RANGE_REJECTED" if total("base_out") else "ORIGINAL_SYNTHETIC_IN_RANGE",flush=True)


if __name__=="__main__":
    measure()
