import unittest

from tools.board.replay_float_outline import compare, follow, suppress


class OutlineTest(unittest.TestCase):
    def test_strongest_scale_preserves_separate_simultaneous_marks(self):
        hits = [(.75, 150, 82, 21), (.8, 149, 81, 18), (.7, 198, 96, 24)]
        self.assertEqual([(149, 81, 18), (198, 96, 24)], suppress(hits))

    def test_shrink_requires_continuity_and_unique_correspondence(self):
        a, b, c = [(147, 83, 24)], [(150, 82, 21)], [(153, 80, 18)]
        self.assertEqual(1, len(list(follow([a, b, c]))))
        for seq in ([a, b, [], c], [a, b, c*2], [a*2, b, c], [a]*5, [c, b, a]):
            self.assertEqual([], list(follow(seq)))

    def test_reference_does_not_count_and_other_windows_have_no_labels(self):
        paths = [[(18, 147, 83, 24)], [(20, 198, 96, 24)]]
        self.assertEqual((["41"], []), compare(333, "43", paths))
        self.assertEqual(([], [p[0] for p in paths]), compare(699, "43", paths))

    def test_late_or_displaced_mark_is_not_a_match(self):
        paths = [[(19, 147, 83, 24)], [(20, 203, 96, 24)]]
        self.assertEqual(([], [p[0] for p in paths]), compare(333, "67", paths))
