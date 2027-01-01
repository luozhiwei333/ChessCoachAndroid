import unittest
from tools.board.part_retrieval import part_consensus,eligible_gallery

class PartRetrievalTest(unittest.TestCase):
    def test_requires_torso_and_another(self):
        self.assertEqual("a",part_consensus(["a","a",None]))
        self.assertEqual("a",part_consensus([None,"a","a"]))
        self.assertIsNone(part_consensus(["a",None,"a"]))
        self.assertIsNone(part_consensus([None,"a",None]))

    def test_conflict_and_short_input_rejected(self):
        self.assertIsNone(part_consensus(["a","a","b"]))
        self.assertIsNone(part_consensus(["a","a"]))
        self.assertIsNone(part_consensus([None,None,None]))

    def test_exclude_query_window_even_when_last_reference(self):
        refs=[("a","a",1),("b","b",2)]
        self.assertIsNone(eligible_gallery(refs,"a",["a","b"]))
        self.assertEqual({"a":[1],"b":[2]},eligible_gallery(refs,"c",["a","b"]))

    def test_additional_window_only_uses_independent_reference(self):
        refs=[("a","a",1),("a","c",3),("b","b",2)]
        self.assertEqual({"a":[3],"b":[2]},eligible_gallery(refs,"a",["a","b"]))
        self.assertIsNone(eligible_gallery(refs+[("c","c",None)],"a",["a","b","c"]))
