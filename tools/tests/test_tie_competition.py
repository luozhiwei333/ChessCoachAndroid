import unittest

from tools.board.replay_front_ties import ANCHORS
from tools.board.replay_tie_competition import alternatives, review


class TieCompetitionTest(unittest.TestCase):
    def test_offset_and_board_edges(self):
        self.assertEqual({1: [6], 2: [4]}, alternatives(5, "odd", {4, 5, 6}))
        self.assertEqual({1: [4], 0: [6]}, alternatives(5, "even", {4, 5, 6}))
        self.assertEqual({6: [], 5: [1]}, alternatives(0, "even", set(range(7))))
        with self.assertRaises(ValueError):
            alternatives(0, "odd", {0})

    def setUp(self):
        self.keys = [(932, anchor) for anchor in ANCHORS]
        self.risks = dict.fromkeys(self.keys, False)
        self.frames = {key: ([(722, 257), (811, 264), (899, 247)], [(769, 224)])
                       for key in self.keys}

    def run_review(self):
        return review(932, "B", self.frames, self.risks, [(852, 244)])

    def test_manual_points_can_only_add_warnings(self):
        self.assertEqual([
            ("orange", 3, "odd", {3: [], 4: []}, {3: [], 4: [2]}),
            ("orange", 3, "even", {3: [], 2: []}, {3: [2], 2: []})
        ], self.run_review())
        self.frames[self.keys[2]][1].clear()
        self.assertEqual([], self.run_review())

    def test_transient_source_counts_but_rear_does_not(self):
        self.frames[self.keys[0]][1].extend([(852, 244), (685, 90)])
        for _, _, _, auto, combined in self.run_review():
            self.assertEqual(auto, combined)
            self.assertEqual([2], sum(auto.values(), []))

    def test_unknown_risk_is_not_a_clear_window(self):
        del self.risks[self.keys[2]]
        self.assertIsNone(self.run_review())
