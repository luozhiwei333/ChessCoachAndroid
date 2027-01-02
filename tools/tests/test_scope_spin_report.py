"""Synthetic parser contract tests; no measured timing or Android claims."""
from contextlib import redirect_stdout
from importlib.util import module_from_spec, spec_from_file_location
from io import StringIO
from pathlib import Path
import unittest

SPEC = spec_from_file_location("scope_spin_report",Path(__file__).resolve().parents[1]/
                               "android-ocr-scope-spin-probe/parse_report.py")
MODULE=module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)

def fixture():
    lines=["FULL_OCR_SCOPE_SPIN_ART v1 OpenCV=4.5.3 ORT=1.21.1 sdk=35 abi=x86_64 permissions=0",
           "assets_sha256=PASS count=6 dictionary=18709",
           "fixture=input_1280x576 det_edge=1088 threads=4 spinning=default,off,off,default incomplete_scope_only=true guarded_equal_width=true offline_completion_only=true"]
    refs=set()
    candidates=set()
    for b,mode in enumerate(("default","off","off","default")):
        lines += [f"BLOCK id=b{b} threads=4 spinning={mode} config_verified=true engine_load_ms=0",
                  "expired_guard=PASS checkpoint=before_bitmap native_calls=0"]
        for p,f in enumerate([0]+([0,1,2] if b<2 else [2,1,0])):
            identifier=f"b{b}_p{p}_f{f}"
            lines.append(f"FRAME id={identifier} spinning={mode} planned_groups=2 planned_lines=3 "
                         "scoped_lines=1 kept_lines=2 skipped_groups=1 skipped_lines=1 mixed_extras=1 withheld=1 "
                         "lines=1 batches=1 max_batch=2 empty=0 gate85=1 gate90=1 det_shape=480x1088 "
                         "det_pre=0 det_inf=0 det_post=0 rec_pre=0 rec_inf=0 rec_post=0 "
                         "ort_input=0 ort_native=0 ort_output=0 ort_calls=1/1/1 elapsed=0")
            def parity(scope):
                return f"PARITY scope={scope} id={identifier} compared=2 candidate_rows=2 plan_equal=true execution_equal=true ids_equal=true text_mismatch=0 box_bit_mismatch=0 confidence_bit_mismatch=0 gate_mismatch=0"
            if f in refs: lines.append(parity("baseline"))
            else: refs.add(f); lines.append(f"REFERENCE id={identifier}")
            if mode=="off":
                if f in candidates: lines.append(parity("candidate"))
                else: candidates.add(f);lines.append(f"CANDIDATE_REFERENCE id={identifier}")
    lines.append("RESULT=PASS")
    assert len(lines)==52
    return ["INSTRUMENTATION_CODE: -1","INSTRUMENTATION_RESULT: probe_status=PASS"]+[
        f"INSTRUMENTATION_RESULT: probe_line_{i}={line}" for i,line in enumerate(lines)]

class ScopeSpinReportTest(unittest.TestCase):
    def check_report(self,raw):
        with redirect_stdout(StringIO()):
            MODULE.parse(raw)

    def test_valid_fixed_scope(self):
        self.check_report(fixture())

    def test_wrong_config_and_missing_report_rejected(self):
        raw=fixture()
        for variant in (raw[:-1],[l.replace("config_verified=true","config_verified=false",1) for l in raw],
                        [l.replace("spinning=off","spinning=default",1) for l in raw]):
            with self.assertRaises(AssertionError): self.check_report(variant)

    def test_profile_must_keep_identical_scope_and_bit_parity(self):
        raw=fixture()
        for variant in ([l.replace("gate90=1","gate90=0") if "FRAME id=b1_p1" in l else l for l in raw],
                        [l.replace("text_mismatch=0","text_mismatch=1") if "PARITY scope=baseline id=b1_p1" in l else l for l in raw],
                        [l.replace("scoped_lines=1","scoped_lines=2") if "FRAME id=b1_p1" in l else l for l in raw]):
            with self.assertRaises(AssertionError): self.check_report(variant)
