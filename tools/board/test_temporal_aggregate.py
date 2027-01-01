"""Local NumPy checks for offline replay; not Android default test dependency."""
import unittest
import numpy as np

from temporal_aggregate import align_to_current, median_features


class TemporalAggregateTest(unittest.TestCase):
    def setUp(self):
        self.a=(np.random.default_rng(17).normal(size=(24,24,3)),)

    def test_align_known_translation_no_wrap(self):
        raw=self.a[0]
        shifted=np.zeros_like(raw)
        shifted[1:,2:]=raw[:-1,:-2]
        other=align_to_current(self.a,(shifted,))
        self.assertIsNotNone(other)
        np.testing.assert_allclose(raw[:23,:22],other[0][:23,:22])

    def test_median_reject_missing_or_disconnected(self):
        for priors in ([],[self.a],[self.a,None],
                       [self.a,(np.ones_like(self.a[0]),)]):
            self.assertIsNone(median_features(self.a,priors))

    def test_median_preserve_identical_features(self):
        np.testing.assert_allclose(self.a[0],median_features(self.a,[self.a,self.a])[0])

    def test_median_resist_one_pixel_outlier(self):
        outlier=self.a[0].copy()
        outlier[12,12,0]+=4
        np.testing.assert_allclose(self.a[0],median_features(self.a,[(outlier,),self.a])[0])


if __name__=="__main__":
    unittest.main()
