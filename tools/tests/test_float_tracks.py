import unittest

from tools.board.replay_float_tracks import CROPS, SIZE, components, nearest, pairs, review, tracks


class FloatTracksTest(unittest.TestCase):
    def test_component_pair_and_screen_edge(self):
        frame = bytearray(SIZE)
        for x in (288, 296):
            for y in range(192, 200):
                k = 3 * (y*300+x)
                frame[k:k+12] = bytes((225, 110, 30))*4
        self.assertEqual([(293.5, 195.5, 8)], pairs(components(frame)))

    def test_shared_glyph_rejected(self):
        self.assertEqual([], pairs([(i, 20, 8, 10) for i in (0, 10, 20)]))

    def test_no_merge_split_or_gap(self):
        start, middle, end = [(10, 30, 20)], [(12, 25, 16)], [(17, 20, 10)]
        self.assertEqual(1, len(list(tracks([start, middle, end]))))
        for frames in ([start, middle, [], end], [start, middle, end*2],
                       [start*2, middle, end], [middle]*5):
            self.assertEqual([], list(tracks(frames)))

    def test_932_same_path_changes_nearest_bar(self):
        frames = [[(206, 105.5, 20)], [(210, 101.5, 20)], [(220, 91.5, 12)]]
        path, = tracks(frames)
        distances = [nearest(p, CROPS[932][1]) for p in path]
        self.assertEqual([((4,), (3,)), ((4,), (4,)), ((4,), (4,))], distances)

    def test_equidistant_candidates_preserved(self):
        bars = {0: (0, 0, 5), 1: (10, 0, 5)}
        self.assertEqual(((0, 1), (0, 1)), nearest((0, 7, 1, 8), bars))

    def test_unverified_replay_never_scanned(self):
        with self.assertRaises(ValueError):
            list(review(932, bytes(SIZE * 48)))
