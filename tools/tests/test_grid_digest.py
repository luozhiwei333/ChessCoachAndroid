import unittest
from dataclasses import replace

from tools.arm_spin.grid_digest import Block, counts, manifest, parse_report, compare


class GridDigestTest(unittest.TestCase):
    def test_exact_prefixes_and_order(self):
        expected=list(manifest())
        self.assertEqual(19,len(expected))
        self.assertEqual(("coarse",522240),expected[0])
        self.assertEqual([("dense08n",16384),("dense08p",16384)],expected[-2:])
        self.assertEqual(8388608,sum(n for _,n in expected[1:]))
        blocks=[Block(name,n,1,2,"1"*64,"2"*64,"3"*64) for name,n in expected]
        wire=";".join(b.wire() for b in blocks)
        self.assertEqual(blocks,parse_report(wire))
        self.assertEqual((1,2,18,36),counts(blocks))

    def test_reject_bad_or_missing_block(self):
        blocks=[Block(name,n,0,0,"1"*64,"2"*64,"3"*64).wire() for name,n in manifest()]
        cases=(blocks[:-1],blocks+[blocks[0]],blocks[::-1],
               [blocks[0].replace("522240","522239")]+blocks[1:],
               [blocks[0].replace(":0:0:",":522240:1:")]+blocks[1:],
               [blocks[0].replace("1"*64,"G"*64)]+blocks[1:],
               [blocks[0].replace(":0:0:",":00:0:")]+blocks[1:])
        for case in cases:
            with self.subTest(case=case[0][:40]), self.assertRaises(ValueError):
                parse_report(";".join(case))


    def test_compare_rejects_different_inputs_and_inconsistent_counts(self):
        left=[Block(name,n,0,0,"1"*64,"2"*64,"3"*64) for name,n in manifest()]
        right=left.copy()
        right[1]=replace(right[1],output_sha="4"*64)
        self.assertEqual(18,len(compare(left,right)["output_matches"]))
        self.assertEqual(19,len(compare(left,right)["range_matches"]))
        for changed in (replace(left[1],input_sha="5"*64),
                        replace(left[1],range_sha="5"*64),
                        replace(left[1],negative=1)):
            bad=left.copy()
            bad[1]=changed
            with self.assertRaises(ValueError):
                compare(left,bad)
