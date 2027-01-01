"""Round badge replay on pinned 9-window purchase archive, same recording.
The view state is manually annotated; OCR results are never execution evidence.
"""
import hashlib
import re
import sys
from collections import Counter
from pathlib import Path
from zipfile import ZipFile
import numpy as np
import onnxruntime as ort
import yaml
from score_shop_ocr import recognize, scaled_image

SHA = "097fbbea4f3e8b73872258caacfded5fba4c038f1507e49f51bb12e420931edc"
CASES = [
    ("t0397","2-5",(1,5,9),(13,)),
    ("t0558","2-7",(1,5,9),(13,)),
    ("t0598","3-1",(5,9,13),(1,)),
    ("t0983","3-7",(1,5,9,13),()),
    ("t0987","3-7",(1,5,9,13),()),
    ("t1207","4-3",(1,5,9,13),()),
    ("t1310","4-5",(5,9),(1,13)),
    ("t1346","4-5",(5,9,13),(1,)),
    ("t1706","5-5",(1,5,9,13),()),
]
BOXES = {"nominal":(574,3,619,27), "wide":(570,1,625,29)}

def canonical(text,confidence):
    if not .90 <= confidence <= 1.0:
        return None
    if not re.fullmatch(r"[1-9]\s*[-－.]\s*[1-7]",text.strip()):
        return None
    return "".join(text.split()).replace("－","-").replace(".","-")

def crop(im,box):
    h,w=im.shape[:2]
    l,t,r,b=box
    return np.ascontiguousarray(im[t*h//720:(b*h+719)//720,
        l*w//1600:(r*w+1599)//1600,::-1])

def main(path):
    if hashlib.sha256(path.read_bytes()).hexdigest()!=SHA:
        raise SystemExit("Expected pinned native purchase archive")
    rec=Path("app/src/main/assets/models/rec")
    alphabet=yaml.safe_load((rec/"inference.yml").read_text(encoding="utf8"))["PostProcess"]["character_dict"]
    if alphabet[-1]!=" ": alphabet.append(" ")
    opts=ort.SessionOptions();opts.intra_op_num_threads=2
    sess=ort.InferenceSession(str(rec/"inference.onnx"),opts,providers=["CPUExecutionProvider"])
    with ZipFile(path) as z:
        for width in (1600,1280,640):
            stats={(k,v):Counter() for k in BOXES for v in ("open","closed")}
            for folder,label,opened,closed in CASES:
                for state,frames in [("open",opened),("closed",closed)]:
                    for n in frames:
                        im=scaled_image(z,folder,n,width)
                        for method,box in BOXES.items():
                            d=stats[method,state]
                            value=canonical(*recognize(sess,alphabet,crop(im,box)))
                            d["count"]+=1
                            d["agree" if value==label else "unknown" if value is None else "wrong"]+=1
            for key,counts in stats.items():
                print("ROUND_LOCAL",width,*key,dict(counts))
                assert counts["count"] == (30 if key[1]=="open" else 6)
if __name__=="__main__":
    main(Path(sys.argv[1]))
