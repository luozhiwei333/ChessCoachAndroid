import unittest
import numpy as np
from tools.diagnostics.replay_full_candidate_detector import comparison


class FullCandidateComparisonTest(unittest.TestCase):
    def test_agrees_with_split_and_retains_old_rejection(self):
        x=np.array([-17.,0.],np.float32);old=np.array([-1e-7,.5],np.float32)
        new=np.array([1e-8,.5],np.float32)
        result,status=comparison(x,old,old,new,new)
        self.assertEqual("OFFLINE_FULL_GRAPH_PARITY_ONLY",status)
        self.assertEqual(1,result["base_out"])
        self.assertEqual(0,result["full_vs_split_candidate"])

    def test_full_and_split_differ_even_if_valid_in_range(self):
        x=np.array([-17.,0.],np.float32);old=np.array([-1e-7,.5],np.float32)
        split=np.array([1e-8,.5],np.float32);full=np.array([2e-8,.5],np.float32)
        result,status=comparison(x,old,old,split,full)
        self.assertEqual("HYPOTHESIS_REJECTED",status)
        self.assertEqual(1,result["full_vs_split_candidate"])
