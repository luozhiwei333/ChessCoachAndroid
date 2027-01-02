import unittest

from tools.board.replay_impact_timing import SIZE, audit, pulses, terminal


class ImpactTimingTest(unittest.TestCase):
    def test_reports_onset_and_dark_tick_in_each_column(self):
        self.assertEqual({3: [(-2, 6), (-1, 5)]},
                         pulses(["GGGG"] * 3 + ["GGYY", "GGYY", "GGYD", "GGDD", "GGDD"]))

    def test_no_gap_filling_or_one_frame_flash(self):
        for s in ("GGGY?YDD", "GGGYY?DD", "GGGYDD", "GGGYYD", "GG?YYDD", "GGGYYGG"):
            self.assertEqual({}, pulses(["GGG" + c for c in s]))

    def test_motion_between_columns_does_not_count_as_persistence(self):
        self.assertEqual({}, pulses(["GGGG"] * 3 + ["GGGY", "GGYD", "GGDD", "GGDD"]))

    def test_opening_width_and_guard(self):
        for width in (56, 57):
            frame = bytearray(SIZE)
            for y in range(3):
                k = 3 * (300 * y + 10)
                frame[k:k + width * 3] = bytes((110, 205, 100)) * width
            self.assertEqual("GGGG", terminal(frame, 10, 0, width))
            for y in (0, 1):
                k = 3 * (300 * y + 10)
                frame[k:k+3] = bytes(3)
            self.assertEqual("????", terminal(frame, 10, 0, width))

    def test_wrong_crop_rejected(self):
        with self.assertRaises(ValueError):
            list(audit(333, bytes(48 * SIZE)))
