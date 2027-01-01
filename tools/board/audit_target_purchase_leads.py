"""Verify native target-candidate artifact and reproduce limited OCR/bar evidence.

Visual identity review is manual, not inferred here. No image output, reference
admission, action, positive purchase verdict or live runtime use.
"""
import hashlib
import io
import json
import math
from pathlib import Path
import sys
from zipfile import ZipFile

import numpy as np
import onnxruntime as ort
from PIL import Image
import yaml

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"shop"))
from score_shop_ocr import scaled_image,crop
from score_ocr import recognize
from replay_unit_bars import probe,segmented_score
from triage_target_purchase_candidates import REC_HASH,ALPH_HASH,integer

ARCHIVE="7a381925955b2498ccd94ffa7e41d62dd6cbc9cf2c627ccdbb1c4cdc2e8220ff"
SOURCE="a8b1bbccc009645feb87d8008ad8e34e2e36fd4c72cf3b48a28a71bb48b3479b"
SPECS=(("t1194",1194,1193.5,24,3,(8,15,16,17,18,19,20)),
       ("t1057",1057,1056.5,20,2,(10,11,12,13,14,15,16,20)))


def sha(b):
    return hashlib.sha256(b).hexdigest()


def verify(z):
    if z.testzip() is not None:
        raise ValueError("Damaged archive")
    m=json.loads(z.read("frame-index.json"))
    if (m.get("schemaVersion")!=1 or m.get("sourceSha256")!=SOURCE or
            m.get("sourceSize")!=1951853732 or m.get("sampleHz")!=8):
        raise ValueError("Wrong source metadata")
    expected={}
    for f,sec,start,count,_,_ in SPECS:
        for n in range(1,count+1):
            expected[f"{f}/frame-{n:02}.jpg"]=(sec,start+(n-1)/8)
    rows=m.get("frames",[])
    if (len(rows)!=len(expected) or len(m.get("windows",[]))!=len(SPECS) or
            {r["file"] for r in rows}!=set(expected)):
        raise ValueError("Wrong frame manifest")
    for row in rows:
        key=row["file"];sec,t=expected[key]
        b=z.read(key)
        if row["candidate_before_second"]!=sec or row["approx_source_second"]!=t or sha(b)!=row["sha256"]:
            raise ValueError("Unexpected frame time or hash")
        with Image.open(io.BytesIO(b)) as im:
            if im.size!=(1600,720):
                raise ValueError("Unexpected frame dimensions")
            im.load()
    return m


def run(archive,rec):
    if sha(archive.read_bytes())!=ARCHIVE:
        raise ValueError("Wrong native candidate artifact")
    model=rec/"inference.onnx";alphabet=rec/"inference.yml"
    if sha(model.read_bytes())!=REC_HASH or sha(alphabet.read_bytes())!=ALPH_HASH:
        raise ValueError("Wrong original recognition model")
    chars=yaml.safe_load(alphabet.read_text(encoding="utf-8"))["PostProcess"]["character_dict"]
    if chars[-1]!=" ":chars.append(" ")
    opts=ort.SessionOptions();opts.intra_op_num_threads=2
    session=ort.InferenceSession(str(model),opts,providers=["CPUExecutionProvider"])
    with ZipFile(archive) as z:
        m=verify(z)
        print("Verified native archive",len(m["frames"]),"frames; source and per-frame SHA exact")
        for w in (1600,1280):
            sc=w/1600
            for folder,_,_,_,slot,ns in SPECS:
                for n in ns:
                    im=scaled_image(z,folder,n,w)
                    bars=[b for b in probe(im) if b[-1] or segmented_score(im,b)>=.65]
                    bench=[tuple(round(v/sc,1) for v in ((b[0]+b[2])/2,(b[1]+b[3])/2))
                           for b in bars if 520*sc<b[1]<600*sc]
                    name,nc=recognize(session,chars,crop(im,w,slot,"name"))
                    price,pc=recognize(session,chars,crop(im,w,slot,"price"))
                    gold,gc=recognize(session,chars,im[math.floor(617.5*sc):math.ceil(665*sc),
                                                      math.floor(1475*sc):math.ceil(1560*sc),::-1].copy())
                    print(json.dumps({"width":w,"folder":folder,"frame":n,
                                      "target_name_exact":name=="巴德","name_conf":round(nc,4),
                                      "name_gate":name=="巴德" and .90<=nc<=1,
                                      "visible_price_high":integer(price,pc),"price_conf":round(pc,4),
                                      "gold_high":integer(gold,gc),"gold_conf":round(gc,4),
                                      "bench_bar_centers_native":bench},
                                     ensure_ascii=False))


if __name__=="__main__":
    run(Path(sys.argv[1]),Path(sys.argv[2]))
