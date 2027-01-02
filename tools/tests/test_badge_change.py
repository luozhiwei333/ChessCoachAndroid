import unittest
from tools.board.round_badge_change import Change, detect, measure

A = ("orange", (1.,0.))
B = ("orange", (0.,1.))
C = ("blue", (1.,0.))
GAP = (None, ())


class ChronologicalBadgeTest(unittest.TestCase):
    def test_colour_or_digit_needs_full_second(self):
        for hz in (1,4):
            for new in (B,C):
                old = [A]*(hz+2)
                self.assertIsNone(detect(old+[new]*hz, hz, hz))
                self.assertEqual(Change(hz+2, 2*hz+2),
                                 detect(old+[new]*(hz+1), hz, hz))

    def test_breaks_and_conflicts_reset(self):
        for split in (GAP, A, C):
            self.assertIsNone(detect([A,A,A,B,split,B], 2, 1))
        self.assertIsNone(detect([A,C,A,B,B], 2, 1))
        self.assertIsNone(detect([A,A,GAP,B,B], 2, 1))
        self.assertIsNone(detect([GAP]*4+[A,A,B,B], 5, 1))

    def test_never_reads_past_confirmation(self):
        def stream():
            yield from [A,A,A,B,B]
            raise AssertionError("future frame read")
        self.assertEqual(Change(3,4), detect(stream(), 2, 1))

    def test_empty_or_invalid_crop(self):
        self.assertEqual(GAP, measure(bytes(48*24*3)))
        with self.assertRaises(ValueError):
            measure(bytes(100))
