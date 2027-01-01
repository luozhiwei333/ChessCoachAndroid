#!/usr/bin/env python3
"""Stream exact pinned real recognizer output to Kotlin parity harness.
No probabilities, OCR strings, frames or tensors written to disk or stdout.
"""
import argparse
import hashlib
import struct
import subprocess
from pathlib import Path
from zipfile import ZipFile

import numpy as np
import onnxruntime as ort
import yaml
from score_full_frame_compact_ctc import MODEL_SHA, batches
from score_full_frame_roi import SHA, CASES, detect
from score_shop_ocr import scaled_image


def main(path, java_classpath):
    if hashlib.sha256(path.read_bytes()).hexdigest() != SHA:
        raise ValueError("Pinned archive required")
    models = Path("app/src/main/assets/models")
    for name,digest in MODEL_SHA.items():
        if hashlib.sha256((models/name).read_bytes()).hexdigest()!=digest:
            raise ValueError("Pinned model/config required")
    alpha = yaml.safe_load((models/"rec/inference.yml").read_text(encoding="utf8"))["PostProcess"]["character_dict"]
    if alpha[-1] != " ":
        alpha.append(" ")
    if len(alpha) != 18709:
        raise ValueError("Pinned dictionary size required")
    opts=ort.SessionOptions()
    opts.intra_op_num_threads=2
    det=ort.InferenceSession(str(models/"det/inference.onnx"),opts,providers=["CPUExecutionProvider"])
    rec=ort.InferenceSession(str(models/"rec/inference.onnx"),opts,providers=["CPUExecutionProvider"])
    counts={}
    proc=subprocess.Popen(["java","-Xms128m","-Xmx512m","-cp",java_classpath,
        "com.paddle.ocr.postprocess.ReplayFusedCtcKt","--stream"],stdin=subprocess.PIPE)
    try:
        out=proc.stdin
        assert out is not None
        out.write(struct.pack(">I",len(alpha)))
        for char in alpha:
            raw=char.encode("utf8")
            if len(raw)>1024:
                raise ValueError("Dictionary entry too large")
            out.write(struct.pack(">I",len(raw)))
            out.write(raw)
        with ZipFile(path) as z:
            for width in (1280,1600):
                frames=lines=groups=steps=0
                for folder,n,*_ in CASES:
                    bgr=scaled_image(z,folder,n,width)[:,:,::-1].copy()
                    boxes=detect(det,bgr)
                    count=0
                    for group,feed in batches(bgr,boxes):
                        dense,=rec.run(None,{rec.get_inputs()[0].name:feed})
                        if dense.dtype!=np.float32 or dense.ndim!=3 or dense.shape[0]!=len(group) or dense.shape[2]!=18710 or not np.isfinite(dense).all():
                            raise ValueError("Unexpected dense model output")
                        b,t,c=dense.shape
                        out.write(struct.pack(">IIII",width,b,t,c))
                        # Stable network-order representation preserves all FP32 raw bits.
                        out.write(dense.astype(">f4",copy=False).tobytes(order="C"))
                        count+=b
                        groups+=1
                        steps+=b*t
                    if count!=len(boxes):
                        raise ValueError("Did not preserve every real detection")
                    frames+=1
                    lines+=count
                counts[width]=(frames,groups,lines,steps)
        out.write(struct.pack(">I",0))
        out.close()
        if proc.wait()!=0:
            raise RuntimeError("Kotlin parity replay failed")
        print("FUSED_CTC_REAL_SOURCE_COUNTS",counts,flush=True)
    finally:
        if proc.poll() is None:
            proc.terminate()
            proc.wait()


if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("archive",type=Path)
    p.add_argument("--java-classpath",required=True)
    a=p.parse_args()
    main(a.archive,a.java_classpath)
