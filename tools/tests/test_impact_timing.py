import unittest

from tools.board.replay_impact_timing import SIZE, audit, peer_warnings, pulses, terminal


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

    def test_932_occluded_peer_is_not_a_clear_control(self):
        samples = ["?GGG"] * 3 + ["?GGY"] * 2 + ["?GGD"] * 2
        peer = ["GGGG"] * 3 + ["????"] + ["GGGG"] * 3
        rows = [(2, samples, pulses(samples)), (3, peer, pulses(peer)), (4, ["GGGG"] * 7, {})]
        self.assertEqual({(2, 3): {3: "unknown"}}, peer_warnings(rows))

    def test_peer_warnings_include_inner_changes_and_partial_occlusion(self):
        rows = [(2, [], {3: [(-1, 5)]}), (3, ["GGGG"] * 4 + ["GGYG"], {}),
                (4, ["GGGG"] * 2 + ["G?GG"] * 3, {})]
        self.assertEqual({(2, 3): {3: "changing", 4: "unknown"}}, peer_warnings(rows))

    def test_missing_peer_sample_is_unknown(self):
        rows = [(2, [], {3: [(-1, 5)]}), (3, ["GGGG"] * 4, {})]
        self.assertEqual({(2, 3): {3: "unknown"}}, peer_warnings(rows))
