import unittest
from hashlib import sha256

from tools.board.audit_outline_windows import SIZE, WINDOWS, checked


class WindowTest(unittest.TestCase):
    def test_disjoint_from_three_tuning_windows(self):
        ids, seconds, digests = zip(*WINDOWS)
        self.assertTrue(set(ids).isdisjoint({333, 699, 932}))
        for field in (ids, seconds, digests):
            self.assertEqual(8, len(set(field)))

    def test_reject_swapped_or_truncated_data(self):
        data = bytes(48 * SIZE)
        self.assertIs(data, checked(data, sha256(data).hexdigest()))
        with self.assertRaises(ValueError):
            checked(data, WINDOWS[0][2])
        with self.assertRaises(ValueError):
            checked(b"", sha256(b"").hexdigest())
