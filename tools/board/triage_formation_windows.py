"""Offline formation/combat candidate triage, not verified round outcomes."""
from hashlib import sha256
from pathlib import Path
from zipfile import ZipFile
from PIL import Image
import csv
import numpy as np
import sys

DIGEST="a36bba64ba0172ea3f7df6162a4aa6170f64515044d26996aa306d898893afc2"

def timer(im):
    roi=im[:12,200:450].astype(int)
    m=(roi[:,:,1]>105)&(roi[:,:,2]>105)&(roi[:,:,1]>roi[:,:,0]+20)&(roi[:,:,2]>roi[:,:,0]+28)
    runs=[]
    for y in range(2,10):
        q=np.where(np.diff(np.r_[False,m[y],False])!=0)[0].reshape(-1,2)
        runs += [(int(b-a),int(a+200),int(b+200),y) for a,b in q
                 if b-a>=4 and min(abs(b+200-e) for e in (374,400,414))<=2]
    candidates=[r for r in runs if any(abs(r[0]-s[0])<=3 and abs(r[2]-s[2])<=1
                                      and abs(r[3]-s[3])==1 for s in runs)]
    return max((r[0] for r in candidates),default=0)


def collect(path):
    if sha256(path.read_bytes()).hexdigest()!=DIGEST:
        raise SystemExit("Pinned dense timeline required")
    timer_series=[]; motion=[]; previous=None
    with ZipFile(path) as z:
        rows=list(csv.DictReader(z.read("frame-index.csv").decode().splitlines()))
        assert len(rows)==1933 and all(int(row["timestamp_seconds"])==i for i,row in enumerate(rows))
        for sheet_idx in range(1,122):
            with z.open(f"sheets/dense-{sheet_idx:03}.jpg") as s,Image.open(s) as sh:
                a=np.asarray(sh.convert("RGB"))
            assert a.shape[:2]==(1520,2560)
            for tile in range(16):
                sec=(sheet_idx-1)*16+tile
                if sec>=len(rows):break
                im=a[(tile//4)*380:(tile//4)*380+288,(tile%4)*640:(tile%4+1)*640]
                timer_series.append(timer(im))
                roi=im[35:228:4,120:515:4].astype(float)
                motion.append(0 if previous is None else float(np.abs(roi-previous).mean()))
                previous=roi
    return timer_series,motion


def select(series):
    resets=[]
    for s in range(4,len(series)-4):
        before=series[s-4:s]
        after=series[s:s+3]
        if min(before)<=15 and series[s]>=70 and min(after)>=55 and series[s]-series[s-1]>=35:
            if not resets or s-resets[-1]>6:resets.append(s)
    strict=[]
    for s in resets:
        if not all(15<=series[k]-series[k+1]<=35 for k in range(s,s+3)):continue
        starts=[k for k in range(s+4,min(len(series)-2,s+9)) if series[k]>=125
                and min(series[k+1:k+3])>=105 and min(series[s+3:k])<=25]
        if not starts:continue
        c=starts[0]
        ends=[j for j in range(c+6,min(c+42,len(series)-1)) if series[j]<=18
              and min(series[j-4:j-1])>18]
        end=ends[0] if ends else None
        strict.append((s,c,end))
    return resets,strict


if __name__=="__main__":
    series,motion=collect(Path(sys.argv[1]));resets,strict=select(series)
    print("frames",len(series),"timer_rows",sum(v>0 for v in series),"resets",len(resets),"strict",len(strict))
    for s,c,end in strict:
        print("candidate",s,c,end,"motion_at_start",round(motion[c],1))
