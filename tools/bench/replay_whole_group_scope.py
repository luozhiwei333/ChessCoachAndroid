"""Offline-only whole scheduled group skipping; never publishes a full OCR result.
Run --synthetic without heavy deps. --archive requires exact already-local inputs.
No raw pixels, coordinates, OCR strings, tensors or actions are exported.
"""
from collections import Counter
from dataclasses import dataclass
import argparse
import hashlib
import json
import math
from pathlib import Path
import random
import struct
import sys
from zipfile import ZipFile

MAX_LOOKAHEAD=16
MAX_PIXELS=600_000
MAX_BATCH=4
HEIGHT=48
MAX_WIDTH=3200
ARCHIVE_SHA="097fbbea4f3e8b73872258caacfded5fba4c038f1507e49f51bb12e420931edc"
MODEL_SHA={
    "det/inference.onnx":"d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e",
    "rec/inference.onnx":"5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634",
    "rec/inference.yml":"ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1",
}

@dataclass(frozen=True)
class Crop:
    index:int
    w:int
    h:int
    scoped:bool

    @property
    def pixels(self): return self.w*self.h

    @property
    def valid(self): return self.w>0 and self.h>0

    @property
    def width(self):
        assert self.valid
        return min(MAX_WIDTH,max(1,math.ceil(HEIGHT*(self.w/self.h))))

def full_schedule(crops):
    """Mirror OCREngine with all original reading-order slots before ROI verdict.
    Invalid crops still consume lookahead slots. An oversized first crop is admitted;
    a rejected later crop is retried as first next window. Group order is width
    insertion order, batch chunks of <=4, never across window boundaries.
    """
    assert [c.index for c in crops]==list(range(len(crops)))
    groups=[]
    cursor=0
    while cursor<len(crops):
        start=cursor
        window=[]
        pixels=0
        while cursor<len(crops) and cursor-start<MAX_LOOKAHEAD:
            c=crops[cursor]
            if c.valid:
                if window and c.pixels>MAX_PIXELS-pixels:
                    break
                pixels+=c.pixels
                window.append(c)
            cursor+=1
        assert cursor>start
        by_width={}
        for c in window: by_width.setdefault(c.width,[]).append(c.index)
        for ids in by_width.values():
            groups.extend(tuple(ids[i:i+MAX_BATCH]) for i in range(0,len(ids),MAX_BATCH))
    flat=[i for g in groups for i in g]
    assert sorted(flat)==[c.index for c in crops if c.valid] and len(set(flat))==len(flat)
    return groups

def scoped_schedule(groups,crops):
    # Do not rerun full_schedule on filtered crops: mixed groups must stay intact.
    return [g for g in groups if any(crops[i].scoped for i in g)]

def scoped_result_ids(groups,crops):
    # Even if a mixed group computed extra rows, retain only the explicit ROI.
    return sorted(i for g in groups for i in g if crops[i].scoped)

def counts(full,subset,crops):
    def cost(gs):
        return Counter(batches=len(gs),lines=sum(len(g) for g in gs),
            raw_crop_pixels=sum(crops[i].pixels for g in gs for i in g),
            normalized_pixels=sum(HEIGHT*crops[i].width for g in gs for i in g))
    a,b=cost(full),cost(subset)
    return Counter({**{"full_"+k:v for k,v in a.items()},**{"kept_"+k:v for k,v in b.items()},
        **{"skipped_"+k:a[k]-b[k] for k in a},
        "scoped_lines":len(scoped_result_ids(subset,crops)),
        "mixed_group_extra_lines":b["lines"]-len(scoped_result_ids(subset,crops))})

def synthetic():
    def make(spec): return [Crop(i,w,h,sc) for i,(w,h,sc) in enumerate(spec)]
    cases=[
       ([],[]),
       ([(10,10,False)]*16+[(10,10,True)],[(0,1,2,3),(4,5,6,7),(8,9,10,11),(12,13,14,15),(16,)]),
       ([(600,1000,False),(1,1,True),(1,1,False)],[(0,),(1,2)]),
       ([(601,1000,True),(1,1,False)],[(0,),(1,)]),
       ([(1,1,True)]+[(0,0,False)]*15+[(1,1,False)],[(0,),(16,)]),
       ([(1,1,True),(2,1,False),(1,1,False),(2,1,True)],[(0,2),(1,3)]),
       ([(1,1,True)]+[(1,1,False)]*4,[(0,1,2,3),(4,)]),
       ([(0,0,False)]*20,[]),
    ]
    total=Counter()
    fixtures=[]
    for spec,expected in cases:
        c=make(spec)
        assert full_schedule(c)==expected
        fixtures.append(c)
    rng=random.Random(219)
    for _ in range(1000):
        # Repeated aspect ratios, empty crop slots, exact and over-budget raw dimensions.
        dims=[(1,1),(2,1),(30,11),(600,1000),(601,1000),(0,0),(160,40),(80,20),(3201,1)]
        fixtures.append(make([(*rng.choice(dims),rng.random()<.25) for _ in range(rng.randrange(0,120))]))
    for c in fixtures:
        full=full_schedule(c); kept=scoped_schedule(full,c)
        # Symbolic native request signature: original order, exact IDs, normalized shape,
        # deterministic input-token bytes for each row. No claim of actual ORT output.
        def signature(g):
            assert 1<=len(g)<=MAX_BATCH
            widths={c[i].width for i in g}
            assert len(widths)==1
            return ((len(g),3,HEIGHT,next(iter(widths))),tuple((i,struct.pack("<III",c[i].w,c[i].h,i)) for i in g))
        expected=[signature(g) for g in full if any(c[i].scoped for i in g)]
        assert [signature(g) for g in kept]==expected
        assert scoped_result_ids(kept,c)==[x.index for x in c if x.valid and x.scoped]
        assert all(not any(c[i].scoped for i in g) for g in full if g not in kept)
        total.update(counts(full,kept,c))
    # Negative control: deleting out-of-scope row from a kept mixed group changes
    # shape/IDs, hence cannot count as exact whole-group skip.
    c=make([(1,1,True),(1,1,False),(1,1,True),(1,1,False)])
    correct=scoped_schedule(full_schedule(c),c)
    assert correct==[(0,1,2,3)] and [tuple(i for i in g if c[i].scoped) for g in correct]!=correct
    print("SYNTHETIC_SCHEDULE_ONLY PASS fixtures=",len(fixtures),"real_native_runs=0",dict(total))
    print("SCOPE_CONTRACT read_only_subset=true omitted_or_out_of_scope=UNKNOWN full_frame_publish=false")

def verify_sha(path,sha):
    assert path.is_file()
    with path.open("rb") as f: actual=hashlib.file_digest(f,"sha256").hexdigest()
    assert actual==sha

def real_replay(archive,models):
    # Only invoked explicitly, no downloader. Same previous annotated data/ROI detector.
    import numpy as np
    import cv2
    import onnxruntime as ort
    import yaml
    assert ort.__version__=="1.21.1"
    root=Path(__file__).resolve().parents[2]
    sys.path.insert(0,str(root/"tools/shop"))
    from score_full_frame_roi import CASES, ROIS, scaled_rois, detect, read_order, crop, eval_labels
    from score_shop_ocr import scaled_image
    assert ROIS==((0,0,1600,365),(0,490,320,720),(1280,490,1600,720)) and len(CASES)==11
    verify_sha(archive,ARCHIVE_SHA)
    for name,sha in MODEL_SHA.items(): verify_sha(models/name,sha)
    alphabet=yaml.safe_load((models/"rec/inference.yml").read_text(encoding="utf8"))["PostProcess"]["character_dict"]
    if alphabet[-1]!=" ": alphabet.append(" ")
    assert len(alphabet)==18709
    names={x["name"] for x in json.loads((root/"app/src/main/assets/s19_champions_zh_cn.json").read_text(encoding="utf8"))["data"]}
    opts=ort.SessionOptions();opts.intra_op_num_threads=4
    det=ort.InferenceSession(str(models/"det/inference.onnx"),opts,providers=["CPUExecutionProvider"])
    rec=ort.InferenceSession(str(models/"rec/inference.onnx"),opts,providers=["CPUExecutionProvider"])
    input_name=rec.get_inputs()[0].name

    def request(g,meta,raw):
        # Compute each pass independently from the very same original crop;
        # no model/result cache. Same existing Python approximation to production.
        ts=[]
        for i in g:
            rgb=cv2.resize(raw[i],(meta[i].width,HEIGHT),interpolation=cv2.INTER_LINEAR)[:,:,::-1]
            ts.append(np.ascontiguousarray((rgb.astype(np.float32)/127.5-1).transpose(2,0,1)))
        data=np.stack(ts)
        assert data.shape==(len(g),3,HEIGHT,meta[g[0]].width)
        return data

    def decode(rows):
        # Fail closed on malformed output. For finite values np.argmax keeps first tie.
        assert rows.ndim==2 and rows.shape[1]==len(alphabet)+1 and rows.dtype==np.float32
        assert np.isfinite(rows).all()
        ix=rows.argmax(axis=1)
        probs=rows[np.arange(len(ix)),ix]
        assert ((probs>=0)&(probs<=1)).all()
        text=[]; total=0.; n=0; last=-1
        for idx,prob in zip(ix,probs):
            idx=int(idx)
            if idx and idx!=last:
                assert idx<=len(alphabet)
                text.append(alphabet[idx-1]);total+=float(prob);n+=1
            last=idx
        conf=np.float32(total/n if n else 0.)
        return (ix.tobytes(),probs.view(np.uint32).tobytes(),"".join(text),int(conf.view(np.uint32)),float(conf),
                tuple(bool(np.float32(t)<=conf<=np.float32(1)) for t in (.85,.90)))

    def execute(groups,meta,raw,reference=None):
        rows={};requests={}
        mismatch=Counter()
        for g in groups:
            data=request(g,meta,raw)
            sig=(data.shape,hashlib.sha256(data.tobytes()).digest())
            requests[g]=sig
            if reference is not None:
                if reference[1].get(g)!=sig: mismatch["request_signature_mismatch"]+=1
            out=rec.run(None,{input_name:data})[0]
            assert out.dtype==np.float32 and out.ndim==3 and out.shape[0]==len(g) and out.shape[1]>0
            for idx,a in zip(g,out):
                value=decode(a)
                assert idx not in rows
                rows[idx]=value
                if reference is not None:
                    old=reference[0][idx]
                    mismatch["retained_rows_compared"]+=1
                    for key,pos in (("winner_index_mismatch",0),("winner_probability_bits_mismatch",1),
                        ("text_mismatch",2),("confidence_bits_mismatch",3),("gate_mismatch",5)):
                        mismatch[key]+=int(old[pos]!=value[pos])
        assert set(rows)==set(i for g in groups for i in g)
        return rows,requests,mismatch

    failed=False
    with ZipFile(archive) as z:
        for w in (1280,1600):
            tally=Counter(); full_stats=Counter(); subset_stats=Counter(); scoped_full_stats=Counter()
            for folder,n,stage,gold,labels in CASES:
                bgr=scaled_image(z,folder,n,w)[:,:,::-1].copy()
                h=bgr.shape[0]
                rois=scaled_rois(w,h)
                boxes=read_order(detect(det,bgr))
                raw=[crop(bgr,b) for b in boxes]
                meta=[]
                for i,(b,r) in enumerate(zip(boxes,raw)):
                    x,y=b.mean(0)
                    scoped=any(l<=x<=right and top<=y<=bottom for l,top,right,bottom in rois)
                    meta.append(Crop(i,r.shape[1],r.shape[0],scoped))
                full=full_schedule(meta); kept=scoped_schedule(full,meta)
                # A frame-local baseline followed by a separate real native pass for kept groups.
                baseline=execute(full,meta,raw)
                subset=execute(kept,meta,raw,baseline)
                tally.update(counts(full,kept,meta));tally.update(subset[2]);tally["frames"]+=1
                ids=scoped_result_ids(kept,meta)
                assert ids==[i for i in sorted(baseline[0]) if meta[i].scoped]
                def lines(rows,ids):
                    return [(boxes[i],rows[i][2],rows[i][4]) for i in ids]
                # Mixed group extras are NEVER passed into subset field evaluation.
                f=Counter();sf=Counter();p=Counter()
                eval_labels(lines(baseline[0],sorted(baseline[0])),w,h,stage,gold,labels,f,names)
                eval_labels(lines(baseline[0],ids),w,h,stage,gold,labels,sf,names)
                eval_labels(lines(subset[0],ids),w,h,stage,gold,labels,p,names)
                full_stats.update(f);scoped_full_stats.update(sf);subset_stats.update(p)
                tally["per_frame_scoped_field_mismatch"]+=int(sf!=p)
                tally["per_frame_full_field_mismatch"]+=int(f!=p)
            assert tally["frames"]==11
            print(json.dumps({"width":w,"schedule":dict(tally),"fields":{"full":dict(full_stats),"full_scoped":dict(scoped_full_stats),"subset":dict(subset_stats)}},sort_keys=True))
            failed |= any(v for k,v in tally.items() if k.endswith("_mismatch"))
    assert not failed, "Strict subset parity/annotation evidence failed"

if __name__=="__main__":
    parser=argparse.ArgumentParser()
    p=parser.add_mutually_exclusive_group(required=True)
    p.add_argument("--synthetic",action="store_true")
    p.add_argument("--archive",type=Path)
    parser.add_argument("--models",type=Path,default=Path("app/src/main/assets/models"))
    args=parser.parse_args()
    if args.synthetic: synthetic()
    else: real_replay(args.archive,args.models)
