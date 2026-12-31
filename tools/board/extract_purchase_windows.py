"""Extract short native-resolution windows around visually reviewed candidates.
Only user-provided, hash-pinned footage. No audio or inferred identity labels.
The JSON index records approximate sampling time, not exact touch timestamps.
"""
import hashlib
import json
from pathlib import Path
import subprocess
import sys

SOURCE="a8b1bbccc009645feb87d8008ad8e34e2e36fd4c72cf3b48a28a71bb48b3479b"
# All selected times were reviewed on the pinned 1 fps contact sheets.
# Slot-disappearing candidates show visible gold changes; they are not proof
# of ownership. Preserve ambiguous panel-close candidates as hard cases.
WINDOWS=[
    {"before_second":397,"kind":"panel_closes","slot":None,"visible_gold":[14,13]},
    {"before_second":558,"kind":"slot_disappears","slot":3,"visible_gold":[24,22]},
    {"before_second":598,"kind":"slot_disappears","slot":5,"visible_gold":[27,24]},
    {"before_second":983,"kind":"slot_disappears","slot":4,"visible_gold":[59,56]},
    {"before_second":987,"kind":"slot_disappears_possible_merge","slot":4,"visible_gold":[54,51]},
    {"before_second":1207,"kind":"slot_disappears_possible_merge","slot":5,"visible_gold":[15,11]},
    {"before_second":1310,"kind":"panel_closes","slot":None,"visible_gold":[14,10]},
    {"before_second":1346,"kind":"slot_disappears","slot":1,"visible_gold":[14,12]},
    {"before_second":1706,"kind":"slot_disappears","slot":5,"visible_gold":[27,22]}
]
def digest(path):
    h=hashlib.sha256()
    with path.open("rb") as f:
        for block in iter(lambda:f.read(1024*1024),b""):h.update(block)
    return h.hexdigest()

def main(source,out):
    if source.stat().st_size!=1951853732 or digest(source)!=SOURCE:
        raise SystemExit("Expected pinned original user recording")
    out.mkdir(parents=True,exist_ok=False)
    index=[]
    for window in WINDOWS:
        before=window["before_second"]
        start=before-1
        folder=out/f"t{before:04d}"
        folder.mkdir()
        subprocess.run(["ffmpeg","-nostdin","-hide_banner","-loglevel","error","-ss",str(start),
            "-i",str(source),"-t","4","-an","-vf","fps=4","-frames:v","16","-q:v","2",
            str(folder/"frame-%02d.jpg")],check=True)
        frames=sorted(folder.glob("frame-*.jpg"))
        if len(frames)!=16:raise RuntimeError("Incomplete native window")
        for i,p in enumerate(frames):
            meta=json.loads(subprocess.check_output(["ffprobe","-v","error","-select_streams","v:0",
                "-show_entries","stream=width,height","-of","json",str(p)]))
            if meta["streams"][0]!={"width":1600,"height":720}:
                raise RuntimeError("Unexpected autorotated resolution")
            index.append({"file":str(p.relative_to(out)),"approx_source_second":start+i*.25,
                "candidate_before_second":before,"sha256":digest(p)})
        print("Extracted native window",before,len(frames))
    (out/"frame-index.json").write_text(json.dumps({"schemaVersion":1,"sourceSha256":SOURCE,
        "sampleHz":4,"windows":WINDOWS,"frames":index},indent=2),encoding="utf-8")
if __name__=="__main__":main(Path(sys.argv[1]),Path(sys.argv[2]))
