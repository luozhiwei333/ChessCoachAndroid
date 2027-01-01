"""Exact-width grouped recognition vs singleton; pinned recording, no images/text output."""
import hashlib, math, time, sys
from collections import defaultdict, Counter
from pathlib import Path
from zipfile import ZipFile
import cv2, numpy as np, onnxruntime as ort, yaml
from score_shop_ocr import ARCHIVE, CASES, crop, scaled_image

def tensor(bgr):
    h,w=bgr.shape[:2]
    rgb=cv2.resize(bgr,(min(3200,math.ceil(48*w/h)),48),interpolation=cv2.INTER_LINEAR)[:,:,::-1]
    return np.ascontiguousarray((rgb.astype(np.float32)/127.5-1).transpose(2,0,1))

def ctc(rows,alphabet):
    s=[];p=[];last=-1
    for row in rows:
        idx=int(row.argmax())
        if idx and idx!=last and idx<=len(alphabet): s.append(alphabet[idx-1]);p.append(float(row[idx]))
        last=idx
    return ''.join(s),sum(p)/len(p) if p else 0.0

def run(sess, batch, alphabet):
    started=time.perf_counter()
    out=sess.run(None,{sess.get_inputs()[0].name:np.stack(batch)})[0]
    elapsed=(time.perf_counter()-started)*1000
    if len(out)!=len(batch): raise RuntimeError('batch output shape mismatch')
    return [ctc(r,alphabet) for r in out],elapsed

def main(p):
    if hashlib.sha256(p.read_bytes()).hexdigest()!=ARCHIVE: raise RuntimeError('archive hash mismatch')
    rec=Path('app/src/main/assets/models/rec')
    alphabet=yaml.safe_load((rec/'inference.yml').read_text(encoding='utf8'))['PostProcess']['character_dict']
    if alphabet[-1]!=' ': alphabet.append(' ')
    opts=ort.SessionOptions();opts.intra_op_num_threads=4
    sess=ort.InferenceSession(str(rec/'inference.onnx'),opts,providers=['CPUExecutionProvider'])
    with ZipFile(p) as z:
        for width in (1600,1280,640):
            counts=Counter();sizes=Counter();maxdiff=base_ms=batch_ms=0.
            for folder,n,kind,slots in CASES:
                im=scaled_image(z,folder,n,width)
                ts=[tensor(crop(im,width,k,f)) for k in range(5) for f in ('name','price')]
                groups=defaultdict(list)
                for k,t in enumerate(ts): groups[t.shape[-1]].append(k)
                base={};batched={}
                if not counts['lines']:
                    for ids in groups.values():
                        run(sess,[ts[ids[0]]],alphabet)
                        run(sess,[ts[i] for i in ids[:4]],alphabet)
                for k,t in enumerate(ts):
                    d,ms=run(sess,[t],alphabet);base[k]=d[0];base_ms+=ms
                for ids in groups.values():
                    for pos in range(0,len(ids),4):
                        group=ids[pos:pos+4];sizes[len(group)]+=1
                        d,ms=run(sess,[ts[i] for i in group],alphabet);batch_ms+=ms
                        batched.update(zip(group,d))
                for k,(text,c) in base.items():
                    text2,c2=batched[k];counts['lines']+=1
                    counts['text_changed']+=int(text!=text2)
                    maxdiff=max(maxdiff,abs(c-c2))
                    for cut in (.85,.90):
                        counts[f'gate{cut}_changed']+=int((cut<=c<=1)!=(cut<=c2<=1))
                    label=slots[k//2]
                    if label is not None:
                        expected=label[0] if k%2==0 else str(label[1])
                        for mode,t,conf in [('single',text,c),('batch',text2,c2)]:
                            value=''.join(t.split())
                            counts[mode+'_agree' if .90<=conf<=1 and value==expected else mode+'_wrong' if .90<=conf<=1 else mode+'_unknown']+=1
            print('SAME_WIDTH_BATCH',width,dict(counts),'groups',dict(sizes),f'max_conf_delta={maxdiff:.8f} singleton_inference_ms={base_ms:.1f} grouped_inference_ms={batch_ms:.1f}')
            if counts['lines'] != len(CASES)*10: raise RuntimeError('incomplete crop coverage')
if __name__=='__main__': main(Path(sys.argv[1]))
