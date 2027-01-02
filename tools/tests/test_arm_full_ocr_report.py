import unittest
from tools.diagnostics.parse_arm_full_ocr import parse

def fixture():
    lines=["ARM_FULL_OCR_BENCH_V1 sdk=36 abi=arm64-v8a permissions=0",
           "assets_sha256=PASS count=3 dictionary=18709",
           "fixture=input_1280x576 det_edge=1088 threads=4 spinning=default,off,off,default offline_completion_only=true"]
    for block,mode in enumerate(("default","off","off","default")):
        lines += [f"BLOCK id=b{block} threads=4 spinning={mode} config_verified=true engine_load_ms=0",
                  "expired_guard=PASS checkpoint=before_bitmap native_calls=0"]
        for p in range(3):
            i=f"b{block}_p{p}"
            lines.append(f"FRAME id={i} lines=2 batches=1 max_batch=2 empty=0 gate85=2 gate90=1 det_shape=480x1088 "
                         "det_pre=0 det_inf=0 det_post=0 rec_pre=0 rec_inf=0 rec_post=0 "
                         "ort_input=0 ort_native=0 ort_output=0 ort_calls=1/1/1 elapsed=0")
            def parity(scope):
                return f"PARITY scope={scope} id={i} lines_a=2 lines_b=2 text_mismatch=0 box_bit_mismatch=0 confidence_bit_mismatch=0 gate_mismatch=0 shapes_equal=true"
            lines.append(f"REFERENCE id={i}" if block==0 and p==0 else parity("baseline"))
            if mode=="off":
                lines.append(f"CANDIDATE_REFERENCE id={i}" if block==1 and p==0 else parity("candidate"))
    lines.append("RESULT=PASS calls=12 measured=8 parity_checks=16 NO_DEPLOYMENT")
    return "\n".join(lines)

class ArmFullOcrReportTest(unittest.TestCase):
    def test_accepted_report_is_offline_only(self):
        result=parse(fixture())
        self.assertTrue(result["parity_pass"])
        self.assertEqual([0]*4,result["off_ms"])
        self.assertEqual("reported_local_image_offline_only",result["scope"])

    def test_rejected_parity_does_not_compare_timings(self):
        r=fixture().replace("text_mismatch=0","text_mismatch=1",1)
        r=r.replace("RESULT=PASS calls=12 measured=8 parity_checks=16","RESULT=FAIL stage=profile_bit_parity")
        result=parse(r)
        self.assertFalse(result["parity_pass"])
        self.assertNotIn("off_ms",result)

    def test_truncated_wrong_platform_or_contradictory_report_rejected(self):
        raw=fixture()
        for r in (raw.rsplit("\n",1)[0],raw.replace("arm64-v8a","x86_64"),
                  raw.replace("config_verified=true","config_verified=false",1),
                  raw.replace("text_mismatch=0","text_mismatch=1",1),
                  raw.replace("ort_calls=1/1/1","ort_calls=1/2/1",1),
                  raw.replace("gate90=1","gate90=3",1),raw+"\nextra"):
            with self.assertRaises(ValueError):parse(r)
