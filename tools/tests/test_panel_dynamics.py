from fractions import Fraction
import unittest
from tools.board.replay_panel_dynamics import bar_width, split_runs, transition_bounds


class PanelDynamicsTest(unittest.TestCase):
    def test_split_on_gap_not_elapsed_time(self):
        rows = [dict(index=i, pts=t) for i,t in ((1,1),(2,45),(4,46))]
        self.assertEqual([rows[:2],rows[2:]], split_runs(rows))
        with self.assertRaises(ValueError):
            split_runs(rows + [rows[-1]])
        with self.assertRaises(ValueError):
            split_runs(rows + [dict(index=5, pts=45)])

    def test_edges_use_pts(self):
        self.assertEqual((Fraction(1,3), Fraction(2,3)),
                         transition_bounds(30, 60, Fraction(1,90)))
        with self.assertRaises(ValueError):
            transition_bounds(40, 40, Fraction(1,90))

    def test_disagreeing_scanlines_unknown(self):
        frame = bytearray(336*608*3)
        self.assertEqual(0, bar_width(frame))
        for y, expected in ((190, None), (203, 285)):
            start = (336*y+25)*3
            frame[start:start+285*3] = bytes([20,80,90])*285
            self.assertEqual(expected, bar_width(frame))
