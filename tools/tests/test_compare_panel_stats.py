import json
from pathlib import Path
import unittest
from tools.data.compare_panel_stats import differences, FIELDS, reviewed_context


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


class PanelContextTest(unittest.TestCase):
    def test_only_one_empty_preparation_panel(self):
        path = Path(__file__).resolve().parents[2] / "docs/JCC_PANEL_OBSERVATIONS.json"
        data = json.loads(path.read_text(encoding="utf8"))
        panels = data["panels"]
        tags = [reviewed_context(row, data["hz"]) for row in panels]
        self.assertEqual([("preparation", "equipped"), ("combat", "empty"),
                          ("preparation", "empty"), ("combat", "equipped")], tags)
        self.assertEqual(["瑟提"], [p["name"] for p, tag in zip(panels, tags)
                                   if tag == ("preparation", "empty")])

    def test_unknown_phase_stays_unknown_and_bad_alignment_rejected(self):
        row = dict(context=dict(second=11, phase="unknown"), tick=47, occupied=0)
        self.assertEqual(("unknown", "empty"), reviewed_context(row, 4))
        for edit in (dict(tick=48), dict(tick=43), dict(occupied=False), dict(occupied=4)):
            with self.assertRaises(ValueError):
                reviewed_context(dict(row, **edit), 4)
