import unittest

from tools.board.audit_ring_geometry import (
    SIZE, WIDTH, ORIGIN_X, ORIGIN_Y, geometry, integral, support, bucket)
from tools.board.replay_ring_lag import ring_candidates


def probes(cy,dx=0,dy=0):
    frame=bytearray(SIZE)
    for x,y in ((1567,cy),(1532,cy+34),(1508,cy+24),(1556,cy+24)):
        for oy in range(-2,3):
            i=3*((y+dy+oy-ORIGIN_Y)*WIDTH+x+dx-2-ORIGIN_X)
            frame[i:i+15]=bytes([230,190,20])*5
    return frame


class RingGeometryTest(unittest.TestCase):
    def test_zero_offset_agrees_and_includes_all_rows(self):
        f=bytearray(a|b for a,b in zip(probes(108),probes(226)))
        fixed,shifted=geometry(f)
        self.assertEqual((1,3),fixed)
        self.assertEqual(tuple(row for row,_,_ in ring_candidates(f)),fixed)
        self.assertEqual((1,3),tuple(row for row,*_ in shifted))
        self.assertEqual("FIXED_MULTIPLE",bucket(fixed,shifted))
        self.assertEqual((25,25,25,25),support(integral(f),108))

    def test_shift_only_is_never_fixed_identity(self):
        f=probes(167,6,8)
        fixed,shifted=geometry(f)
        self.assertEqual((),fixed)
        self.assertEqual((),tuple(row for row,_,_ in ring_candidates(f)))
        self.assertEqual(((2,10,6,8,25),),shifted)
        self.assertEqual("SHIFT_ONLY_UNIQUE",bucket(fixed,shifted))

    def test_no_support_and_malformed_geometry(self):
        self.assertEqual(((),()),geometry(bytearray(SIZE)))
        self.assertEqual("NO_OFFSET_SUPPORT",bucket((),()))
        self.assertEqual("SHIFT_ONLY_MULTIPLE",bucket((),((1,1,0,0,10),(2,1,0,0,10))))
        with self.assertRaises(ValueError):
            geometry(bytearray(SIZE-1))
        with self.assertRaises(ValueError):
            support(integral(bytearray(SIZE)),226,0,9)
        with self.assertRaises(ValueError):
            bucket((1,),())
