import unittest

from tools.board.audit_float_thresholds import SETTINGS, match
from tools.board.replay_float_tracks import SIZE, components


class FloatThresholdTest(unittest.TestCase):
    def test_exact_tick_and_spatial_limit(self):
        points = {"a": (10, 20, 30)}
        self.assertEqual({"a"}, match(points, [(10, 26, 24, 18)]))
        self.assertFalse(match(points, [(11, 20, 30, 18), (10, 27, 30, 18)]))

    def test_ambiguity_in_either_direction_rejected(self):
        start = [(10, 21, 30, 18)]
        self.assertFalse(match({"a": (10, 20, 30)}, start * 2))
        self.assertFalse(match({"a": (10, 20, 30), "b": (10, 22, 30)}, start))

    def test_default_and_strict_boundaries(self):
        frame = bytearray(SIZE)
        for y in range(8):
            k = 900*y
            frame[k:k+12] = bytes((210, 120, 50))*4
        self.assertEqual(12, len(set(SETTINGS)))
        self.assertEqual([(0, 0, 4, 8)], components(frame))
        self.assertEqual(components(frame), components(frame, red=165, gap=48))
        self.assertFalse(components(frame, red=210))
        self.assertFalse(components(frame, gap=90))
