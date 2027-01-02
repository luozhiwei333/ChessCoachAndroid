import unittest

from tools.board.replay_front_ties import ANCHORS, screen, ties


class FrontTiesTest(unittest.TestCase):
    def test_matches_axial_distance_for_every_target_subset(self):
        for col in range(7):
            for mask in range(128):
                targets = {i for i in range(7) if mask & (1 << i)}
                expected = []
                for shift in (0, 1):
                    q = col - (4 + shift) // 2
                    deltas = [q - (6 - t - (3 + shift) // 2) for t in targets]
                    expected.append(sum(max(abs(d), abs(d + 1), 1) == 1 for d in deltas) == 2)
                label = {(True, True): "both", (True, False): "odd",
                         (False, True): "even"}.get(tuple(expected))
                self.assertEqual(label, ties({col}, targets).get(("green", col)))
                self.assertEqual(label, ties(targets, {col}).get(("orange", col)))

    def setUp(self):
        self.keys = [(766, anchor) for anchor in ANCHORS]
        self.risks = dict.fromkeys(self.keys, False)
        self.frames = {k: ([(799, 250)], [(668, 205), (757, 205), (846, 205)])
                       for k in self.keys}

    def stages(self):
        return screen(766, "A", self.frames, self.risks)

    def test_lost_support_changes_class_without_inferring_empty_cells(self):
        self.frames[self.keys[2]][1].pop()
        self.assertEqual(({("green", 3): "both"}, {("green", 3): "odd"}), self.stages())

    def test_rear_or_ambiguous_support_does_not_count(self):
        self.frames[self.keys[1]][1][:] = [(668, 205), (757, 205), (758, 205), (799, 80)]
        self.assertEqual(({}, {}), self.stages())

    def test_missing_or_blocked_clearance(self):
        del self.risks[self.keys[2]]
        self.assertEqual(({("green", 3): "both"}, None), self.stages())
        self.risks[self.keys[0]] = True
        self.assertEqual((None, None), self.stages())
