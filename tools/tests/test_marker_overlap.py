import unittest

from tools.board.audit_marker_overlap import inspect, overlapping
from tools.board.replay_float_outline import follow


class MarkerOverlapTest(unittest.TestCase):
    def test_two_real_fragments_remain_rejected(self):
        for samples in ([(199, 80, 24), (200, 78, 18), (208, 89, 24), (211, 87, 21), (213, 85, 16)],
                        [(114, 92, 24), (116, 90, 18), (118, 100, 24), (120, 98, 18), (123, 97, 16)]):
            frames = [[p] for p in samples]
            kept, warnings = inspect(frames)
            self.assertEqual(list(follow(frames)), kept)
            self.assertEqual([[(i, *samples[i]) for i in range(2, 5)]], kept)
            self.assertEqual([([(0, *samples[0]), (1, *samples[1])], [kept[0][0]])], warnings)

    def test_no_gap_touch_or_equal_size(self):
        end = (10, 50, 50, 18)
        for other in [(12, 50, 50, 24), (11, 74, 50, 24), (11, 50, 74, 24), (11, 50, 50, 18)]:
            self.assertFalse(overlapping(end, other))

    def test_no_warning_without_an_accepted_successor(self):
        self.assertEqual(([], []), inspect([[(50, 50, n)] for n in (24, 18, 24, 18)]))
