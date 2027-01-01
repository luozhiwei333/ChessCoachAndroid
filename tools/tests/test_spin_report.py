import unittest
from tools.diagnostics.spin_report import summarize

PASS = ("SPIN_V1 abi=arm64-v8a sdk=36 PASS calls=40 cross=35 off=20 same=30 "
        "second_run_ns=60,50,40,20,10/20,50,60,10,11/30,55,35,25,9/50,50,40,10,9")


class SpinReportTest(unittest.TestCase):
    def test_reversed_second_pair_and_case_order(self):
        data = summarize(PASS + "\n")["cases"]
        self.assertEqual(data["rec_1x48"]["saved_ns"], [40, 20])
        self.assertEqual(data["rec_2x95"]["saved_ns"], [10, -15])
        self.assertEqual(data["det_480x1088"]["saved_ns"], [-1, 0])
        self.assertEqual([r["off_lower_pairs"] for r in data.values()], [2, 0, 1, 1, 0])

    def test_emulator_is_correctness_only(self):
        text = PASS.replace("arm64-v8a sdk=36", "x86_64 sdk=35")
        result = summarize(text)
        self.assertEqual(result["mode"], "emulator_correctness_only")
        self.assertNotIn("cases", result)

    def test_closed_protocol(self):
        for old, new in [("PASS", "RANGE"), ("40 cross", "39 cross"), ("35 off", "34 off"),
                         ("20 same", "19 same"), ("30 second", "29 second"),
                         ("arm64-v8a", "arm"), ("sdk=36", "sdk=34"), ("60,", "0,"),
                         ("60,", "090,"), ("60,", "-1,"), ("60,", "120002000000,"),
                         ("60,", "6e2,"), ("60,", "６０,"), ("60,", ""), ("/", ",")]:
            with self.subTest(new=new), self.assertRaises(ValueError):
                summarize(PASS.replace(old, new, 1))

    def test_truncated_appended_or_replayed(self):
        for report in ("", "RUNNING setup", "INTERRUPTED", PASS[:-2], PASS + "\n" + PASS,
                       PASS + " device=private", PASS + "/1,2,3,4,5", PASS + "1" * 513):
            with self.assertRaises(ValueError):
                summarize(report)

    def test_rec_only_is_separate_and_cannot_stand_in_for_full(self):
        rec = ("REC_V1 abi=arm64-v8a sdk=36 PASS calls=32 cross=28 off=16 same=24 "
               "second_run_ns=1,2,3,4/4,3,2,1/9,8,7,6/6,7,8,9")
        data = summarize(rec)
        self.assertEqual(data["suite"], "REC_V1")
        self.assertEqual(len(data["cases"]), 4)
        for bad in (rec.replace("REC_V1", "SPIN_V1"), PASS.replace("SPIN_V1", "REC_V1"),
                    rec + ",1", rec + "\n" + PASS):
            with self.assertRaises(ValueError):
                summarize(bad)
