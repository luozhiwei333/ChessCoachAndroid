import unittest

from tools.board.formation_cells import PROFILES, pairs, project, stable_cells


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
