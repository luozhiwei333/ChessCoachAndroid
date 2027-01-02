import unittest
from tools.board.audit_round_alignment import check_index, normalized, phase, transition


class RoundAlignmentTest(unittest.TestCase):
    def test_late_or_ambiguous_update(self):
        self.assertEqual(5, transition("A?AAABB?B"))
        for sequence in ("AAB", "AA?BB", "AABBA", "BAABB", "AABBAABB", "??BB"):
            self.assertIsNone(transition(sequence))

    def test_digit_and_colour_required(self):
        a = "orange", normalized([3,9,2])
        b = "orange", normalized([9,1,2])
        self.assertEqual("A", phase(("orange", normalized([6,18,4])), a, b))
        self.assertEqual("B", phase(b, a, b))
        self.assertEqual("?", phase(a, a, a))
        self.assertEqual("?", phase(("blue", a[1]), a, b))
        self.assertEqual("?", phase(("orange", normalized([1,1,1])), a, b))

    def test_mismatched_or_duplicate_times_rejected(self):
        rows = [dict(candidate=20, anchor=role, approx_source_second=t)
                for role,t in (("before_long_timer",24), ("long_timer",25), ("tail_after",51))]
        index = dict(sourceSha256="source", frames=rows)
        windows = [(20,25,47)]
        check_index(index, "source", windows)
        for altered in (rows[:-1], rows + rows[:1], [dict(rows[0],approx_source_second=25)]+rows[1:]):
            with self.assertRaises(ValueError):
                check_index(dict(index, frames=altered), "source", windows)
        with self.assertRaises(ValueError):
            check_index(index, "different", windows)
