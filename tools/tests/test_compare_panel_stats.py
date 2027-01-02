import unittest
from tools.data.compare_panel_stats import differences, FIELDS


class ComparePanelTest(unittest.TestCase):
    def setUp(self):
        self.groups = {"x": {1: {"name": "X"}, 2: dict.fromkeys(FIELDS, "1.00")}}
        self.panel = dict(name="X", stars=2, visible=dict.fromkeys(FIELDS, 1))

    def test_select_star_and_ignore_current_mana(self):
        self.panel["visible"]["currentMP"] = 99
        self.assertEqual([], differences(self.groups, self.panel))
        self.panel["visible"]["attackSpeed"] = "0.9"
        self.assertEqual(["attackSpeed"], differences(self.groups, self.panel))

    def test_no_guessing(self):
        with self.assertRaises(ValueError):
            differences(dict(self.groups, y=self.groups["x"]), self.panel)
        with self.assertRaises(ValueError):
            differences(self.groups, dict(self.panel, stars=True))
        del self.panel["visible"]["armor"]
        with self.assertRaises(KeyError):
            differences(self.groups, self.panel)
