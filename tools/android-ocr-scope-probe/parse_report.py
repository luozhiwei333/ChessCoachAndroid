"""Whitelist report from isolated complete-schedule / incomplete-scope ART fixture."""
import re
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
    assert set(kv)=={"probe_status"}|{f"probe_line_{i}" for i in range(52)}
    lines=[kv[f"probe_line_{i}"] for i in range(52)]
    it=iter(lines)
    assert next(it)=="FULL_OCR_SCOPE_ART v1 OpenCV=4.5.3 ORT=1.21.1 sdk=35 abi=x86_64 permissions=0"
    assert next(it)=="assets_sha256=PASS count=6 dictionary=18709"
    assert next(it)=="fixture=input_1280x576 det_edge=1088 threads=4 modes=full,scope,scope,full incomplete_scope_only=true guarded_equal_width=true offline_completion_only=true"
    pattern=(r"FRAME id=(b[0-3]_p[0-3]_f[0-2]) mode=(full|scope) planned_groups=(\d{1,4}) planned_lines=(\d{1,4}) "
             r"scoped_lines=(\d{1,4}) kept_lines=(\d{1,4}) skipped_groups=(\d{1,4}) skipped_lines=(\d{1,4}) "
             r"mixed_extras=(\d{1,4}) withheld=(\d{1,4}) lines=(\d{1,4}) batches=(\d{1,4}) max_batch=([1-4]) "
             r"empty=(\d{1,4}) gate85=(\d{1,4}) gate90=(\d{1,4}) det_shape=480x1088 "
             r"det_pre=(\d{1,6}) det_inf=(\d{1,6}) det_post=(\d{1,6}) "
             r"rec_pre=(\d{1,6}) rec_inf=(\d{1,6}) rec_post=(\d{1,6}) "
             r"ort_input=(\d{1,6}) ort_native=(\d{1,6}) ort_output=(\d{1,6}) "
             r"ort_calls=(\d{1,4})/(\d{1,4})/(\d{1,4}) elapsed=(\d{1,6})")
    pp=(r"PARITY scope=(baseline|candidate) id=(b[0-3]_p[0-3]_f[0-2]) compared=(\d{1,4}) candidate_rows=(\d{1,4}) "
        r"plan_equal=(true|false) execution_equal=(true|false) ids_equal=(true|false) text_mismatch=(\d{1,4}) "
        r"box_bit_mismatch=(\d{1,5}) confidence_bit_mismatch=(\d{1,4}) gate_mismatch=(\d{1,4})")
    def parity(scope,identifier,ref,counts,mode):
        m=re.fullmatch(pp,next(it))
        assert m and m[1]==scope and m[2]==identifier
        compared,rows=map(int,m.groups()[2:4])
        assert rows==counts[3] and 0<=compared<=min(ref[3],rows)
        plan,execution,ids=(v=="true" for v in m.groups()[4:7])
        tm,bm,cm,gm=map(int,m.groups()[7:])
        assert 0<=tm<=compared and 0<=bm<=8*compared and 0<=cm<=compared and 0<=gm<=2*compared
        if plan:
            assert ref[:3]==counts[:3]
        same=plan and execution and ids and compared==rows and tm==bm==cm==gm==0
        if same:
            if scope=="candidate" or mode=="full": assert ref[:14]==counts[:14]
            else: assert ref[6]==counts[6] # mixed-group extras retained identically
        return same
    refs={}
    candidate_refs={}
    all_equal=True
    checks=0
    for b,mode in enumerate(("full","scope","scope","full")):
        m=re.fullmatch(r"BLOCK id=b([0-3]) threads=4 mode=(full|scope) engine_load_ms=(\d{1,6})",next(it))
        assert m and int(m[1])==b and m[2]==mode and int(m[3])<=240000
        assert next(it)=="expired_guard=PASS checkpoint=before_bitmap native_calls=0"
        for pos,f in enumerate([0]+([0,1,2] if b<2 else [2,1,0])):
            i=f"b{b}_p{pos}_f{f}"
            m=re.fullmatch(pattern,next(it))
            assert m and m[1]==i and m[2]==mode
            c=list(map(int,m.groups()[2:]))
            pg,pl,sl,kl,sg,skl,me,wh,n,nb,mb,e,g85,g90=c[:14]
            assert 1<=pg<=pl<=3000 and pl<=4*pg
            assert 1<=sl<=kl<=pl and pg==nb+sg and pl==kl+skl
            assert 0<=me<=kl-sl and wh==kl-n and 1<=nb<=kl<=4*nb and mb<=min(4,kl)
            assert 0<=e<=n and 0<=g90<=g85<=n
            assert all(0<=v<=240000 for v in c[14:23]) and 0<=c[-1]<=240000
            assert c[23:26]==[nb,nb,nb]
            if mode=="scope":
                assert n==sl and kl==sl+me and wh==me
            else:
                assert n==pl==kl and sg==skl==wh==0
            if f not in refs:
                assert b==0 and next(it)==f"REFERENCE id={i}"
                refs[f]=c
            else:
                all_equal=parity("baseline",i,refs[f],c,mode) and all_equal
                checks+=1
            if mode=="scope":
                if f not in candidate_refs:
                    assert b==1 and next(it)==f"CANDIDATE_REFERENCE id={i}"
                    candidate_refs[f]=c
                else:
                    all_equal=parity("candidate",i,candidate_refs[f],c,mode) and all_equal
                    checks+=1
    assert set(refs)==set(candidate_refs)=={0,1,2} and checks==18
    if all_equal:
        assert codes==["INSTRUMENTATION_CODE: -1"] and kv["probe_status"]=="PASS" and next(it)=="RESULT=PASS"
    else:
        assert codes==["INSTRUMENTATION_CODE: 0"] and kv["probe_status"]=="FAIL" and next(it)=="RESULT=FAIL stage=profile_bit_parity"
    assert next(it,None) is None
    print("\n".join(lines))
    print("SCOPE_CONTRACT read_only_subset=true omitted_or_out_of_scope=UNKNOWN full_frame_publish=false")
    assert all_equal,"Valid anonymous report indicates schedule or output parity mismatch"
    print("FULL_OCR_SCOPE_ANDROID_ART_X86_64 PASS calls=16 measured=12 parity_checks=18")
if __name__=="__main__":
    parse(Path(sys.argv[1]).read_text().splitlines())
