import contextlib
import io
import unittest

from tools.board.audit_battle_outcome_metadata import (
    Reading, audit, bracket, load_inputs, parse_hp, resolve_samples,
)


class BattleOutcomeMetadataTest(unittest.TestCase):
    def test_pinned_real_metadata_yields_no_outcomes(self):
        windows, readings = load_inputs()
        self.assertEqual(22, len(windows))
        self.assertEqual(233, len(readings))
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            strict, wide = audit(windows, readings)
        self.assertEqual({"missing_pair":18, "ring_decreased":1, "ring_unchanged":3}, strict)
        self.assertEqual({"missing_pair":12, "ring_decreased":1, "ring_unchanged":9}, wide)
        self.assertEqual(22, out.getvalue().count("outcome=UNKNOWN"))
        self.assertIn("admitted_outcomes 0", out.getvalue())

    def test_readability_not_guessed_and_conflicting_sources_rejected(self):
        self.assertIsNone(parse_hp("-"))
        self.assertIsNone(parse_hp("?"))
        self.assertEqual(0, parse_hp("0"))
        with self.assertRaises(ValueError):
            parse_hp("101")
        self.assertEqual([Reading(10, 95, "dense+native")], resolve_samples([
            (10,95,"dense"),(10,95,"native"),(11,90,"dense"),(11,91,"native"),
            (12,None,"native"),(12,90,"dense")]))

    def test_explicit_bounds_and_no_interpolation(self):
        w=(190,196,223)
        rows=[Reading(373,100,"dense"),Reading(454,95,"dense")]
        self.assertEqual((None,None,"missing_pair"), bracket(w,[w],rows))
        rows += [Reading(374,100,"native")]
        a,b,kind=bracket(w,[w],rows)
        self.assertEqual((374,454,"ring_decreased"),(a.half_second,b.half_second,kind))
        self.assertEqual((None,None,"missing_pair"), bracket(w,[w],[Reading(390,100,"native")]))

    def test_equal_or_changed_health_never_yields_winner(self):
        w=(190,196,223)
        for hp,kind in ((95,"ring_unchanged"),(86,"ring_decreased"),(100,"ring_increased")):
            a,b,result=bracket(w,[w],[Reading(390,95,"dense"),Reading(454,hp,"native")])
            self.assertEqual(kind,result)
            self.assertIsNotNone(a)
            self.assertIsNotNone(b)

    def test_reject_crossing_other_indexed_candidate(self):
        w=(190,196,223)
        other=(227,232,240)
        rows=[Reading(390,95,"dense"),Reading(454,86,"native")]
        self.assertEqual((None,None,"other_candidate_overlap"),
                         bracket(w,[w,other],rows,wide=True))
