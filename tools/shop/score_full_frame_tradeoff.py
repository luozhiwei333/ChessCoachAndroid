"""Offline lower detector resolutions and longer equal-width lookahead.
Retain original source crops and thresholds; never deploy on these results alone.
"""
import hashlib, sys, time, json
from collections import Counter
from pathlib import Path
from zipfile import ZipFile
import numpy as np
import onnxruntime as ort
import yaml
from score_full_frame_roi import SHA, CASES, detect, recognize, eval_labels
from score_shop_ocr import scaled_image

def keyed(lines):
    # preserve OCR association to each exact detected quad independent of group order
    return sorted((tuple(box.flatten()),txt,float(conf)) for box,txt,conf in lines)

def compare(a,b,stats):
    x,y=keyed(a),keyed(b)
    stats["compare_lines"]+=len(x)
    if len(x)!=len(y):
        stats["count_mismatch"]+=1
        return
    for (box,text,c),(box2,text2,c2) in zip(x,y):
        stats["box_mismatch"]+=int(box!=box2)
        stats["text_mismatch"]+=int(text!=text2)
        stats["max_conf_delta_ppm"]=max(stats["max_conf_delta_ppm"],round(abs(c-c2)*1e6,3))
        for t in (.85,.90):
            stats[f"gate_{t}_crossings"]+=int((t<=c<=1)!=(t<=c2<=1))

def main(path):
    if hashlib.sha256(path.read_bytes()).hexdigest()!=SHA:raise SystemExit("Pinned archive required")
    models=Path("app/src/main/assets/models")
    alpha=yaml.safe_load((models/"rec/inference.yml").read_text(encoding="utf8"))["PostProcess"]["character_dict"]
    if alpha[-1]!=" ":alpha.append(" ")
    known={i["name"] for i in json.loads(Path("app/src/main/assets/s19_champions_zh_cn.json").read_text(encoding="utf8"))["data"]}
    opts=ort.SessionOptions();opts.intra_op_num_threads=4
    det=ort.InferenceSession(str(models/"det/inference.onnx"),opts,providers=["CPUExecutionProvider"])
    rec=ort.InferenceSession(str(models/"rec/inference.onnx"),opts,providers=["CPUExecutionProvider"])
    with ZipFile(path) as z:
        for width in (1280,1600):
            variants={v:Counter() for v in ("1088_l8","1088_l16","1088_l32","960_l8","896_l8","800_l8")}
            first=scaled_image(z,CASES[0][0],CASES[0][1],width)[:,:,::-1].copy()
            for limit in (1088,960,896,800):
                warm=detect(det,first,limit)
                recognize(rec,alpha,first,warm)
            for f,n,stage,gold,labels in CASES:
                bgr=scaled_image(z,f,n,width)[:,:,::-1].copy()
                h,w=bgr.shape[:2];base=None
                for limit in (1088,960,896,800):
                    start=time.perf_counter();boxes=detect(det,bgr,limit);det_ms=(time.perf_counter()-start)*1000
                    for look in ((8,16,32) if limit==1088 else (8,)):
                        name=f"{limit}_l{look}";stats=variants[name]
                        start=time.perf_counter();lines,batches=recognize(rec,alpha,bgr,boxes,look);rec_ms=(time.perf_counter()-start)*1000
                        stats["frames"]+=1;stats["boxes"]+=len(boxes);stats["det_ms"]+=round(det_ms);stats["rec_ms"]+=round(rec_ms)
                        for size,count in batches.items():stats[f"batches_{size}"]+=count
                        eval_labels(lines,w,h,stage,gold,labels,stats,known)
                        if limit==1088 and look==8:base=lines
                        elif limit==1088:compare(base,lines,stats)
            for name,stats in variants.items():
                print("FULL_OCR_TRADEOFF",width,name,dict(stats))
                assert stats["frames"]==len(CASES) and stats["shop_name_total"]==11
if __name__=="__main__":main(Path(sys.argv[1]))
