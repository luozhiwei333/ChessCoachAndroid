import unittest
from tools.board.paired_scale import pair


def observation(name=None, x=500, second=None):
    centers = [(x, 300)] if second is None else [(x,300), second]
    return centers, 0, (None, name)


class PairedScaleTest(unittest.TestCase):
    def test_either_width_may_supply_same_frame_evidence(self):
        self.assertEqual(("A", "large"), pair(observation("A"), observation()))
        self.assertEqual(("A", "small"), pair(observation(), observation("A", 506)))
        self.assertEqual(("A", "both"), pair(observation("A"), observation("A")))

    def test_reject_disagreement_and_abstain_when_neither_knows(self):
        self.assertEqual((None, "conflict"), pair(observation("A"), observation("B")))
        self.assertEqual((None, "unrecognized"), pair(observation(), observation()))

    def test_unique_both_ways_and_aligned(self):
        for other in (observation("A", 507), observation("A", second=(520,300)),
                      observation("A", second=(float("nan"), 310)), ([], 0, (None,None)),
                      ([(500,300)], -1, (None,"A"))):
            self.assertIsNone(pair(other, observation("A"))[0])
            self.assertIsNone(pair(observation("A"), other)[0])
