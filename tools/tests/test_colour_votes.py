import unittest

from tools.board.colour_votes import decide, vote


A = {"a": .70, "b": .30}
B = {"a": .30, "b": .70}
TIE = {"a": .80, "b": .80}


class ColourVotesTest(unittest.TestCase):
    def test_base_does_not_use_fallback(self):
        self.assertEqual(("a", "a"), decide([A].__getitem__))

    def test_guard_score_margin_and_invalid(self):
        for scores in ({"a": .49, "b": .1}, {"a": .8, "b": .66}, TIE,
                       {"a": .9}, {"a": .9, "b": float("nan")}):
            self.assertIsNone(vote(scores))
        self.assertEqual("a", vote({"a": .50, "b": .35}))

    def test_only_within_pair_agreement_counts(self):
        self.assertEqual((None, None), decide([TIE, A, B, A, TIE].__getitem__))
        self.assertEqual((None, "a"), decide([TIE, TIE, B, A, A].__getitem__))

    def test_pair_conflict_abstains(self):
        self.assertEqual((None, None), decide([TIE, A, A, B, B].__getitem__))
        self.assertEqual((None, "a"), decide([TIE, A, A, A, A].__getitem__))
