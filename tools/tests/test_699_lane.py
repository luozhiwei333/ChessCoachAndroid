import unittest

from tools.board.replay_699_lane import SIZE, STRIDE, audit, inner_crop, red_patch


class LaneTest(unittest.TestCase):
    def setUp(self):
        self.frame = bytearray(SIZE)

    def paint(self, x, y, rgb=(200, 50, 60)):
        start = STRIDE * y + x * 3
        self.frame[start:start + 3] = bytes(rgb)

    def test_centroid_uses_full_screen_origin(self):
        self.paint(135, 139)
        self.paint(209, 181)
        self.paint(210, 181)
        self.paint(135, 182)
        self.assertEqual((2, 592.0, 210.0), red_patch(self.frame))

    def test_strict_margin_and_missing_centroid(self):
        self.paint(160, 155, (150, 110, 50))
        self.assertEqual((0, None, None), red_patch(self.frame))
        self.assertEqual((1, 580.0, 205.0), red_patch(self.frame, 30))

    def test_inner_crop_has_exact_bounds(self):
        self.paint(14, 114, (1, 2, 3))
        self.paint(313, 313, (4, 5, 6))
        narrow = inner_crop(self.frame)
        self.assertEqual(300 * 200 * 3, len(narrow))
        self.assertEqual(bytes(range(1, 7)), narrow[:3] + narrow[-3:])

    def test_incomplete_replay_rejected(self):
        with self.assertRaises(ValueError):
            list(audit(self.frame))
