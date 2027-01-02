"""Validate anonymous ARM local-image report, not hardware identity or live performance proof."""
import re
from statistics import median

def _parse(lines):
    assert len(lines)==42
    it=iter(lines)
    assert re.fullmatch(r"ARM_FULL_OCR_BENCH_V1 sdk=(?:3[5-9]|[4-9][0-9]) abi=arm64-v8a permissions=0",next(it))
    assert next(it)=="assets_sha256=PASS count=3 dictionary=18709"
    assert next(it)=="fixture=input_1280x576 det_edge=1088 threads=4 spinning=default,off,off,default offline_completion_only=true"
    pattern=(r"FRAME id=(b[0-3]_p[0-2]) lines=(\d{1,4}) batches=(\d{1,4}) max_batch=([1-4]) "
             r"empty=(\d{1,4}) gate85=(\d{1,4}) gate90=(\d{1,4}) det_shape=480x1088 "
             r"det_pre=(\d{1,6}) det_inf=(\d{1,6}) det_post=(\d{1,6}) "
             r"rec_pre=(\d{1,6}) rec_inf=(\d{1,6}) rec_post=(\d{1,6}) "
             r"ort_input=(\d{1,6}) ort_native=(\d{1,6}) ort_output=(\d{1,6}) "
             r"ort_calls=(\d{1,4})/(\d{1,4})/(\d{1,4}) elapsed=(\d{1,6})")
    parity_pattern=(r"PARITY scope=(baseline|candidate) id=(b[0-3]_p[0-2]) lines_a=(\d{1,4}) lines_b=(\d{1,4}) "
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
    ref=None
    candidate_ref=None
    default=[]
    off=[]
    all_equal=True
    checks=0
    for block,disabled in enumerate((False,True,True,False)):
        load=re.fullmatch(r"BLOCK id=b([0-3]) threads=4 spinning=(default|off) config_verified=true engine_load_ms=(\d{1,6})",next(it))
        assert load and int(load[1])==block and load[2]==("off" if disabled else "default") and int(load[3])<=120000
        assert next(it)=="expired_guard=PASS checkpoint=before_bitmap native_calls=0"
        for position in range(3):
            identifier=f"b{block}_p{position}"
            m=re.fullmatch(pattern,next(it))
            assert m and m[1]==identifier
            counts=list(map(int,m.groups()[1:]))
            n,b,mb,e,g85,g90=counts[:6]
            assert 1<=n<=3000 and 1<=b<=n<=4*b and mb<=min(4,n)
            assert 0<=e<=n and 0<=g90<=g85<=n
            assert all(0<=v<=120000 for v in counts[6:15]) and 0<=counts[-1]<=120000
            assert counts[15:18]==[b,b,b]
            if position:
                (off if disabled else default).append(counts[-1])
            if ref is None:
                assert block==0 and position==0 and next(it)==f"REFERENCE id={identifier}"
                ref=counts
            else:
                all_equal=parity("baseline",identifier,ref,counts) and all_equal
                checks+=1
            if disabled:
                if candidate_ref is None:
                    assert block==1 and position==0 and next(it)==f"CANDIDATE_REFERENCE id={identifier}"
                    candidate_ref=counts
                else:
                    all_equal=parity("candidate",identifier,candidate_ref,counts) and all_equal
                    checks+=1
    assert len(default)==len(off)==4 and checks==16
    if all_equal:
        assert next(it)=="RESULT=PASS calls=12 measured=8 parity_checks=16 NO_DEPLOYMENT"
    else:
        assert next(it)=="RESULT=FAIL stage=profile_bit_parity NO_DEPLOYMENT"
    assert next(it,None) is None
    result={"parity_pass":all_equal,"scope":"reported_local_image_offline_only","calls":12,"measured":8,"parity_checks":16}
    # Timings are meaningful only when exact parity survives the whole report.
    if all_equal:
        result.update(default_ms=default,off_ms=off,default_median_ms=median(default),off_median_ms=median(off))
    return result

def parse(raw):
    if len(raw)>65536:
        raise ValueError("oversized report")
    try:
        return _parse(raw.splitlines())
    except (AssertionError, StopIteration, ValueError, IndexError) as error:
        raise ValueError("incomplete or contradictory anonymous report") from error

if __name__=="__main__":
    import json,sys
    print(json.dumps(parse(sys.stdin.read())))
