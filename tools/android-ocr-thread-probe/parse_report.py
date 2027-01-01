"""Allowlist-only anonymous report parser for the isolated thread-profile probe."""
import re
import statistics
import sys
from pathlib import Path

def parse(raw):
    codes=[line for line in raw if line.startswith("INSTRUMENTATION_CODE:")]
    kv={}
    for line in raw:
        if line.startswith("INSTRUMENTATION_RESULT: probe_"):
            key,value=line.removeprefix("INSTRUMENTATION_RESULT: ").split("=",1)
            assert key not in kv
            kv[key]=value
    # 3 initial lines, 40 common block lines, 8 candidate checks, 1 result.
    assert set(kv)=={"probe_status"}|{f"probe_line_{i}" for i in range(52)}
    lines=[kv[f"probe_line_{i}"] for i in range(52)]
    it=iter(lines)
    assert next(it)=="FULL_OCR_THREAD_ART v1 OpenCV=4.5.3 ORT=1.21.1 sdk=35 abi=x86_64 permissions=0"
    assert next(it)=="assets_sha256=PASS count=6 dictionary=18709"
    assert next(it)=="fixture=input_1280x576 det_edge=1088 profiles=4,2,2,4 guarded_equal_width=true offline_completion_only=true"
    pattern=(r"FRAME id=(b[0-3]_p[0-3]_f[0-2]) lines=(\d{1,4}) batches=(\d{1,4}) max_batch=([1-4]) "
             r"empty=(\d{1,4}) gate85=(\d{1,4}) gate90=(\d{1,4}) det_shape=480x1088 "
             r"det_pre=(\d{1,6}) det_inf=(\d{1,6}) det_post=(\d{1,6}) "
             r"rec_pre=(\d{1,6}) rec_inf=(\d{1,6}) rec_post=(\d{1,6}) "
             r"ort_input=(\d{1,6}) ort_native=(\d{1,6}) ort_output=(\d{1,6}) "
             r"ort_calls=(\d{1,4})/(\d{1,4})/(\d{1,4}) elapsed=(\d{1,6})")
    parity_pattern=(r"PARITY scope=(baseline|candidate) id=(b[0-3]_p[0-3]_f[0-2]) lines_a=(\d{1,4}) lines_b=(\d{1,4}) "
                    r"text_mismatch=(\d{1,4}) box_bit_mismatch=(\d{1,5}) confidence_bit_mismatch=(\d{1,4}) "
                    r"gate_mismatch=(\d{1,4}) shapes_equal=(true|false)")
    def parity(scope,identifier,ref,counts):
        m=re.fullmatch(parity_pattern,next(it))
        assert m and m[1]==scope and m[2]==identifier
        a,b,tm,bm,cm,gm=map(int,m.groups()[2:8])
        assert (a,b)==(ref[0],counts[0])
        bound=min(a,b)
        assert 0<=tm<=bound and 0<=bm<=8*bound and 0<=cm<=bound and 0<=gm<=2*bound
        same=(a==b and tm==bm==cm==gm==0 and m[9]=="true")
        if same:
            assert ref[:6]==counts[:6]
        return same
    refs={}
    candidate_refs={}
    observations={}
    all_equal=True
    parity_checks=0
    for block,threads in enumerate((4,2,2,4)):
        load=re.fullmatch(r"BLOCK id=b([0-3]) threads=([24]) engine_load_ms=(\d{1,6})",next(it))
        assert load and int(load[1])==block and int(load[2])==threads and int(load[3])<=240000
        assert next(it)=="expired_guard=PASS checkpoint=before_bitmap native_calls=0"
        order=[0]+([0,1,2] if block<2 else [2,1,0])
        for position,frame in enumerate(order):
            identifier=f"b{block}_p{position}_f{frame}"
            m=re.fullmatch(pattern,next(it))
            assert m and m[1]==identifier
            counts=list(map(int,m.groups()[1:]))
            n,b,mb,e,g85,g90=counts[:6]
            assert 1<=n<=3000 and 1<=b<=n<=4*b and mb<=min(4,n)
            assert 0<=e<=n and 0<=g90<=g85<=n
            assert all(0<=v<=240000 for v in counts[6:15]) and 0<=counts[-1]<=240000
            assert counts[15:18]==[b,b,b]
            if position:
                assert (block,frame) not in observations
                observations[block,frame]=counts
            if frame not in refs:
                assert block==0 and next(it)==f"REFERENCE id={identifier}"
                refs[frame]=counts
            else:
                all_equal=parity("baseline",identifier,refs[frame],counts) and all_equal
                parity_checks+=1
            if threads==2:
                if frame not in candidate_refs:
                    assert block==1 and next(it)==f"CANDIDATE_REFERENCE id={identifier}"
                    candidate_refs[frame]=counts
                else:
                    all_equal=parity("candidate",identifier,candidate_refs[frame],counts) and all_equal
                    parity_checks+=1
    assert set(refs)==set(candidate_refs)=={0,1,2} and len(observations)==12 and parity_checks==18
    if all_equal:
        assert codes==["INSTRUMENTATION_CODE: -1"] and kv["probe_status"]=="PASS" and next(it)=="RESULT=PASS"
    else:
        assert codes==["INSTRUMENTATION_CODE: 0"] and kv["probe_status"]=="FAIL" and next(it)=="RESULT=FAIL stage=profile_bit_parity"
    assert next(it,None) is None
    # No raw/partial report printed until all fields have passed exact grammars.
    print("\n".join(lines))
    assert all_equal, "Valid anonymous report indicates profile parity mismatch; timings not compared"
    fields={"det_pre":6,"det_inf":7,"det_post":8,"rec_pre":9,"rec_inf":10,"rec_post":11,
            "ort_input":12,"ort_native":13,"ort_output":14,"elapsed":18}
    for name,col in fields.items():
        baseline=[observations[b,f][col] for b in (0,3) for f in range(3)]
        candidate=[observations[b,f][col] for b in (1,2) for f in range(3)]
        delta=[observations[b,f][col]-observations[a,f][col] for a,b in ((0,1),(3,2)) for f in range(3)]
        print(f"MEDIAN phase={name} baseline4_ms={statistics.median(baseline):.1f} candidate2_ms={statistics.median(candidate):.1f} paired_2_minus_4_ms={statistics.median(delta):.1f}")
    print("FULL_OCR_THREAD_ANDROID_ART_X86_64 PASS runs=16 measured=12 parity_checks=18")

if __name__=="__main__":
    parse(Path(sys.argv[1]).read_text().splitlines())
