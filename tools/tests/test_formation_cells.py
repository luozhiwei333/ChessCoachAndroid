import unittest

from tools.board.formation_cells import PROFILES, panel_risk, pairs, project, stable_cells


class FormationCellsTest(unittest.TestCase):
    def test_rotation_and_front_to_back(self):
        self.assertEqual((0, 0), project("A", "green", (517, 279)))
        self.assertEqual((3, 0), project("A", "orange", (1039, 77)))
        self.assertEqual((0, 2), project("B", "orange", (853, 199)))
        self.assertEqual((3, 6), project("B", "green", (1165, 446)))

    def test_unknown_camera_and_unresolved_ranks(self):
        self.assertNotIn(1864, PROFILES)
        self.assertIsNone(project(None, "green", (517, 279)))
        self.assertIsNone(project("B", "green", (619, 335)))
        self.assertIsNone(project("A", "orange", (887, 137)))
        self.assertIsNone(project("B", "orange", (1107, 211)))
        self.assertIsNone(project("B", "green", (590, 246)))

    def test_no_forced_assignment_or_frame_reuse(self):
        a = [(517, 279)]
        self.assertEqual([], stable_cells("A", "green", a, []))
        self.assertEqual([], stable_cells("A", "green", a, [(517, 286)]))
        self.assertEqual([], stable_cells("A", "green", a, [(532, 279)]))
        self.assertEqual([(0, 0)], stable_cells("A", "green", a, [(531, 285)]))

    def test_mutual_unique_even_near_boundary(self):
        a, b = [(530, 250)], [(529, 249), (537, 250)]
        self.assertEqual([], pairs(a, b))
        self.assertEqual([], pairs(b, a))
        self.assertEqual([], stable_cells("A", "green", a, b))
        self.assertEqual([], stable_cells("A", "green", a, b[1:]))

    def test_unpaired_competitor_invalidates_same_cell(self):
        a = [(517, 245), (517, 265), (702, 245)]
        b = [(702, 243), (517, 245)]
        self.assertEqual(2, len(pairs(a, b)))
        self.assertEqual([(0, 2)], stable_cells("A", "green", a, b))
        self.assertEqual([(0, 2)], stable_cells("A", "green", b, a))

    def test_dark_region_or_widespread_cover(self):
        self.assertTrue(panel_risk([.65] + [.05]*6, .1))
        self.assertTrue(panel_risk([.30]*4 + [.12]*3, .1))
        self.assertFalse(panel_risk([.25]*7, .1))

    def test_bad_strip_counts_or_fractions_block(self):
        for bad in ([], [.10]*6, [.10]*8, [float("nan")]*7, [-.1]*7):
            self.assertTrue(panel_risk(bad, .1))

    def test_bright_panel_boundary_and_invalid_edge(self):
        for edge in (.65, 1, float("nan"), -.01):
            self.assertTrue(panel_risk([.05]*7, edge))
