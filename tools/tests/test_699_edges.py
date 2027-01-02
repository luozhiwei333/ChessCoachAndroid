import unittest

from tools.board.replay_699_edges import SIZE, edge, flash, trace


class EdgeTest(unittest.TestCase):
    def setUp(self):
        self.frame = bytearray(SIZE)
        for dx in (-52, -51, -50, -49, 0, 1, 2, 3):
            self.paint(dx, (120, 210, 100))

    def paint(self, dx, rgb, rows=3):
        for y in range(114, 114 + rows):
            k = 3 * (300 * y + 226 + dx)
            self.frame[k:k+3] = bytes(rgb)

    def state(self):
        return edge(self.frame, 226, 114)

    def test_terminal_sequence(self):
        self.assertEqual("G", self.state())
        self.paint(2, (200, 170, 15))
        self.paint(3, (20, 20, 20))
        self.assertEqual("Y", self.state())
        self.paint(2, (30, 30, 30))
        self.assertEqual("D", self.state())

    def test_left_occlusion_and_outside_motion(self):
        self.paint(-52, (255, 90, 0), 2)
        self.assertEqual("?", self.state())
        self.paint(-52, (120, 210, 100))
        self.paint(4, (120, 210, 100))
        self.assertEqual("?", self.state())

    def test_ambiguous_edge_and_flash_are_separate(self):
        self.paint(2, (255, 200, 10))
        self.assertEqual("?", self.state())
        self.assertEqual(3, flash(self.frame, 184, 110))
        self.assertEqual(0, flash(self.frame, 184, 136))

    def test_wrong_source_rejected(self):
        for data in (b"", bytes(48 * SIZE)):
            with self.assertRaises(ValueError):
                trace(data)
