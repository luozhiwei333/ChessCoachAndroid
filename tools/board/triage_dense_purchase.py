"""Rank possible purchase windows in the user's dense contact-sheet archive.
This is offline triage, not verified shop state, a purchase, champion ownership,
calibration, or automation input. No images are emitted.
"""
from hashlib import sha256
from zipfile import ZipFile
from pathlib import Path
from PIL import Image
import numpy as np
import csv
import sys

DIGEST="a36bba64ba0172ea3f7df6162a4aa6170f64515044d26996aa306d898893afc2"
PALETTE=np.array([[26,38,46],[26,65,37],[34,46,90],[85,14,81],[154,94,7],[22,25,30]],float)
def describe(im):
    states=[];arts=[]
    for k in range(5):
        left=109+103*k
        patch=im[116:132,left+50:left+78].astype(float)
        med=np.median(patch,axis=(0,1))
        ds=np.linalg.norm(PALETTE-med,axis=1)
        nearest=int(ds.argmin())
        art=im[8:104,left+7:left+96].astype(float)
        bright=float(np.median(art.max(2)))
        if ds[nearest] <= 29 and patch.std(axis=(0,1)).mean() <= 25:
            if nearest==5 and bright<75: state="dark"
            elif nearest<5 and bright>45: state="card"
            else: state="unknown"
        else: state="unknown"
        states.append(state)
        # Small downsample for nearest-frame appearance difference, no pixels retained to disk.
        arts.append(art[::6,::6])
    bench=[]
    for k in range(9):
        x=round((394.8+100.48*k)*.4)
        bench.append(im[238:277,max(0,x-15):min(640,x+15)].astype(float))
    gold=im[248:264,588:615].astype(float)
    return states,arts,bench,gold,float(im.mean())

def diff(a,b):return float(np.abs(a-b).mean())
def main(archive):
    if sha256(archive.read_bytes()).hexdigest()!=DIGEST:raise SystemExit("Pinned dense timeline required")
    transitions=[]
    with ZipFile(archive) as z:
        rows=list(csv.DictReader(z.read("frame-index.csv").decode().splitlines()))
        assert len(rows)==1933 and all(int(row["timestamp_seconds"])==i for i,row in enumerate(rows))
        prev=None
        for sheet_idx in range(1,122):
            with z.open(f"sheets/dense-{sheet_idx:03}.jpg") as s,Image.open(s) as sheet:
                a=np.asarray(sheet.convert("RGB"))
            assert a.shape[:2]==(1520,2560)
            for tile in range(16):
                sec=(sheet_idx-1)*16+tile
                if sec>=len(rows):break
                im=a[(tile//4)*380:(tile//4)*380+288,(tile%4)*640:(tile%4+1)*640]
                now=describe(im)
                if prev is not None:
                    s0,arts0,b0,g0,mean0=prev
                    s1,arts1,b1,g1,mean1=now
                    is_open=lambda s:s.count("card")>=1 and s.count("unknown")<=1
                    if is_open(s0) and is_open(s1):
                        changed=[i for i in range(5) if s0[i]=="card" and s1[i]=="dark"]
                        if len(changed)==1:
                            k=changed[0]
                            others=[diff(arts0[i],arts1[i]) for i in range(5) if i!=k]
                            target=diff(arts0[k],arts1[k])
                            if max(others)<20 and target>20:
                                transitions.append(("panel_slot_disappears",sec-1,sec,k+1,round(target-max(others),1),round(diff(g0,g1),1)))
                    if is_open(s0) and not is_open(s1) and mean1>45:
                        bdiff=[diff(x,y) for x,y in zip(b0,b1)]
                        ranked=sorted(enumerate(bdiff),key=lambda p:p[1],reverse=True)
                        gold_change=diff(g0,g1)
                        if ranked[0][1]>18 and ranked[0][1]-ranked[1][1]>7 and gold_change>4:
                            transitions.append(("panel_closes_bench_changes",sec-1,sec,ranked[0][0]+1,
                                                round(ranked[0][1]-ranked[1][1],1),round(gold_change,1)))
                prev=now
    for typ in ("panel_slot_disappears","panel_closes_bench_changes"):
        print(typ)
        matches=sorted((q for q in transitions if q[0]==typ),key=lambda q:q[4],reverse=True)
        print("candidates",len(matches))
        for row in matches[:24]:print(row)
if __name__=="__main__":main(Path(sys.argv[1]))
