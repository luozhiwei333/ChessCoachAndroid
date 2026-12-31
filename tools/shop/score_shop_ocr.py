"""PP-OCRv6 single-line replay on visually marked shop labels and displayed prices.
Pinned user recording archive; no crop images, raw OCR text or assets exported.
Coordinates are offline annotations, never device calibration or gesture targets.
"""
import hashlib
import json
import math
import sys
from collections import Counter
from pathlib import Path
from zipfile import ZipFile

import numpy as np
import onnxruntime as ort
import yaml
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "hud"))
from score_ocr import recognize

ARCHIVE = "8769df76f4a409942950391451275853adaa4444b1a67375d5a1627e447cdf5c"
B = "18m23-18m30"
L = "29m38-29m44"
# Each expected tuple is (visible Chinese label, displayed price), NOT inferred
# from the champion catalog. None denotes an unlabelled dark shop panel.
FULL = (("贾克斯",2),("奇亚娜",2),("佛耶戈",3),("巴德",3),("阿萝拉",4))
LATE = (("卡尔萨斯",2),("赛娜",3),None,None,None)
CASES = [
    (B,1,"partial",(("妮蔻",1),("拉克丝",2),("阿木木",3),None,("阿狸",4))),
    (B,2,"full",FULL),(B,3,"full",FULL),(B,4,"full",FULL),
    (L,1,"partial",LATE),(L,2,"partial",LATE),(L,3,"partial",LATE),
    (B,6,"closed",(None,)*5),(L,4,"closed",(None,)*5)
]

def scaled_image(z,folder,i,width):
    with z.open(f"{folder}/frame-{i:02}.jpg") as stream, Image.open(stream) as img:
        if img.size!=(1600,720): raise ValueError("Unexpected native dimensions")
        src=np.asarray(img.convert("RGB"))
    h=width*9//20
    scale=np.float32(1600/width)
    ys=(np.arange(h,dtype=np.float32)*scale).astype(int)
    xs=(np.arange(width,dtype=np.float32)*scale).astype(int)
    return src[ys[:,None],xs]

def crop(im,width,slot,field):
    # Native coordinates marked on actual 1600x720 screenshots. Name left of
    # price, 257px slot pitch. Use floor/ceil to retain full text downscaled.
    dx=257*slot
    x0,x1=(284+dx,435+dx) if field=="name" else (492+dx,519+dx)
    s=width/1600
    rgb=im[math.floor(288*s):math.ceil(332*s),math.floor(x0*s):math.ceil(x1*s)]
    if rgb.size==0: raise ValueError("Empty annotated crop")
    return np.ascontiguousarray(rgb[:,:,::-1])

def main(archive):
    if hashlib.sha256(archive.read_bytes()).hexdigest()!=ARCHIVE:
        raise SystemExit("Expected pinned 18164487414 archive")
    rec=Path("app/src/main/assets/models/rec")
    alphabet=yaml.safe_load((rec/"inference.yml").read_text(encoding="utf-8"))["PostProcess"]["character_dict"]
    if alphabet[-1]!=" ": alphabet.append(" ")
    opts=ort.SessionOptions();opts.intra_op_num_threads=2
    session=ort.InferenceSession(str(rec/"inference.onnx"),opts,providers=["CPUExecutionProvider"])
    catalog=json.loads(Path("app/src/main/assets/s19_champions_zh_cn.json").read_text(encoding="utf-8"))
    costs={item["name"]:item["cost"] for item in catalog["data"]}
    mismatch=sum(costs.get(label[0])!=label[1] for _,_,_,slots in CASES for label in slots if label)
    print("CATALOG_VS_VISIBLE_PRICE mismatch",mismatch)
    if mismatch: raise RuntimeError("Visible label/price disagreement requires review")
    with ZipFile(archive) as z:
        for width in (1600,1280,640):
            observations=[]
            for folder,i,kind,slots in CASES:
                im=scaled_image(z,folder,i,width)
                for k,label in enumerate(slots):
                    n,nc=recognize(session,alphabet,crop(im,width,k,"name"))
                    p,pc=recognize(session,alphabet,crop(im,width,k,"price"))
                    observations.append((kind,label,n,nc,p,pc))
            for threshold in (.85,.90):
                stats={field:Counter() for field in ("name","price","joint")}
                unknown={kind:Counter() for kind in ("partial","closed")}
                # Score the same inference outputs twice; do not run the model twice.
                for kind,label,n,nc,p,pc in observations:
                    n_ok=threshold<=nc<=1.0
                    p_ok=threshold<=pc<=1.0
                    if label is None:
                        counts=unknown[kind];counts["slots"]+=1
                        counts["known_name_high_conf"]+=int(n_ok and n in costs)
                        counts["digit_high_conf"]+=int(p_ok and p in "1234567" and len(p)==1)
                        counts["joint_candidate"]+=int(n_ok and p_ok and n in costs and str(costs[n])==p)
                        continue
                    for field,value,conf_ok,expected in [
                        ("name",n,n_ok,label[0]),("price",p,p_ok,str(label[1]))]:
                        stats[field]["labelled"]+=1
                        stats[field]["agree" if conf_ok and value==expected else
                            "disagree" if conf_ok else "uncertain"]+=1
                    stats["joint"]["labelled"]+=1
                    stats["joint"]["agree"]+=int(n_ok and p_ok and n==label[0] and p==str(label[1]))
                print("SHOP_ROI",width,threshold,{k:dict(v) for k,v in stats.items()})
                print("SHOP_NO_LABEL",width,threshold,{k:dict(v) for k,v in unknown.items()})
                if stats["joint"]["labelled"]!=25 or unknown["partial"]["slots"]!=10 or unknown["closed"]["slots"]!=10:
                    raise RuntimeError("Incomplete annotated coverage")
if __name__=="__main__":
    main(Path(sys.argv[1]))
