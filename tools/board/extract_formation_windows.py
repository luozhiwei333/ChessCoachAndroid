"""Extract hash-pinned native candidate frames for manual formation/outcome labels.
The times are heuristic video anchors, not verified start/end events or outcomes.
No audio, game resources, inferred identity or output images are committed.
"""
import hashlib
import json
from pathlib import Path
import subprocess
import sys
from extract_purchase_windows import SOURCE, digest

WINDOWS=[
 (190,196,223),(261,267,293),(333,339,365),(426,431,444),(493,499,526),
 (606,612,639),(699,705,730),(766,772,798),(863,868,895),(932,938,964),
 (1047,1052,1079),(1146,1152,1178),(1219,1225,1251),(1318,1324,1350),
 (1387,1393,1419),(1504,1510,1536),(1574,1580,1606),(1645,1651,1677),
 (1732,1738,1764),(1803,1808,1835),(1864,1869,1877),(1911,1917,1926)
]
OBSCURED={261,606,1047,1219,1504}
EARLY_TAIL={426,1864}

def main(source,out):
    if source.stat().st_size!=1951853732 or digest(source)!=SOURCE:
        raise SystemExit("Expected pinned original user recording")
    out.mkdir(parents=True,exist_ok=False)
    index=[]
    windows=[]
    for s,c,e in WINDOWS:
        folder=out/f"t{s:04d}";folder.mkdir()
        anchors=[("pre",1317 if s==1318 else s-3),("before_long_timer",c-1),
            ("long_timer",c),("early_motion",c+1),("tail_before",e-1),("tail_after",e+4)]
        windows.append({"short_timer_candidate":s,"long_timer_candidate":c,
            "low_timer_candidate":e,"pre_open_occlusion_review":s in OBSCURED,
            "early_tail_uncertain":s in EARLY_TAIL,
            "round_outcome":None,"formation_identity":None})
        for role,sec in anchors:
            file=folder/f"{role}-{sec:04d}.jpg"
            subprocess.run(["ffmpeg","-nostdin","-hide_banner","-loglevel","error","-ss",str(sec),
                "-i",str(source),"-map","0:v:0","-an","-frames:v","1","-q:v","2",str(file)],check=True)
            if not file.is_file():raise RuntimeError("Missing native candidate frame")
            meta=json.loads(subprocess.check_output(["ffprobe","-v","error","-select_streams","v:0",
                "-show_entries","stream=width,height","-of","json",str(file)]))
            if meta["streams"][0]!={"width":1600,"height":720}:
                raise RuntimeError("Unexpected autorotated resolution")
            index.append({"file":str(file.relative_to(out)),"approx_source_second":sec,
                "candidate":s,"anchor":role,"sha256":digest(file)})
        print("Native heuristic candidate",s,len(anchors))
    assert len(index)==22*6
    (out/"frame-index.json").write_text(json.dumps({"schemaVersion":1,"sourceSha256":SOURCE,
        "windows":windows,"frames":index},indent=2),encoding="utf-8")
if __name__=="__main__":main(Path(sys.argv[1]),Path(sys.argv[2]))
