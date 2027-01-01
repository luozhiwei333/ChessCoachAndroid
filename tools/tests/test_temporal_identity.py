import unittest

from tools.board.temporal_identity import adjacent_indices, unique_neighbor, accept_temporal


class TemporalIdentityTest(unittest.TestCase):
    def test_unique_bidirectional_link(self):
        self.assertEqual(0, unique_neighbor([(0, 0), (100, 0)], [(10, 5)], 0))

    def test_reject_ambiguous_in_both_directions(self):
        self.assertIsNone(unique_neighbor([(0, 0)], [(10, 0), (-10, 0)], 0))
        self.assertIsNone(unique_neighbor([(0, 0), (20, 0)], [(10, 0)], 0))
        self.assertIsNone(unique_neighbor([(0, 0)], [(25, 0)], 0))

    def test_reject_bad_geometry(self):
        self.assertEqual([], adjacent_indices([(float("nan"), 0), (0, float("inf"))], (0, 0)))
        self.assertEqual([], adjacent_indices([(0, 0)], (float("nan"), 0)))

    def test_consensus_requires_two_direct_agreeing_anchors(self):
        self.assertEqual("a", accept_temporal(["a", "a"]))
        for anchors in ([], ["a"], ["a", None], ["a", "b"], ["a", "a", "a"]):
            self.assertIsNone(accept_temporal(anchors))
