from fractions import Fraction
import unittest

from tools.board.scan_native_panels import ICONS, SIZE, WIDTH, icon_count, timestamps


class NativePanelTest(unittest.TestCase):
    def test_zero_hp_and_unrelated_screens(self):
        frame = bytearray(SIZE)
        self.assertEqual(0, icon_count(frame))
        for x, y, color in ICONS[:5]:
            offset = (y * WIDTH + x) * 3
            frame[offset:offset+3] = bytes(color)
        self.assertEqual(5, icon_count(frame))
        with self.assertRaises(ValueError):
            icon_count(frame[:-1])

    def test_nonuniform_timing(self):
        lines = ["[showinfo] config in time_base: 1/90000, frame_rate: 30/1"]
        lines.extend(f"[showinfo] n: {i} pts: {pts} pts_time:0"
                     for i, pts in enumerate((23, 3023, 9024)))
        self.assertEqual((Fraction(1, 90000), [23, 3023, 9024]), timestamps(lines, 3))
        for broken in (lines[1:], lines[:-1], lines[:2]+lines[3:], lines+lines[:1],
                       lines[:-1]+["showinfo n: 2 pts: 23 pts_time:0"]):
            with self.assertRaises(ValueError):
                timestamps(broken, 3)
