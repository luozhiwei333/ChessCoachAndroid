"""Offline full-detector vs ROI scheduling on visually reviewed S19 frames.
Pinned user recording. No screenshots, OCR strings, runtime templates or action evidence exported.
Python/OpenCV mirror is approximate, not Android or device latency.
"""
import hashlib, json, math, re, sys, time
from collections import Counter
from pathlib import Path
from zipfile import ZipFile
import cv2
import numpy as np
import onnxruntime as ort
import yaml
from score_shop_ocr import scaled_image
from score_same_width_batch import tensor, run

SHA="097fbbea4f3e8b73872258caacfded5fba4c038f1507e49f51bb12e420931edc"
CASES=[
 ("t0397",5,"2-5",14,[(0,"奥拉夫",1)]),
 ("t0558",5,"2-7",24,[(2,"古拉加斯",2)]),
 ("t0598",5,"3-1",27,[(4,"佛耶戈",3)]),
 ("t0983",5,"3-7",63,[(3,"加里奥",3),(4,"霞",4)]),
 ("t0987",5,"3-7",54,[(3,"加里奥",3)]),
 ("t1207",5,"4-3",15,[(4,"梅尔",4)]),
 ("t1310",5,"4-5",18,[(3,"约里克",4),(4,"永恩",4)]),
 ("t1346",5,"4-5",14,[(0,"伊泽瑞尔",2)]),
 ("t1706",5,"5-5",27,[(4,"芮尔",5)]),
 ("t0397",13,"2-5",None,[]),
 ("t1310",13,"4-5",None,[]),
]
# Three disjoint candidate ROIs, expressed in source pixels at 1600x720.
ROIS=((0,0,1600,365),(0,490,320,720),(1280,490,1600,720))

def scaled_rois(w,h):
 return [(l*w//1600,t*h//720,(r*w+1599)//1600,(b*h+719)//720) for l,t,r,b in ROIS]

def order(points):
 s=sorted(points,key=lambda p:p[0])
 a,b=sorted(s[:2],key=lambda p:p[1])
 c,d=sorted(s[2:],key=lambda p:p[1])
 return np.asarray([a,c,d,b],np.float32)

def unclip(points):
 # Mirror the SDK round-join expansion for the min-area rectangle.
 p=np.asarray(points,dtype=np.float64)
 edges=np.roll(p,-1,axis=0)-p
 length=np.linalg.norm(edges,axis=1)
 area=float(np.sum(p[:,0]*np.roll(p[:,1],-1)-p[:,1]*np.roll(p[:,0],-1))/2)
 if abs(area)<=1e-6 or min(length)<=1e-6: return points
 distance=abs(area)*1.4/sum(length)
 cw=area>0
 normals=np.stack([edges[:,1],-edges[:,0]],axis=1)/length[:,None]
 if not cw:normals=-normals
 step=2*math.acos(max(-1,min(1,1-.25/distance)))
 result=[]
 for i,pt in enumerate(p):
  start=math.atan2(*normals[i-1][::-1]);end=math.atan2(*normals[i][::-1])
  if cw:
   while end<start:end+=2*math.pi
  else:
   while end>start:end-=2*math.pi
  n=max(1,math.ceil(abs(end-start)/max(step,1e-6)))
  for x in np.linspace(start,end,n+1):
   result.append(pt+distance*np.array([math.cos(x),math.sin(x)]))
 return np.asarray(result,np.float32)

def detect(sess,bgr,limit=1088):
 h,w=bgr.shape[:2]
 scale=min(1,limit/max(h,w))
 nh=max(32,round(int(h*scale)/32)*32)
 nw=max(32,round(int(w*scale)/32)*32)
 # Android config detImgMode BGR; normalize channels in that order.
 im=cv2.resize(bgr,(nw,nh),interpolation=cv2.INTER_LINEAR).astype(np.float32)/255
 im=(im-np.array([.485,.456,.406],np.float32))/np.array([.229,.224,.225],np.float32)
 data=np.ascontiguousarray(im.transpose(2,0,1)[None])
 prob=sess.run(None,{sess.get_inputs()[0].name:data})[0][0,0]
 ph,pw=prob.shape
 mask=np.uint8(prob>.20)*255
 contours,_=cv2.findContours(mask,cv2.RETR_LIST,cv2.CHAIN_APPROX_SIMPLE)
 boxes=[]
 for contour in contours[:3000]:
  rect=cv2.minAreaRect(contour)
  if min(rect[1])<3:continue
  pts=order(cv2.boxPoints(rect))
  lo=np.maximum(0,np.floor(pts.min(0)).astype(int))
  hi=np.minimum([pw-1,ph-1],np.ceil(pts.max(0)).astype(int))
  if np.any(hi<lo):continue
  x0,y0=lo;x1,y1=hi
  m=np.zeros((y1-y0+1,x1-x0+1),np.uint8)
  cv2.fillPoly(m,[(pts-lo).astype(np.int32)],1)
  if cv2.mean(prob[y0:y1+1,x0:x1+1],mask=m)[0]<.45:continue
  expanded=unclip(pts)
  er=cv2.minAreaRect(expanded)
  if min(er[1])<5:continue
  box=order(cv2.boxPoints(er))*np.array([w/pw,h/ph],np.float32)
  box=np.clip(np.rint(box),[0,0],[w,h]).astype(np.float32)
  if np.linalg.norm(box[1]-box[0])<=3 or np.linalg.norm(box[3]-box[0])<=3:continue
  boxes.append(box)
 return boxes

def read_order(boxes):
 boxes=sorted(boxes,key=lambda b:(b[0,1],b[0,0]))
 for i in range(len(boxes)-1):
  j=i
  while j>=0 and abs(boxes[j+1][0,1]-boxes[j][0,1])<10 and boxes[j+1][0,0]<boxes[j][0,0]:
   boxes[j],boxes[j+1]=boxes[j+1],boxes[j]
   j-=1
 return boxes

def crop(bgr,box):
 pts=order(cv2.boxPoints(cv2.minAreaRect(box)))
 w=max(1,int(max(np.linalg.norm(pts[0]-pts[1]),np.linalg.norm(pts[2]-pts[3]))))
 h=max(1,int(max(np.linalg.norm(pts[0]-pts[3]),np.linalg.norm(pts[1]-pts[2]))))
 dst=np.asarray([[0,0],[w,0],[w,h],[0,h]],np.float32)
 out=cv2.warpPerspective(bgr,cv2.getPerspectiveTransform(pts,dst),(w,h),
   flags=cv2.INTER_CUBIC,borderMode=cv2.BORDER_REPLICATE)
 if h/w>=1.5:out=cv2.rotate(out,cv2.ROTATE_90_COUNTERCLOCKWISE)
 return out

def recognize(rec,alpha,bgr,boxes,lookahead=8):
 boxes=read_order(boxes);result=[];sizes=Counter()
 for start in range(0,len(boxes),lookahead):
  chunk=boxes[start:start+lookahead]
  ts=[tensor(crop(bgr,b)) for b in chunk]
  groups={}
  for i,t in enumerate(ts):groups.setdefault(t.shape[-1],[]).append(i)
  for ids in groups.values():
   for pos in range(0,len(ids),4):
    group=ids[pos:pos+4]
    vals,_=run(rec,[ts[i] for i in group],alpha)
    sizes[len(group)]+=1
    result.extend((chunk[i],*v) for i,v in zip(group,vals))
 return result,sizes

def eval_labels(lines,w,h,stage,gold,labels,stats,known_names):
 def center_in(box,l,t,r,b):
  x,y=box.mean(0)*np.array([1600/w,720/h])
  return l<=x<=r and t<=y<=b
 def norm(txt):return "".join(txt.split()).replace("－","-").replace(".","-")
 def field(target,name,scope,allowed,pred=norm,threshold=.90):
  stats[name+"_total"]+=1
  candidates={pred(text) for box,text,conf in lines if scope(box) and threshold<=conf<=1 and allowed(pred(text))}
  if candidates=={target}:stats[name+"_agree"]+=1
  elif len(candidates)>1:stats[name+"_conflict"]+=1
  elif candidates:stats[name+"_wrong"]+=1
  else:stats[name+"_missing"]+=1
 field(stage,"stage",lambda b:center_in(b,180,0,1400,108),
       lambda t:re.fullmatch(r"[1-9]-[1-7]",t) is not None,threshold=.85)
 if gold is not None:
  field(str(gold),"gold",lambda b:center_in(b,1420,600,1560,680),
        lambda t:t.isdigit() and 0<=int(t)<=200,pred=lambda t:norm(t).lstrip("·•"))
  field("购买经验","purchase_anchor",lambda b:center_in(b,0,490,320,720),
        lambda t:t=="购买经验",pred=lambda t:"购买经验" if norm(t) in ("购买经验","买经验") else norm(t))
 for slot,name,price in labels:
  field(name,"shop_name",lambda b,s=slot:center_in(b,270+257*s,260,530+257*s,350),lambda t:t in known_names)
  field(str(price),"shop_price",lambda b,s=slot:center_in(b,475+257*s,270,533+257*s,350),lambda t:len(t)==1 and t in "1234567")
 if not labels:
  stats["closed_frames"]+=1
  stats["closed_known_shop_label"]+=int(any(center_in(box,270,260,1560,350) and .90<=conf<=1 and norm(txt) in known_names for box,txt,conf in lines))

def main(path):
 if hashlib.sha256(path.read_bytes()).hexdigest()!=SHA:raise SystemExit("Pinned purchase archive required")
 models=Path("app/src/main/assets/models")
 alpha=yaml.safe_load((models/"rec/inference.yml").read_text(encoding="utf8"))["PostProcess"]["character_dict"]
 if alpha[-1]!=" ":alpha.append(" ")
 known_names={item["name"] for item in json.loads(Path("app/src/main/assets/s19_champions_zh_cn.json").read_text(encoding="utf8"))["data"]}
 opts=ort.SessionOptions();opts.intra_op_num_threads=4
 det=ort.InferenceSession(str(models/"det/inference.onnx"),opts,providers=["CPUExecutionProvider"])
 rec=ort.InferenceSession(str(models/"rec/inference.onnx"),opts,providers=["CPUExecutionProvider"])
 with ZipFile(path) as z:
  for width in (1280,1600):
   variants={v:Counter() for v in ("full","full_filter","roi")}
   # Warm representative detector and recognizer shapes, then use same frame for comparison.
   first=scaled_image(z,CASES[0][0],CASES[0][1],width)[:,:,::-1].copy()
   warm=detect(det,first);recognize(rec,alpha,first,warm)
   for l,t,r,b in scaled_rois(width,first.shape[0]):
    detect(det,first[t:b,l:r])
   for folder,n,stage,gold,labels in CASES:
    bgr=scaled_image(z,folder,n,width)[:,:,::-1].copy()
    h,w=bgr.shape[:2];rois=scaled_rois(w,h)
    a=time.perf_counter();full=detect(det,bgr);full_ms=(time.perf_counter()-a)*1000
    filtered=[box for box in full if any(l<=box.mean(0)[0]<=r and t<=box.mean(0)[1]<=b for l,t,r,b in rois)]
    a=time.perf_counter();roi=[]
    for l,t,r,b in rois:
     roi.extend(box+np.asarray([l,t],np.float32) for box in detect(det,bgr[t:b,l:r]))
    roi_ms=(time.perf_counter()-a)*1000
    for name,boxes,det_ms in [("full",full,full_ms),("full_filter",filtered,full_ms),("roi",roi,roi_ms)]:
     a=time.perf_counter();lines,batches=recognize(rec,alpha,bgr,boxes);rec_ms=(time.perf_counter()-a)*1000
     stats=variants[name];stats["frames"]+=1;stats["boxes"]+=len(boxes)
     stats["det_ms"]+=round(det_ms);stats["rec_ms"]+=round(rec_ms)
     for size,count in batches.items():stats[f"batches_{size}"]+=count
     eval_labels(lines,w,h,stage,gold,labels,stats,known_names)
   for name,stats in variants.items():
    print("FULL_ROI_REPLAY",width,name,dict(stats))
    assert stats["frames"]==len(CASES) and stats["shop_name_total"]==11
if __name__=="__main__":main(Path(sys.argv[1]))
