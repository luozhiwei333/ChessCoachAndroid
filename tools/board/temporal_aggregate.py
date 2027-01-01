"""Three adjacent-frame feature consensus. Offline experiment only."""
import numpy as np


def align_to_current(current, prior):
    """Fixed search inside base descriptor, with no circular wrap."""
    a=current[0][2:22,4:20]
    a=a-a.mean(axis=(0,1),keepdims=True)
    best=(-np.inf, 0, 0)
    for dy in range(-2,3):
        for dx in range(-4,5):
            b=prior[0][2+dy:22+dy,4+dx:20+dx]
            b=b-b.mean(axis=(0,1),keepdims=True)
            denom=np.sqrt((a*a).sum()*(b*b).sum())
            score=float((a*b).sum()/max(denom,1e-8))
            if score>best[0] or (score==best[0] and abs(dx)+abs(dy)<abs(best[1])+abs(best[2])):
                best=(score,dy,dx)
    if not np.isfinite(best[0]) or best[0]<.50:
        return None
    _,dy,dx=best
    rows=np.clip(np.arange(24)+dy,0,23)
    cols=np.clip(np.arange(24)+dx,0,23)
    return tuple(p[rows[:,None],cols] for p in prior)


def median_features(current, priors):
    """Require exactly two earlier crops; no padding missing observations."""
    if len(priors)!=2 or any(p is None for p in (current,*priors)):
        return None
    aligned=[align_to_current(current,p) for p in priors]
    if any(p is None for p in aligned):
        return None
    return tuple(np.median(np.stack((current[i],aligned[0][i],aligned[1][i])),axis=0)
                 for i in range(len(current)))
