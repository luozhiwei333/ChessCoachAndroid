"""Native 8Hz replay windows for two reviewed target-purchase candidate leads.

All samples are from one hash-pinned user recording. Timing is approximate
frame sampling, not verified touch time, identity, ownership, or action.
"""
import argparse
import json
from pathlib import Path
import subprocess

from extract_purchase_windows import SOURCE,digest

SOURCE_SIZE=1951853732
HZ=8
PRIMARY={"before_second":1194,"start":1193.5,"end":1196.5,
         "label":"巴德","status":"uncertain_new_bench_appearance"}
SECONDARY={"before_second":1057,"start":1056.5,"end":1059.0,
           "label":"巴德/加里奥/other","status":"ambiguous_panel_close"}


def main(source,out,secondary=False):
    if source.stat().st_size!=SOURCE_SIZE or digest(source)!=SOURCE:
        raise SystemExit("Expected pinned original recording")
    out.mkdir(parents=True,exist_ok=False)
    windows=[PRIMARY]+([SECONDARY] if secondary else [])
    index=[]
    for w in windows:
        start,end=w["start"],w["end"]
        count=int(round((end-start)*HZ))
        folder=out/f"t{w['before_second']:04d}"
        folder.mkdir()
        subprocess.run(["ffmpeg","-nostdin","-hide_banner","-loglevel","error",
                        "-ss",str(start),"-i",str(source),"-t",str(end-start),
                        "-an","-vf",f"fps={HZ}","-frames:v",str(count),"-q:v","2",
                        str(folder/"frame-%02d.jpg")],check=True)
        frames=sorted(folder.glob("frame-*.jpg"))
        if len(frames)!=count:
            raise RuntimeError("Incomplete target window")
        for i,p in enumerate(frames):
            info=json.loads(subprocess.check_output([
                "ffprobe","-v","error","-select_streams","v:0","-show_entries",
                "stream=width,height","-of","json",str(p)]))
            if info["streams"]!=[{"width":1600,"height":720}]:
                raise RuntimeError("Unexpected native frame dimensions")
            index.append({"file":str(p.relative_to(out)),
                          "approx_source_second":start+i/HZ,
                          "candidate_before_second":w["before_second"],
                          "sha256":digest(p)})
        print("Extracted",w["before_second"],count,"native frames, uncertain lead")
    (out/"frame-index.json").write_text(json.dumps({
        "schemaVersion":1,"sourceSha256":SOURCE,"sourceSize":SOURCE_SIZE,
        "sampleHz":HZ,"windows":windows,"frames":index,
        "scope":"offline lead review only; no inferred identities or ownership"},
        ensure_ascii=False,indent=2)+"\n",encoding="utf-8")


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("source",type=Path)
    parser.add_argument("out",type=Path)
    parser.add_argument("--secondary",action="store_true")
    args=parser.parse_args()
    main(args.source,args.out,args.secondary)
