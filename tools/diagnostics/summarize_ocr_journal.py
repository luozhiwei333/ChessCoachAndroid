#!/usr/bin/env python3
"""Summarize bounded, privacy-minimal ChessCoach JSONL diagnostics offline.

No OCR strings, timestamps, identifiers, coordinates, or unknown codes are
returned. Events do not carry frame IDs and the journal is a retained suffix;
never infer a per-frame publication rate or join independently sampled phases.
"""
import argparse
from collections import Counter
import json
import math
from pathlib import Path
import re

MAX_BYTES = 524288
CATEGORIES = {"LIFECYCLE","CAPTURE","OBSERVATION","NETWORK","DECISION","EXECUTION","VERIFICATION","SAFETY"}
OUTCOMES = {"STARTED","SUCCEEDED","REJECTED","FAILED","STOPPED","UNKNOWN"}
EVENT_KEYS = {"timestampEpochMs","category","outcome","reasonCode","frameAgeMs","confidencePermille","actionType","durationMs"}
REASON = re.compile(r"[a-z][a-z0-9_]{0,63}")
ABORT_CHECKPOINTS = frozenset("""
before_local_vision before_board_vision before_board_detection before_board_tracking before_board_scan before_board_diagnostics
before_bitmap before_detection before_detection_inference before_detection_native before_detection_output before_detection_postprocess
after_detection before_crop_batch before_crop before_recognition before_recognition_inference before_recognition_native before_recognition_output
before_recognition_decode after_recognition after_all_batches before_parse before_upscale before_mlkit_input before_mlkit_native before_mlkit_output after_mlkit_output unknown
""".split())
REJECTIONS = {"ocr_budget_exhausted","ocr_context_changed","ocr_clock_invalid","capture_frame_expired"}
PAIRS = {"invalid","context","timing","round_unknown","round_changed","row","balance","partial","complete"}

def integer(v, maximum=2**63-1):
    return type(v) is int and 0 <= v <= maximum

def require(ok):
    if not ok:
        raise ValueError("Invalid or unsupported diagnostic report")

def object_line(line):
    def unique(pairs):
        result={}
        for key,value in pairs:
            require(key not in result)
            result[key]=value
        return result
    out=json.loads(line, object_pairs_hook=unique)
    require(isinstance(out, dict))
    return out

def distribution(values):
    if not values:
        return {"samples":0}
    a=sorted(values)
    def rank(p):
        return a[math.ceil(len(a)*p)-1]
    return {"samples":len(a),"p50_ms":rank(.50),"p90_ms":rank(.90),"max_ms":a[-1]}

def summarize(data):
    require(isinstance(data, bytes) and len(data)<=MAX_BYTES)
    lines=[x for x in data.decode("utf-8").splitlines() if x.strip()]
    require(1<=len(lines)<=5001)
    header=object_line(lines[0])
    require(type(header.get("schemaVersion")) is int and header.get("schemaVersion")==1)
    if header=={"schemaVersion":1,"kind":"header"}:
        retained={"kind":"journal_suffix","dropped_events":None}
    else:
        require(set(header)=={"schemaVersion","droppedEvents"} and integer(header["droppedEvents"]))
        retained={"kind":"buffer_snapshot","dropped_events":header["droppedEvents"]}
    published=[]
    publication_count=0
    rejects=Counter()
    rejected_ages={name:[] for name in sorted(REJECTIONS)}
    checkpoints=Counter()
    pairs=Counter()
    shop_probe_ages=[]
    shop_pair_times=[]
    profiles={"balanced_calls":{"input":[],"native":[],"output":[]},
              "incomplete_calls":{"input":[],"native":[],"output":[]},
              "clamped_counts_balance_unknown":{"input":[],"native":[],"output":[]}}
    ort_event_count=Counter()
    ort_saturated=Counter()
    phase_samples={"pre":[],"det":[],"rec":[],"rest":[]}
    partial_samples={"det":[],"pre":[],"inference":[],"post":[]}
    partial_batches=[]
    completed_timing_samples=partial_timing_samples=0
    saturated_timing_samples=0
    batches=[]
    bitmap_last=None
    bitmap_events=0
    ignored=0
    for line in lines[1:]:
        e=object_line(line)
        require(set(e)<=EVENT_KEYS and {"timestampEpochMs","category","outcome"}<=set(e))
        require(integer(e["timestampEpochMs"]) and isinstance(e["category"],str) and e["category"] in CATEGORIES and isinstance(e["outcome"],str) and e["outcome"] in OUTCOMES)
        for key in ("frameAgeMs","durationMs"):
            require(key not in e or integer(e[key]))
        require("confidencePermille" not in e or integer(e["confidencePermille"],1000))
        require("actionType" not in e or (isinstance(e["actionType"],str) and len(e["actionType"])<=64))
        code=e.get("reasonCode")
        require(code is None or (isinstance(code,str) and REASON.fullmatch(code)))
        age=e.get("frameAgeMs")
        kind,out=e["category"],e["outcome"]
        if kind=="OBSERVATION" and out=="SUCCEEDED" and code=="frame_published":
            publication_count+=1
            if age is not None:
                published.append(age)
            continue
        if kind=="OBSERVATION" and out=="REJECTED" and code in REJECTIONS:
            rejects[code]+=1
            if age is not None:
                rejected_ages[code].append(age)
            continue
        if kind=="OBSERVATION" and out=="UNKNOWN" and code is not None:
            if code.startswith("ocr_abort_"):
                cp=code.removeprefix("ocr_abort_")
                require(cp in ABORT_CHECKPOINTS)
                checkpoints[cp]+=1
                continue
            m=re.fullmatch(r"ocr_ort_i(\d{1,4})_n(\d{1,4})_o(\d{1,4})_a(\d{1,3})_b(\d{1,3})_c(\d{1,3})",code)
            if m:
                i,n,o,a,b,c=map(int,m.groups())
                require(1<=a<=999 and 0<=c<=b<=a)
                status=("clamped_counts_balance_unknown" if a==b==c==999 else
                        "balanced_calls" if a==b==c else "incomplete_calls")
                ort_event_count[status]+=1
                # 9999 and 999 are upper-clamped; exact values are not known.
                if 9999 in (i,n,o) or 999 in (a,b,c):
                    ort_saturated[status]+=1
                else:
                    for label,value,count in (("input",i,a),("native",n,b),("output",o,c)):
                        if count:
                            profiles[status][label].append(value)
                continue
            m=re.fullmatch(r"ocr_pre_(\d{1,4})_det_(\d{1,4})_rec_(\d{1,4})_rest_(\d{1,4})",code)
            if m:
                completed_timing_samples+=1
                v=list(map(int,m.groups()))
                if 9999 in v:
                    saturated_timing_samples+=1
                else:
                    for key,x in zip(phase_samples,v):
                        # A zero det/rec field can mean the fallback engine did not measure that phase.
                        if key not in ("det","rec") or x>0:
                            phase_samples[key].append(x)
                continue
            m=re.fullmatch(r"ocr_partial_d(x|\d{1,4})_p(\d{1,4})_i(\d{1,4})_o(\d{1,4})_b(\d{1,3})",code)
            if m:
                partial_timing_samples+=1
                det,pre,inf,post,b=m.groups()
                values=[None if det=="x" else int(det),int(pre),int(inf),int(post)]
                if 9999 in values or int(b)==999:
                    saturated_timing_samples+=1
                else:
                    for key,x in zip(partial_samples,values):
                        # Without a completed batch, zero recognition timing may mean unstarted.
                        if x is not None and (key=="det" or x>0 or int(b)>0):
                            partial_samples[key].append(x)
                    partial_batches.append(int(b))
                continue
            m=re.fullmatch(r"ocr_batch_l(\d{1,3})_b(\d{1,3})_m([0-4])",code)
            if m:
                line_count,batch_count,max_batch=map(int,m.groups())
                if line_count<999 and batch_count<999:
                    batches.append((line_count,batch_count,max_batch))
                continue
            if code=="shop_probe_duration":
                if age is not None:
                    shop_probe_ages.append(age)
                continue
            m=re.fullmatch(r"shop_pair_ms_(\d{1,4})",code)
            if m:
                require(int(m[1])<=6000)
                if int(m[1])<6000:
                    shop_pair_times.append(int(m[1]))
                continue
            m=re.fullmatch(r"shop_pair_(\w+)_([0-5])",code)
            if m and m[1] in PAIRS:
                pairs[m[1]]+=1
                continue
        if kind=="CAPTURE" and out=="UNKNOWN" and code is not None:
            m=re.fullmatch(r"capture_bitmap_n(\d{1,4})_avg(\d{1,4})_max(\d{1,4})_a(\d{1,4})",code)
            if m:
                n,avg,mx,a=map(int,m.groups())
                require(1<=n and 0<=a<=n and avg<=mx)
                bitmap_events+=1
                bitmap_last={"converted":n,"avg_ms":avg,"max_ms":mx,"alpha_readbacks":a,"may_be_saturated":9999 in (n,avg,mx,a)}
                continue
        ignored+=1
    return {"schema_version":1,"retention":retained,"event_count":len(lines)-1,"unclassified_events":ignored,
        "publication":{"published_events":publication_count,"post_decision_age":distribution(published),
            "post_decision_age_over_1500_samples":sum(x>1500 for x in published),
            "rejection_events":dict(sorted(rejects.items())),
            "rejected_age_samples":{k:distribution(v) for k,v in rejected_ages.items() if v}},
        "abort_checkpoint_events":dict(sorted(checkpoints.items())),
        "ort_samples":{status:{"events":ort_event_count[status],"saturated_events":ort_saturated[status],
            "returned_phase_ms":{label:distribution(v) for label,v in values.items()}} for status,values in profiles.items()},
        "sampled_full_path":{"events":completed_timing_samples,"durations":{k:distribution(v) for k,v in phase_samples.items()}},
        "sampled_abort_partial":{"events":partial_timing_samples,"durations":{k:distribution(v) for k,v in partial_samples.items()},
            "complete_batches_total_observed":sum(partial_batches),"complete_batch_samples":len(partial_batches)},
        "saturated_full_or_partial_timing_events":saturated_timing_samples,
        "batch_metadata":{"unsaturated_events":len(batches),"max_batch_histogram":dict(sorted(Counter(str(x[2]) for x in batches).items()))},
        "read_only_probe":{"frame_duration_age":distribution(shop_probe_ages),"pair_elapsed":distribution(shop_pair_times),
            "pair_outcome_events":dict(sorted(pairs.items()))},
        "capture_conversion":{"cumulative_snapshot_events":bitmap_events,"last_reported_snapshot":bitmap_last},
        "limitations":["Counts are journal events, not unique frames, requests or an overall publication rate.",
            "Publication age is sampled after the decision; an age over 1500 is not alone proof of a gate violation.",
            "ORT balanced calls may belong to an aborted or retry pass; no cross-event frame/phase joins are inferred.",
            "Zero full-path detector/recognizer timings may be unmeasured; partial zero recognition timings with no completed batches are ambiguous and excluded.",
            "Missing or saturated values are not treated as zero duration.",
            "Local probe outcomes are read-only checks, not purchase or possession verification."]}

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("report",type=Path)
    args=parser.parse_args()
    try:
        with args.report.open("rb") as stream:
            data=stream.read(MAX_BYTES+1)
        result=summarize(data)
    except (OSError,UnicodeError,ValueError,TypeError,KeyError):
        raise SystemExit("Invalid or unsupported diagnostic report; no data printed")
    print(json.dumps(result,ensure_ascii=False,indent=2,sort_keys=True))

if __name__=="__main__":
    main()
