import struct
import unittest
from tools.arm_spin.native_check import load_alignment


def image(align=16384):
    data = bytearray(120)
    data[:6] = b"\x7fELF\x02\x01"
    struct.pack_into("<HH", data, 16, 3, 183)
    struct.pack_into("<Q", data, 32, 64)
    struct.pack_into("<HH", data, 54, 56, 1)
    struct.pack_into("<II6Q", data, 64, 1, 0, 0, 0, 0, 120, 120, align)
    return data


class NativeCheckTest(unittest.TestCase):
    def test_different_load_alignment(self):
        for n in (4096, 16384):
            self.assertEqual(n, load_alignment(image(n)))

    def test_bad_headers_machine_and_segment(self):
        for offset, value in ((18, 62), (64, 0), (80, 1), (96, 121), (104, 119)):
            data = image()
            data[offset] = value
            with self.assertRaises(ValueError):
                load_alignment(data)
        for bad in (image()[:-1], image(0), image(17)):
            with self.assertRaises(ValueError):
                load_alignment(bad)
