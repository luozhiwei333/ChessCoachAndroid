import unittest

from tools.board.formation_occlusion_evidence import historical_brackets


class FormationOcclusionEvidenceTest(unittest.TestCase):
    def audit(self, before=((517, 250),), opening=(), after=((518, 251),), **kwargs):
        config = dict(seconds=(9, 10, 11), panel_flags=(False, True, False),
                      masks=((500, 230, 550, 270),))
        config.update(kwargs)
        return historical_brackets("A", "green", before, opening, after, **config)

    def test_bracket_requires_two_distinct_endpoint_observations(self):
        self.assertEqual([(0, 0)], self.audit())
        self.assertEqual([], self.audit(after=()))
        self.assertEqual([], self.audit(before=()))

    def test_panel_must_be_temporary_and_timing_exact(self):
        for flags in ((False, False, False), (True, True, False),
                      (False, True, True), (None, True, False)):
            with self.subTest(flags=flags):
                self.assertEqual([], self.audit(panel_flags=flags))
        for seconds in ((10, 10, 11), (9, 10, 12), (11, 10, 9)):
            with self.subTest(seconds=seconds):
                self.assertEqual([], self.audit(seconds=seconds))

    def test_unknown_or_missing_masks_abstain(self):
        for masks in ((), ((530, 230, 550, 270),),
                      ((0, 0, 1601, 720),), ((550, 230, 500, 270),),
                      ((500, 230, 518, 270),)):
            with self.subTest(masks=masks):
                self.assertEqual([], self.audit(masks=masks))

    def test_both_endpoints_must_be_inside_same_opaque_area(self):
        self.assertEqual([], self.audit(masks=((517, 250, 518, 251),
                                               (518, 251, 519, 252))))

    def test_cell_competition_or_movement_prevents_bracket(self):
        self.assertEqual([], self.audit(before=((517, 250), (517, 260))))
        self.assertEqual([], self.audit(after=((517, 250), (518, 251))))
        self.assertEqual([], self.audit(after=((518, 264),)))

    def test_opening_evidence_is_not_overwritten(self):
        self.assertEqual([], self.audit(opening=((517, 250),)))
        self.assertEqual([], self.audit(opening=((517, 275),)))
        # Close enough to be conflicting but outside allowed column projection.
        self.assertEqual([], self.audit(before=((531, 250),),
                                        after=((530, 250),), opening=((540, 250),)))
