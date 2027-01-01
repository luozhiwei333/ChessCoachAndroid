import sys
import unittest
from unittest.mock import patch
from urllib.error import HTTPError, URLError
import ssl
from pathlib import Path

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"data"))
from audit_jcc_combat_field_inventory import (FIELDS,ui_labels,numeric,
    official_groups,profile,lexical_inventory,audit,get)

class CombatInventoryTests(unittest.TestCase):
    def test_ui_requires_label_field_adjacency(self):
        synthetic='t._v("生命："+t._s(t.hero_data.initHP.join("/")))'
        p=ui_labels(synthetic)
        self.assertTrue(p["initHP"])
        self.assertFalse(p["attackSpeed"])
        self.assertFalse(ui_labels(synthetic.replace("initHP","armor"))["initHP"])

    def test_full_rendering_binding_not_inference(self):
        js=";".join(f't._v("{label}："+t._s(t.hero_data.{field}.join("/")))'
                    for field,(label,_) in FIELDS.items())
        self.assertTrue(all(ui_labels(js).values()))
        with self.assertRaises(ValueError):
            audit({},dict(initHP=True))

    def test_nonfinite_negative_and_bool_are_unknown(self):
        for x in (float("nan"),float("inf"),"-1",True,None,{},[]):
            self.assertIsNone(numeric(x))
        self.assertEqual(str(numeric("1.5")),"1.5")

    def test_grouping_requires_four_rows(self):
        def row(star):
            return dict(setid="19",heroType="0",showHeroTag="1",name="Example",initHP=100*star)
        groups=official_groups({"setId":19,"data":{str(i)+"123":row(i) for i in range(1,5)}})
        self.assertEqual(profile(groups,"initHP")["star_constant_groups"],0)
        self.assertEqual(profile(groups,"initHP")["complete_groups"],1)
        self.assertEqual(profile(groups,"attackSpeed")["numeric_rows"],0)
        with self.assertRaises(ValueError):
            official_groups({"setId":19,"data":{"1123":row(1)}})

    def test_explicit_words_are_lexical_not_game_rule(self):
        inv=lexical_inventory("当前目标与最近的2名敌人；3格，持续1.5秒，50%")
        self.assertTrue(inv["current_target"])
        self.assertTrue(inv["nearest_enemy"])
        self.assertTrue(inv["numeric_grid_wording"])
        self.assertTrue(inv["numeric_seconds_wording"])
        self.assertTrue(inv["percent_wording"])
        self.assertFalse(inv["farthest_enemy"])
        # A negated literal still produces a mention; the parser intentionally
        # never interprets requirements, scope, priority or a dispatch target.
        self.assertTrue(lexical_inventory("不攻击所有敌人")["all_enemies"])

    def test_missing_or_placeholder_and_malformed_distance(self):
        self.assertIsNone(lexical_inventory(None))
        inv=lexical_inventory("相邻格，距离{range}格，-3格")
        self.assertTrue(inv["grid_wording"])
        self.assertTrue(inv["adjacent_cell"])
        self.assertTrue(inv["has_formula_placeholder"])
        self.assertFalse(inv["numeric_grid_wording"])

    def test_repeated_transient_503_stops_after_one_retry(self):
        with patch("audit_jcc_combat_field_inventory.urlopen",side_effect=HTTPError("https://example.invalid",503,"unavailable",None,None)) as call, patch("audit_jcc_combat_field_inventory.time.sleep") as pause:
            with self.assertRaises(HTTPError):
                get("hero")
            self.assertEqual(call.call_count,2)
            self.assertEqual(pause.call_count,1)

    def test_certificate_and_access_errors_are_not_retried(self):
        for err in (URLError(ssl.SSLCertVerificationError("certificate")),HTTPError("https://example.invalid",403,"forbidden",None,None)):
            with patch("audit_jcc_combat_field_inventory.urlopen",side_effect=err) as call, patch("audit_jcc_combat_field_inventory.time.sleep") as pause:
                with self.assertRaises((URLError,HTTPError)):
                    get("hero")
                self.assertEqual(call.call_count,1)
                pause.assert_not_called()

if __name__=="__main__":
    unittest.main()

