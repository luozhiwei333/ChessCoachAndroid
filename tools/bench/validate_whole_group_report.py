"""Fail-closed anonymous result whitelist; print only verified numeric summaries."""
import json
import sys
from pathlib import Path

def validate(lines,status):
    assert len(lines)==2 and status in (0,1), "Incomplete replay or unexpected failure"
    reports=[]
    failures=False
    mismatch={"request_signature_mismatch","winner_index_mismatch","winner_probability_bits_mismatch",
              "text_mismatch","confidence_bits_mismatch","gate_mismatch","per_frame_scoped_field_mismatch","per_frame_full_field_mismatch"}
    base_cost={"batches","lines","raw_crop_pixels","normalized_pixels"}
    def bounded(value,cap):
        assert type(value) is int and 0<=value<=cap
    def field_stats(d):
        expected={"stage":11,"gold":9,"purchase_anchor":9,"shop_name":11,"shop_price":11}
        expectedkeys={"closed_frames","closed_known_shop_label"}
        for k,n in expected.items():
            expectedkeys.update(k+"_"+suffix for suffix in ("total","agree","wrong","conflict","missing"))
            assert d.get(k+"_total")==n
            assert sum(d.get(k+"_"+suffix,0) for suffix in ("agree","wrong","conflict","missing"))==n
        assert set(d)<=expectedkeys
        for v in d.values(): bounded(v,11)
        assert d.get("closed_frames")==2
        bounded(d.get("closed_known_shop_label"),2)
    for width,line in zip((1280,1600),lines):
        r=json.loads(line)
        assert set(r)=={"width","schedule","fields"} and r["width"]==width
        d=r["schedule"]
        keys={prefix+"_"+k for prefix in ("full","kept","skipped") for k in base_cost}
        other={"frames","scoped_lines","mixed_group_extra_lines","retained_rows_compared"}
        assert keys|other<=set(d)<=keys|other|mismatch
        for v in d.values(): bounded(v,100_000_000_000)
        assert d["frames"]==11
        for k in base_cost: assert d["full_"+k]==d["kept_"+k]+d["skipped_"+k]
        assert d["scoped_lines"]+d["mixed_group_extra_lines"]==d["kept_lines"]==d["retained_rows_compared"]
        assert 0<d["scoped_lines"]<=d["kept_lines"]<=d["full_lines"]<=33000
        assert 0<d["full_batches"]<=d["full_lines"]<=4*d["full_batches"]
        assert 0<d["kept_batches"]<=d["kept_lines"]<=4*d["kept_batches"]
        for k in mismatch:
            bounded(d.get(k,0),11 if k.startswith("per_frame") else d["kept_lines"])
        assert set(r["fields"])=={"full","full_scoped","subset"}
        for f in r["fields"].values(): field_stats(f)
        if not d.get("per_frame_scoped_field_mismatch",0): assert r["fields"]["full_scoped"]==r["fields"]["subset"]
        if not d.get("per_frame_full_field_mismatch",0): assert r["fields"]["full"]==r["fields"]["subset"]
        failures=failures or any(d.get(k,0) for k in mismatch)
        reports.append(r)
    assert status==int(failures)
    for r in reports: print(json.dumps(r,sort_keys=True))
    print("SCOPE_CONTRACT read_only_subset=true omitted_or_out_of_scope=UNKNOWN full_frame_publish=false")
    assert not failures,"Strict whole-group replay mismatch; negative evidence retained"
    print("OFFLINE_WHOLE_GROUP_SCOPE PASS frames=22")

if __name__=="__main__":
    validate(Path(sys.argv[1]).read_text().splitlines(),int(sys.argv[2]))
