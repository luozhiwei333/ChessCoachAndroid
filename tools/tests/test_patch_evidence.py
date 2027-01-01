import unittest
from tools.data.audit_jcc_public_battle_data import compare_vectors


class PatchEvidenceTest(unittest.TestCase):
    def check(self, old, new, expected):
        changes = [dict(target="A", before="10/20", after="15/25")]
        self.assertEqual([expected], compare_vectors(old, new, changes))

    def row(self, value, skill="x"):
        return dict(name="A", skillName=skill, skillValueDesc=value)

    def test_transition(self):
        self.check([self.row("10 / 20%")], [self.row("15/25%")], "transition")

    def test_alias_and_unknown(self):
        a, b = self.row("10/20"), self.row("15/25")
        self.check([a, a], [b], "ambiguous")
        self.check([a], [], "ambiguous")
        self.check([a], [self.row("15/25", "y")], "skill_unknown_or_changed")

    def test_unresolved(self):
        for x in ("10/20/30", "110/20", "10/20.5", "10/20;15/25", None, "15/25"):
            self.check([self.row(x)], [self.row("15/25")], "unresolved")

    def test_prefix_is_only_a_diagnostic(self):
        from contextlib import redirect_stdout
        from io import StringIO
        from tools.data.audit_jcc_public_battle_data import diagnose
        buf = StringIO()
        with redirect_stdout(buf):
            diagnose([self.row("15/25/35")], {"A", "B"},
                     [dict(target="A", before="10/20", after="15/25")])
        self.assertIn("VECTOR_SCOPE 1 missing prefix_only", buf.getvalue())
        self.assertIn("absent_sorted_1based [2]", buf.getvalue())
        self.assertNotIn("15/25", buf.getvalue())
        self.check([self.row("10/20")], [self.row("15/25/35")], "unresolved")

    def test_stat_check_needs_unique_one_star_and_named_field(self):
        from tools.data.audit_jcc_public_battle_data import stat_check
        refs = [("19.2", "A", "armor", 65)]
        row = {"name": "A", "armor": "65", "$star": 1}
        self.assertEqual(["match"], stat_check([row], refs))
        for records, issue in [
            ([row, row], "missing_or_ambiguous"), ([], "missing_or_ambiguous"),
            ([{**row, "$star": 2}], "unverified_star"),
            ([{**row, "armor": 60, "initHP": 65}], "different"),
            ([{**row, "armor": True}], "non_numeric"),
            ([{**row, "armor": "nan"}], "non_numeric"),
        ]:
            self.assertEqual([issue], stat_check(records, refs))

    def test_reject_changed_snapshot_before_parsing(self):
        from io import BytesIO
        from unittest.mock import patch
        from tools.data.audit_jcc_public_battle_data import get, INDEX
        data = BytesIO(b"{}")
        data.geturl = lambda: INDEX
        with patch("tools.data.audit_jcc_public_battle_data.urlopen", return_value=data):
            with self.assertRaisesRegex(RuntimeError, "Source drift"):
                get(INDEX, "0"*64)

    def test_structural_rows_never_promote_an_inferred_star(self):
        from tools.data.audit_jcc_public_battle_data import row_evidence, stat_check
        refs = [("19.2", "A", "armor", 65)]
        base = dict(name="A", armor=65, heroType=0, showHeroTag=1)
        rows = [(n, base) for n in range(1, 5)]
        self.assertEqual(["all_rows"], row_evidence({"x": rows}, refs))
        self.assertEqual(["unverified_star"], stat_check([base], refs))
        mixed = [(n, dict(base, armor=64+n)) for n in range(1, 5)]
        self.assertEqual(["lowest_only"], row_evidence({"x": mixed}, refs))
        self.assertEqual(["incomplete"], row_evidence({"x": rows[1:]}, refs))
        self.assertEqual(["ambiguous"], row_evidence({"x": rows, "y": mixed}, refs))
