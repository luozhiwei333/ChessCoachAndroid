import unittest
from tools.board.extract_stat_panels import SIZE, WIDTH, candidate


class PanelTest(unittest.TestCase):
    def test_band_requires_dark_background(self):
        for color, expected in ((0, True), (220, False)):
            frame = bytearray([color]) * SIZE
            i = (176 * WIDTH + 32) * 3
            frame[i:i+180] = bytes([15, 110, 46]) * 60
            self.assertEqual(expected, candidate(frame))

    def test_blank_or_truncated(self):
        self.assertFalse(candidate(bytes(SIZE)))
        with self.assertRaises(ValueError):
            candidate(bytes(SIZE - 1))
