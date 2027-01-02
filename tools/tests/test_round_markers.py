import unittest

from tools.board.replay_round_markers import badge, direction, evidence, history


class RoundMarkersTest(unittest.TestCase):
    def test_three_signals_required(self):
        marks, badges, prior = ["cyan"]*4, ["orange"]*2, ["blue"]*2
        self.assertEqual("WEAK_WIN", direction(marks, badges, prior, 95, 95, 1, 1))
        self.assertEqual("WEAK_LOSS", direction(["red"]*4, prior, badges, 95, 86, 2, 1))
        for a, b, hp in ((marks, prior, 95), (marks, badges, 90),
                         (marks, badges, 96), (marks[:-1], badges, 95),
                         (marks[:3]+[None], badges, 95), (marks, [None]*2, 95),
                         (["red"]*4, prior, 95)):
            self.assertEqual("UNKNOWN", direction(a, b, prior, 95, hp, 1, 1))

    def test_badge_count_requires_increment_or_colour_change(self):
        def check(prior, before, after):
            return direction(["cyan"]*4, ["orange"]*2, prior, 63, 63, before, after)
        self.assertEqual("WEAK_WIN", check(["orange"]*2, 6, 7))
        self.assertEqual("WEAK_WIN", check([None]*2, 0, 1))
        for prior, old, new in ((["orange"]*2, 6, 1), (["blue"]*2, 1, 2),
                                (["blue","orange"], 1, 1), ([None]*2, 1, 1),
                                (["orange"]*2, 1, True)):
            self.assertEqual("UNKNOWN", check(prior, old, new))

    def test_unmapped_or_crossing_window_never_reads_pixels(self):
        for window in ((1864,1869,1877), (1911,1917,1926), (606,612,639)):
            self.assertEqual("UNKNOWN", evidence(window, [window,(670,675,680)],
                                                  lambda t: self.fail("unsafe read")))

    def test_timer_and_bright_overlay_abstain(self):
        class Solid:
            def __init__(self, rgb):
                self.rgb = rgb

            def getpixel(self, point):
                return self.rgb

        self.assertIsNone(history(Solid((50,120,130)), 290))
        self.assertIsNone(badge(Solid((220,120,130))))
        self.assertIsNone(badge(Solid((32,10,4))))
