import unittest
import numpy as np

from tools.diagnostics.sigmoid_stable_candidate import compare_values, threshold_neighbors, grids, N


class StableCandidateTest(unittest.TestCase):
    def test_range_and_threshold_differences_distinct(self):
        x=np.array([-20.,-.847,0.,20.],dtype=np.float32)
        old=np.array([-1e-7,.3,.5,1.00000012],dtype=np.float32)
        candidate=np.array([1e-9,np.nextafter(np.float32(.3),np.float32(1)),.5,1.],dtype=np.float32)
        result=compare_values(x,old,candidate)
        self.assertEqual(2,result["base_out"])
        self.assertEqual(0,result["candidate_out"])
        self.assertEqual(1,result["in_range_bit_diff"])
        self.assertEqual(1,result["mask03_diff"])

    def test_reject_nonfinite_or_shape_dtype(self):
        x=np.zeros(2,dtype=np.float32)
        for malformed in (np.zeros(1,dtype=np.float32),np.zeros(2,dtype=np.float64),
                          np.array([np.nan,1],dtype=np.float32)):
            with self.assertRaises(ValueError):
                compare_values(x,x,malformed)

    def test_directed_neighborhoods_and_prefixes(self):
        for t in (np.float32(.20),np.float32(.45),np.float32(.3),np.float32(.6)):
            xs=threshold_neighbors(t)
            self.assertEqual(513,xs.size)
            p=1/(1+np.exp(-xs.astype(np.float64)))
            self.assertLess(p.min(),t)
            self.assertGreater(p.max(),t)
        sizes=[(name,x.shape,count) for name,x,count in grids()]
        self.assertEqual(19,len(sizes))
        self.assertEqual(("dense08p",(N,),16384),sizes[-1])
