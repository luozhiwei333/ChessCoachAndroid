import unittest

from tools.board.audit_tail_anchor_review import validate_rows


class TailAnchorReviewTest(unittest.TestCase):
    def row(self, **kw):
        row = dict(candidate="190", before_second="222", after_second="227",
                   before_stage="2-1", after_stage="2-1", before_timer="4",after_timer="0",
                   after_header="expanded", ordinal_glyph="check",explicit_text="none")
        row.update(kw)
        return row

    def test_visible_check_never_creates_outcome(self):
        counts=validate_rows([self.row()],{190:(222,227)})
        self.assertEqual(1, counts['expanded_check'])
        self.assertEqual(1, counts['round_outcomes_unknown'])

    def test_coverage_and_hidden_glyph(self):
        for rows in ([], [self.row(),self.row()], [self.row(after_second="228")],
                     [self.row(after_header="collapsed")], [self.row(after_timer="")]):
            with self.assertRaises(ValueError):
                validate_rows(rows,{190:(222,227)})

    def test_match_victory_still_not_round_result(self):
        row=self.row(after_header="terminal",after_stage="",after_timer="",ordinal_glyph="unknown",explicit_text="match_victory")
        counts=validate_rows([row],{190:(222,227)})
        self.assertEqual(1,counts['terminal_match_text'])
        self.assertEqual(1,counts['round_outcomes_unknown'])
        with self.assertRaises(ValueError):
            validate_rows([dict(row,after_stage="2-1")],{190:(222,227)})

    def test_fixed_review_matches_pinned_metadata_window_coverage(self):
        import csv
        from tools.board.audit_battle_outcome_metadata import load_inputs
        from tools.board.audit_tail_anchor_review import TABLE
        windows, _ = load_inputs()
        expected={s:(e-1,e+4) for s,c,e in windows}
        with TABLE.open(newline='',encoding='utf-8') as f:
            counts=validate_rows(list(csv.DictReader(f)),expected)
        self.assertEqual(22,counts['round_outcomes_unknown'])
        self.assertEqual(3,counts['before_timer_above_5'])
        self.assertEqual(1,counts['stage_changed'])
        self.assertEqual(6,counts['expanded_check'])
        self.assertEqual(1,counts['expanded_cross'])
        self.assertEqual(1,counts['terminal_match_text'])
