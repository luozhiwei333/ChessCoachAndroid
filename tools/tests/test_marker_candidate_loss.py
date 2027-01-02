import unittest

from tools.board.audit_marker_candidate_loss import compatible, loss_stage


class MarkerCandidateLossTest(unittest.TestCase):
    def test_scale_and_geometry_match_existing_tracking(self):
        last = (100, 100, 18)
        for point in ((93, 94, 11), (107, 106, 18)):
            self.assertTrue(compatible(last, point))
        for point in ((92, 100, 18), (100, 107, 18), (100, 100, 19), (100, 100, 10)):
            self.assertFalse(compatible(last, point))

    def test_distinguishes_first_missing_stage(self):
        last = (100, 100, 18)
        good = (101, 99, 16)
        bad = (101, 99, 24)
        self.assertEqual(('threshold_or_geometry', (0, 0, 0)), loss_stage(last, [bad], [bad], [bad]))
        self.assertEqual(('local_minimum', (1, 0, 0)), loss_stage(last, [good, bad], [bad], [bad]))
        self.assertEqual(('cross_scale_suppression', (1, 1, 0)), loss_stage(last, [good, bad], [good, bad], [bad]))
        self.assertEqual(('candidate_available', (1, 1, 1)), loss_stage(last, [good], [good], [good]))
