import unittest
import numpy as np

from tools.diagnostics.sigmoid_invalid_only_hypothesis import measure_block


class InvalidOnlyHypothesisTest(unittest.TestCase):
    def setUp(self):
        self.x=np.array([-17.,-.847,0.,17.],dtype=np.float32)
        self.old=np.array([-1e-7,.3,.5,1.00000012],dtype=np.float32)
        self.new=np.array([1e-8,.3,.5,1.],dtype=np.float32)

    def test_invalid_changed_only_not_old_accepted(self):
        result=measure_block(self.x,self.old,self.old,self.new)
        self.assertEqual(2,result["base_out"])
        self.assertEqual(0,result["candidate_out"])
        self.assertEqual(2,result["bit_diff"])
        self.assertEqual(0,result["in_range_bit_diff"])
        self.assertEqual(0,result["dual_base_bit_diff"])
        self.assertEqual(0,result["old_invalid_unchanged"])
        self.assertEqual(0,result["mask03_diff"])

    def test_baseline_and_valid_mutation_and_unrepaired_are_reported(self):
        base=self.old.copy()
        base[2]=np.nextafter(base[2],np.float32(1))
        new=self.new.copy()
        new[0]=self.old[0]
        new[1]=np.nextafter(new[1],np.float32(1))
        result=measure_block(self.x,self.old,base,new)
        self.assertEqual(1,result["dual_base_bit_diff"])
        self.assertEqual(1,result["in_range_bit_diff"])
        self.assertEqual(1,result["candidate_out"])
        self.assertEqual(1,result["old_invalid_unchanged"])
        self.assertEqual(1,result["mask03_diff"])

    def test_nonfinite_still_rejected(self):
        for ix in range(4):
            args=[self.x.copy(),self.old.copy(),self.old.copy(),self.new.copy()]
            args[ix][1]=np.nan
            with self.assertRaises(ValueError):
                measure_block(*args)
