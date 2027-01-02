import unittest
from tools.board.audit_badge_cadence import compare, parse_native


class BadgeCadenceTest(unittest.TestCase):
    def test_matched_coverage_only(self):
        self.assertEqual(2, compare(31, 126))
        for inputs in ((None,126), (31,None), (None,None)):
            self.assertIsNone(compare(*inputs))

    def test_abstention_and_truncated_last_window(self):
        rows = ["BADGE4 190 188 -1 -1", "BADGE4 1911 88 59 63"]
        windows = [(190,196,223),(1911,1917,1926)]
        self.assertEqual({190:None,1911:63}, parse_native(rows, windows))
        for bad in (rows[::-1], rows[:1], [rows[0],rows[0]]):
            with self.assertRaises(ValueError):
                parse_native(bad, windows)

    def test_no_partial_or_early_confirmation(self):
        for tail in ("188 -1 0", "188 24 28", "188 25 28", "188 184 188", "189 25 29"):
            with self.assertRaises(ValueError):
                parse_native(["BADGE4 190 "+tail], [(190,196,223)])
