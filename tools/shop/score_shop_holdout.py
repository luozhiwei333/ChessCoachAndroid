"""Additional earlier/later held-out shop frames from the same user recording.
Compare crop widths/preprocessing at unchanged .90 floor, not production calibration.
No raw OCR text, images or templates are saved.
"""
import hashlib
import json
import math
import sys
import unicodedata
from collections import Counter
from pathlib import Path
from zipfile import ZipFile
import cv2
import numpy as np
import onnxruntime as ort
import yaml
from score_shop_ocr import recognize, scaled_image, crop
ARCHIVE="66cc00cc52d77dafee74e46803df59f94f12956e1769b8fbfafa914744134fe9"
MID=(("韦鲁斯",1),("贾克斯",2),("烈娜塔·戈拉斯克",2),("卡莎",3),("凯尔",4))
LATE=(("卡尔萨斯",2),("赛娜",3),("希瓦娜",4),("厄运小姐",5),("蔚",5))
CASES=[
 ("07m28-07m44",32,"full",(("凯南",1),("芸阿娜",1),("妮蔻",1),("伊泽瑞尔",2),("辛德拉",3))),
 *[("29m20-29m36",i,"full",MID) for i in (26,27,28,29)],
 ("29m20-29m36",30,"partial",MID[:4]+(None,)),
 *[("29m20-29m36",i,"full",LATE) for i in (31,32)],
 ("07m28-07m44",31,"closed",(None,)*5),
 ("29m20-29m36",25,"closed",(None,)*5),
 ("10m08-10m24",11,"closed",(None,)*5)
]
def normalized(text):
    return "".join(c for c in text if not c.isspace() and not unicodedata.category(c).startswith("P") and c!="·")
def name_crops(im,width,slot):
    baseline=crop(im,width,slot,"name")
    s=width/1600;dx=257*slot
    wide=np.ascontiguousarray(im[math.floor(288*s):math.ceil(332*s),
        math.floor((284+dx)*s):math.ceil((474+dx)*s),::-1])
    gray=cv2.cvtColor(wide,cv2.COLOR_BGR2GRAY)
    return {"baseline":baseline,"wide":wide,
        "wide_border":cv2.copyMakeBorder(wide,2,2,2,2,cv2.BORDER_REPLICATE),
        "wide_contrast":cv2.cvtColor(cv2.createCLAHE(clipLimit=2.0,tileGridSize=(4,4)).apply(gray),cv2.COLOR_GRAY2BGR)}
def main(p):
    if hashlib.sha256(p.read_bytes()).hexdigest()!=ARCHIVE:raise SystemExit("Pinned expanded archive required")
    rec=Path("app/src/main/assets/models/rec")
    alphabet=yaml.safe_load((rec/"inference.yml").read_text(encoding="utf-8"))["PostProcess"]["character_dict"]
    if alphabet[-1]!=" ":alphabet.append(" ")
    opts=ort.SessionOptions();opts.intra_op_num_threads=2
    session=ort.InferenceSession(str(rec/"inference.onnx"),opts,providers=["CPUExecutionProvider"])
    catalog=json.loads(Path("app/src/main/assets/s19_champions_zh_cn.json").read_text(encoding="utf-8"))
    names={item["name"]:item for item in catalog["data"]}
    aliases={}
    for item in catalog["data"]:
        for name in [item["name"],*item.get("aliases",[])]:
            aliases.setdefault(normalized(name),set()).add(item["id"])
    mismatch=sum(label[0] not in names or names[label[0]]["cost"]!=label[1]
                 for _,_,_,slots in CASES for label in slots if label)
    print("HOLDOUT_VISIBLE_PRICE_CATALOG_MISMATCH",mismatch)
    if mismatch:raise RuntimeError("Visible label catalogue mismatch requires review")
    with ZipFile(p) as z:
        for width in (1600,1280,640):
            prices=Counter();stats={}
            for folder,i,kind,slots in CASES:
                im=scaled_image(z,folder,i,width)
                for k,label in enumerate(slots):
                    price,pc=recognize(session,alphabet,crop(im,width,k,"price"))
                    price_ok=.90<=pc<=1.
                    if label is not None:
                        prices["labels"]+=1
                        prices["agree" if price_ok and price==str(label[1]) else
                               "wrong" if price_ok else "uncertain"]+=1
                    else:
                        prices["negative"]+=1
                        prices["negative_digit"]+=int(price_ok and len(price)==1 and price in "1234567")
                    for variant,image in name_crops(im,width,k).items():
                        n,nc=recognize(session,alphabet,image)
                        recognized_ids=aliases.get(normalized(n),set())
                        high=.90<=nc<=1.
                        r=stats.setdefault(variant,Counter())
                        if label is None:
                            r["negative"]+=1
                            r["negative_known"]+=int(high and len(recognized_ids)==1)
                            continue
                        r["labels"]+=1
                        truth=names[label[0]]["id"]
                        identity=high and recognized_ids=={truth}
                        r["identity_agree" if identity else "identity_wrong" if high else "uncertain"]+=1
                        r["full_label"]+=int(high and normalized(n)==normalized(label[0]))
                        r["joint"]+=int(identity and price_ok and price==str(label[1]))
                        if len(normalized(label[0]))==1:
                            r["single_labels"]+=1;r["single_agree"]+=int(identity)
                        if len(normalized(label[0]))>=6:
                            r["long_labels"]+=1;r["long_agree"]+=int(identity)
            print("HOLDOUT_PRICE",width,dict(prices))
            for key,values in stats.items():
                print("HOLDOUT_NAME",width,key,dict(values))
                if values["labels"]!=39 or values["negative"]!=16:raise RuntimeError("incomplete annotations")
if __name__=="__main__":
    main(Path(sys.argv[1]))
