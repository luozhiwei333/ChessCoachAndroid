import json
import sys
import unittest
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"diagnostics"))
from summarize_ocr_journal import summarize, MAX_BYTES

HEADER={"schemaVersion":1,"kind":"header"}
def event(code,age=None,category="OBSERVATION",outcome="UNKNOWN"):
    row={"timestampEpochMs":123,"category":category,"outcome":outcome,"reasonCode":code}
    if age is not None: row["frameAgeMs"]=age
    return row
def report(*events,header=HEADER):
    return ("\n".join(json.dumps(x) for x in (header,*events))+"\n").encode()
class JournalSummaryTest(unittest.TestCase):
    def test_header_and_buffer_retention(self):
        x=summarize(report())
        self.assertEqual(x["event_count"],0)
        self.assertIsNone(x["retention"]["dropped_events"])
        y=summarize(report(header={"schemaVersion":1,"droppedEvents":7}))
        self.assertEqual(y["retention"],{"kind":"buffer_snapshot","dropped_events":7})

    def test_publication_and_rejection_independent_events(self):
        x=summarize(report(event("frame_published",900,outcome="SUCCEEDED"),
                           event("frame_published",1510,outcome="SUCCEEDED"),
                           event("frame_published",outcome="SUCCEEDED"),
                           event("ocr_budget_exhausted",1450,outcome="REJECTED"),
                           event("capture_frame_expired",1550,outcome="REJECTED"),
                           event("ocr_abort_before_recognition_output",1450)))
        self.assertEqual(x["publication"]["published_events"],3)
        self.assertEqual(x["publication"]["post_decision_age"],{"samples":2,"p50_ms":900,"p90_ms":1510,"max_ms":1510})
        self.assertEqual(x["publication"]["post_decision_age_over_1500_samples"],1)
        self.assertEqual(x["publication"]["rejection_events"],{"ocr_budget_exhausted":1,"capture_frame_expired":1})
        self.assertEqual(x["abort_checkpoint_events"],{"before_recognition_output":1})
        self.assertNotIn("publication_rate",x["publication"])
    
    def test_ort_independent_balanced_partial_and_saturation(self):
        x=summarize(report(event("ocr_ort_i5_n100_o30_a2_b2_c2"),
                           event("ocr_ort_i3_n60_o0_a2_b2_c1"),
                           event("ocr_ort_i2_n0_o0_a1_b0_c0"),
                           event("ocr_ort_i1_n9999_o1_a1_b1_c1")))
        b=x["ort_samples"]["balanced_calls"]
        self.assertEqual((b["events"],b["saturated_events"]),(2,1))
        self.assertEqual(b["returned_phase_ms"]["native"]["p50_ms"],100)
        p=x["ort_samples"]["incomplete_calls"]
        self.assertEqual(p["returned_phase_ms"]["input"]["samples"],2)
        self.assertEqual(p["returned_phase_ms"]["native"]["samples"],1)
        self.assertEqual(p["returned_phase_ms"]["output"]["samples"],1)

    def test_equal_clamped_call_counts_do_not_prove_balance(self):
        x=summarize(report(event("ocr_ort_i12_n34_o56_a999_b999_c999")))
        self.assertEqual(x["ort_samples"]["balanced_calls"]["events"],0)
        bucket=x["ort_samples"]["clamped_counts_balance_unknown"]
        self.assertEqual(bucket["events"],1)
        self.assertEqual(bucket["saturated_events"],1)
        self.assertEqual(bucket["returned_phase_ms"]["native"]["samples"],0)

    def test_partial_and_unknown_zeros_do_not_become_timings(self):
        x=summarize(report(event("ocr_pre_100_det_0_rec_0_rest_20"),
                           event("ocr_partial_dx_p15_i0_o0_b0"),
                           event("ocr_partial_d40_p5_i120_o7_b1"),
                           event("ocr_partial_d9999_p0_i1_o1_b1"),
                           event("ocr_batch_l54_b50_m2")))
        self.assertEqual(x["sampled_full_path"]["durations"]["det"]["samples"],0)
        self.assertEqual(x["sampled_abort_partial"]["durations"]["det"]["samples"],1)
        self.assertEqual(x["sampled_abort_partial"]["durations"]["inference"]["samples"],1)
        self.assertEqual(x["saturated_full_or_partial_timing_events"],1)
        self.assertEqual(x["batch_metadata"]["max_batch_histogram"],{"2":1})
    
    def test_local_probe_is_separate_and_capture_snapshot_not_averaged(self):
        x=summarize(report(event("shop_probe_duration",550),event("shop_pair_ms_1100"),
                           event("shop_pair_complete_5"),event("shop_pair_round_changed_0"),
                           event("capture_bitmap_n3_avg7_max9_a0",category="CAPTURE"),
                           event("capture_bitmap_n8_avg12_max20_a1",category="CAPTURE")))
        self.assertEqual(x["read_only_probe"]["pair_outcome_events"],{"complete":1,"round_changed":1})
        self.assertEqual(x["read_only_probe"]["frame_duration_age"]["p50_ms"],550)
        self.assertEqual(x["capture_conversion"]["last_reported_snapshot"]["avg_ms"],12)
        self.assertEqual(x["publication"]["published_events"],0)

    def test_no_timestamp_or_unclassified_reason_is_returned(self):
        x=summarize(report(event("private_token_example",999),event("frame_published",100,outcome="UNKNOWN")))
        raw=json.dumps(x)
        self.assertNotIn("private_token_example",raw)
        self.assertNotIn("timestampEpochMs",raw)
        self.assertEqual(x["unclassified_events"],2)
        self.assertEqual(x["publication"]["published_events"],0)

    def test_malformed_and_impossible_counts_rejected(self):
        for bad in (b"not json",report(header={"schemaVersion":2,"kind":"header"}),
                    report(event("ocr_ort_i1_n3_o1_a1_b2_c1")),
                    report(event("ocr_abort_internal_junk")),
                    report(event("frame_published",True,outcome="SUCCEEDED")),
                    b'{"schemaVersion":1,"schemaVersion":1,"kind":"header"}\n'):
            with self.subTest(bad=bad):
                with self.assertRaises((ValueError,TypeError)):
                    summarize(bad)
        with self.assertRaises(ValueError):
            summarize(b"x"*(MAX_BYTES+1))

if __name__=="__main__":
    unittest.main()
