"""Replay three frozen JPEGs with Linux approximate preprocessing, no runtime or output images."""
from hashlib import sha256
import io
from pathlib import Path
import sys
from zipfile import ZipFile

import cv2
import numpy as np
import onnx
import onnxruntime as ort
from PIL import Image

from tools.diagnostics.sigmoid_invalid_only_hypothesis import hypothesis_model, paired_output, measure_block
from tools.arm_spin.sigmoid_grid import SHAPE

# Same three explicitly frozen members as full-ocr-android-probe/frames.json.
ARCHIVE=(40706318,"097fbbea4f3e8b73872258caacfded5fba4c038f1507e49f51bb12e420931edc")
MODEL="d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e"
FRAMES=(
    ("t0397/frame-05.jpg",260667,"cf7f210b66df3aefcea43731483d861d9fc71b9a20a9636871c82ed80902a0a2"),
    ("t0983/frame-05.jpg",273642,"e1424a305c834face8ac711b3d8e16855a31ececc746fefe807aa7405cbdab82"),
    ("t0397/frame-13.jpg",280187,"bc3f1da52093ada0d074ed7beb2f5390b51689295021efd0a4cebb537e6586c2"),
)


def prefix_graph(raw):
    if sha256(raw).hexdigest()!=MODEL:
        raise ValueError("Unexpected detector bytes")
    model=onnx.load_from_string(raw)
    graph=model.graph
    if len(graph.node)!=242 or len(graph.output)!=1:
        raise ValueError("Unexpected detector graph")
    tail=graph.node[-1]
    if (tail.op_type!="Sigmoid" or tail.domain or tail.attribute or
            list(tail.input)!=["Add.221"] or list(tail.output)!=["fetch_name_0"] or
            graph.output[0].name!="fetch_name_0"):
        raise ValueError("Unexpected detector tail")
    graph.output[0].name="Add.221"
    del graph.node[-1]
    onnx.checker.check_model(model)
    return model.SerializeToString()


def preprocess(data):
    # Approximation of current 1280x576 CaptureRgba sampling and BGR OpenCV detector preprocess.
    # Pillow JPEG decode, Linux OpenCV and NumPy normalization need not equal Android bitwise.
    with Image.open(io.BytesIO(data)) as src:
        if src.size!=(1600,720) or src.format!="JPEG":
            raise ValueError("Unexpected frozen image")
        rgb=np.asarray(src.convert("RGB"))
    scale=np.float32(1600/1280)
    ys=(np.arange(576,dtype=np.float32)*scale).astype(int)
    xs=(np.arange(1280,dtype=np.float32)*scale).astype(int)
    bgr=np.ascontiguousarray(rgb[ys[:,None],xs][:,:,::-1])
    image=cv2.resize(bgr,(1088,480),interpolation=cv2.INTER_LINEAR).astype(np.float32)
    image*=np.float32(1/255)
    image-=np.array([.485,.456,.406],dtype=np.float32)
    image/=np.array([.229,.224,.225],dtype=np.float32)
    return np.ascontiguousarray(image.transpose(2,0,1)[None])


def run_twice(session,x):
    input_name=session.get_inputs()[0].name
    result=None
    for _ in range(2):
        y,=session.run(None,{input_name:x})
        if y.shape!=SHAPE or y.dtype!=np.float32 or not np.isfinite(y).all():
            raise ValueError("Invalid native detector/prefix output")
        y=y.ravel()
        if result is not None and not np.array_equal(result.view(np.uint32),y.view(np.uint32)):
            raise ValueError("Repeat mismatch")
        result=y
    return result


def main(archive,model_path):
    if ort.__version__!="1.21.1":
        raise RuntimeError("Unexpected runtime")
    if archive.stat().st_size!=ARCHIVE[0] or sha256(archive.read_bytes()).hexdigest()!=ARCHIVE[1]:
        raise ValueError("Unexpected frozen archive")
    data=model_path.read_bytes()
    prefix=prefix_graph(data)
    opts=ort.SessionOptions()
    opts.intra_op_num_threads=4
    old=ort.InferenceSession(data,opts,providers=["CPUExecutionProvider"])
    pre=ort.InferenceSession(prefix,opts,providers=["CPUExecutionProvider"])
    dual=ort.InferenceSession(hypothesis_model(),opts,providers=["CPUExecutionProvider"])
    with ZipFile(archive) as z:
        if len(set(z.namelist()))!=len(z.namelist()):
            raise ValueError("Duplicate archive entries")
        for i,(name,size,sha) in enumerate(FRAMES):
            raw=z.read(name)
            if len(raw)!=size or sha256(raw).hexdigest()!=sha:
                raise ValueError("Wrong frozen JPEG member")
            x=preprocess(raw)
            full=run_twice(old,x)
            logits=run_twice(pre,x)
            base,new=paired_output(dual,logits,logits.size)
            result=measure_block(logits,full,base,new)
            # Full-versus-split parity is not assumed to survive a graph change.
            verdict=("FULL_SPLIT_MISMATCH" if result["dual_base_bit_diff"] else
                "HYPOTHESIS_REJECTED" if result["in_range_bit_diff"] or result["candidate_out"] or result["old_invalid_unchanged"]
                else "REPLAY_CONDITIONAL_PARITY_ONLY")
            print("RECORDED_DET_DIAGNOSTIC",i,verdict,result,flush=True)
    print("NO_DEPLOYMENT", "Linux approximate preprocessing; no OCR boxes, text, timing or Android claims")


if __name__=="__main__":
    main(*map(Path,sys.argv[1:3]))
