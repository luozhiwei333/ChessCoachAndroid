import unittest

from tools.board.audit_masked_markers import foreground, region


class MaskedMarkerTest(unittest.TestCase):
    def test_foreground_excludes_top_and_left_background(self):
        self.assertFalse(foreground(8, 2))
        self.assertFalse(foreground(3, 12))
        self.assertTrue(foreground(15, 14))
        self.assertTrue(foreground(21, 21))

    def test_mask_has_interior_and_exterior_at_every_scale(self):
        for n in (24, 21, 18, 16, 14):
            mask = region(n)
            self.assertEqual([n]*n, list(map(len, mask)))
            self.assertTrue(mask[n//2][n//2])
            self.assertFalse(any(mask[0]))
            self.assertFalse(any(row[-1] for row in mask))

    def test_unknown_scale_rejected(self):
        with self.assertRaises(ValueError):
            region(0)

    def test_exact_time_and_six_pixel_limit(self):
        from tools.board.audit_later_markers import compare
        a, b, c = (12, 36, 44, 24), (13, 30, 50, 24), (12, 37, 44, 24)
        self.assertEqual(([12], [b, c]), compare([(12, 30, 50)], [[a], [b], [c]]))

    def test_conflicting_starts_not_counted_twice(self):
        from tools.board.audit_later_markers import compare
        p = (12, 30, 50, 24)
        self.assertEqual(([], [p, p]), compare([p[:3]], [[p], [p]]))
        self.assertEqual(([], [p]), compare([p[:3], p[:3]], [[p]]))
