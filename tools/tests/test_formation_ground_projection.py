import unittest

from tools.board.formation_ground_projection import (
    PROFILE, SIZE, grid_centers, project_ground, supported_cells,
)


class FormationGroundProjectionTest(unittest.TestCase):
    edges = {row: set(range(8)) for row in range(4)}

    def project(self, point, **kwargs):
        config = dict(profile=PROFILE, size=SIZE, placement_overlay=True,
                      panel_clear=True, ground_reviewed=True, edges=self.edges)
        config.update(kwargs)
        return project_ground(point, **config)

    def test_full_28_cell_manual_ground_grid_and_both_middle_rows(self):
        centers = grid_centers()
        self.assertEqual(28,len(centers))
        self.assertEqual(28,len(set(centers.values())))
        for cell, point in centers.items():
            self.assertEqual(cell,self.project(point))

    def test_unknown_camera_or_missing_overlay_never_projected(self):
        for config in ({"profile":"B"},{"profile":None},{"size":(1280,576)},
                       {"placement_overlay":False},{"placement_overlay":None},
                       {"panel_clear":False},{"panel_clear":None},
                       {"ground_reviewed":False},{"ground_reviewed":None}):
            with self.subTest(config=config):
                self.assertIsNone(self.project((652,411),**config))

    def test_requires_two_sides_and_at_least_four_edges_in_same_row(self):
        self.assertNotIn((1,1),supported_cells({1:{1,2,3}}))
        self.assertIsNone(self.project((652,411),edges={1:{0,1,3,4,5,6}}))
        self.assertEqual((1,1),self.project((652,411),edges={1:{0,1,2,3}}))
        self.assertIsNone(self.project((652,411),edges={2:set(range(8))}))

    def test_no_nearest_fallback_between_rows_or_columns(self):
        for point in ((604,411),(652,440),(500,248),(-1,475),(1600,475),(float("nan"),411),None):
            with self.subTest(point=point):
                self.assertIsNone(self.project(point))

    def test_manual_ground_only_and_explicit_edge_bounds(self):
        self.assertEqual((2,1),self.project((598,475)))
        self.assertIsNone(self.project((598,475),ground_reviewed=False))
        self.assertIsNone(self.project((598,475),edges={2:{1,2,3,8}}))
