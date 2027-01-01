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
