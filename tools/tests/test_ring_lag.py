import unittest

from tools.board.replay_ring_lag import SIZE, observe, classify, confirmed


class RingLagTest(unittest.TestCase):
    def test_occlusion_and_foreign_icon(self):
        x, y = (1.,0.), (0.,1.)
        old, new = (1,x,x), (3,x,y)
        self.assertEqual("A", classify(old, old, new))
        self.assertEqual("B", classify(new, old, new))
        for obs in (None, (2,y,y), (1,x,(.7,.7))):
            self.assertEqual("?", classify(obs, old, new))
        self.assertEqual("?", classify(new, new, new))

    def test_reappearance_is_not_backfilled(self):
        self.assertIsNone(confirmed("BBBB?BBBB"))
        self.assertIsNone(confirmed("AABBBBB?A"))
        self.assertEqual(10, confirmed("AA?B??BBBBB"))

    def test_unique_ring_or_unknown(self):
        frame = bytearray(SIZE)
        self.assertIsNone(observe(frame))
        for cy, expected in ((108,1),(226,None)):
            for x,y in ((1567,cy),(1508,cy+24),(1532,cy+34),(1556,cy+24)):
                for dy in range(-2,3):
                    i = 3*((y+dy-64)*160 + x-2-1432)
                    frame[i:i+15] = bytes([230,190,20])*5
            result = observe(frame)
            self.assertEqual(expected, result[0] if result else None)
        with self.assertRaises(ValueError):
            observe(frame[:-1])

    def test_upper_arc_cannot_replace_missing_lower_support(self):
        frame = bytearray(SIZE)
        for x,y in ((1567,167),(1532,133),(1556,143),(1556,191),(1532,201)):
            for dy in range(-2,3):
                i = 3*((y+dy-64)*160 + x-2-1432)
                frame[i:i+15] = bytes([230,190,20])*5
        self.assertIsNone(observe(frame))
