import unittest
from tools.diagnostics.parse_arm_conditional import parse

GOOD=("ARM_CONDITIONAL_V1 abi=arm64-v8a sdk=36 elements=522240 old_neg=3 old_high=0 candidate_out=0 "
      "split_diff=0 candidate_split_diff=0 valid_diff=0 invalid_unchanged=0 changed=3 "
      "mask020_diff=0 numeric045_diff=0 SYNTHETIC_CONDITIONAL_PARITY_ONLY ORIGINAL_RANGE_REJECTED NO_DEPLOYMENT")


class ArmConditionalReportTest(unittest.TestCase):
    def test_original_stays_rejected(self):
        result=parse(GOOD)
        self.assertEqual(3,result["original_out"])
        self.assertEqual(0,result["candidate_out"])
        self.assertTrue(result["original_rejected"])
        self.assertFalse(result["hypothesis_rejected"])

    def test_original_may_have_no_invalid_sample(self):
        line=GOOD.replace("old_neg=3","old_neg=0").replace("changed=3","changed=0").replace("ORIGINAL_RANGE_REJECTED","ORIGINAL_SAMPLE_IN_RANGE")
        self.assertFalse(parse(line)["original_rejected"])

    def test_inconsistent_truncated_and_wrong_abi_rejected(self):
        for line in (GOOD.replace("changed=3","changed=2"),GOOD.replace("sdk=36","sdk=34"),
            GOOD.replace("arm64-v8a","x86_64"),GOOD.replace("candidate_out=0","candidate_out=1"),
            GOOD.replace("ORIGINAL_RANGE_REJECTED","ORIGINAL_SAMPLE_IN_RANGE"),GOOD+"\n"+GOOD,"RUNNING"):
            with self.assertRaises(ValueError):
                parse(line)

    def test_completed_rejected_report_is_not_success(self):
        line=GOOD.replace("candidate_out=0","candidate_out=1").replace(
            "SYNTHETIC_CONDITIONAL_PARITY_ONLY","HYPOTHESIS_REJECTED")
        self.assertTrue(parse(line)["hypothesis_rejected"])
        line=line.replace("invalid_unchanged=0 changed=3","invalid_unchanged=1 changed=2")
        self.assertTrue(parse(line)["hypothesis_rejected"])

    def test_impossible_invalid_count_rejected_even_with_rejected_verdict(self):
        base=GOOD.replace("SYNTHETIC_CONDITIONAL_PARITY_ONLY","HYPOTHESIS_REJECTED")
        for line in (base.replace("candidate_out=0","candidate_out=4"),
                     base.replace("invalid_unchanged=0 changed=3","invalid_unchanged=1 changed=2")):
            with self.assertRaises(ValueError):
                parse(line)

    def test_threshold_counts_cannot_exceed_changed_bits(self):
        base=GOOD.replace("SYNTHETIC_CONDITIONAL_PARITY_ONLY","HYPOTHESIS_REJECTED")
        for field in ("mask020_diff","numeric045_diff"):
            with self.assertRaises(ValueError):
                parse(base.replace(field+"=0",field+"=4"))
        self.assertTrue(parse(base.replace("mask020_diff=0","mask020_diff=3"))["hypothesis_rejected"])
