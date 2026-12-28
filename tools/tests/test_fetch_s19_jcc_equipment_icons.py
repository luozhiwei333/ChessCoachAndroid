import importlib.util
import json
import os
import sys
import unittest

TOOLS_DIR = os.path.dirname(os.path.dirname(__file__))
sys.path.insert(0, TOOLS_DIR)
SCRIPT = os.path.join(TOOLS_DIR, "fetch_s19_jcc_equipment_icons.py")
SPEC = importlib.util.spec_from_file_location("fetch_s19_jcc_equipment_icons", SCRIPT)
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class FetchS19JccEquipmentIconsTest(unittest.TestCase):
    def test_parses_current_patch_equipment_rows(self):
        rows = [
            {"equipId": "item_1", "name": "无尽之刃",
             "icon": "https://img.dataj.cc/item_1.png", "sampleCount": 100}
        ]
        flight = 'prefix "initialRows":' + json.dumps(rows, ensure_ascii=False) + " suffix"
        html = "S19 19.2d " + "self.__next_f.push([1," + json.dumps(flight, ensure_ascii=False) + "])"
        entries = MODULE.parse_equipment_page(html)
        self.assertEqual(1, len(entries))
        self.assertEqual("item_1", entries[0]["id"])
        self.assertEqual("无尽之刃", entries[0]["name"])
        self.assertEqual("19.2d", entries[0]["sourceVersion"])

    def test_derives_stable_id_when_page_has_no_source_id(self):
        rows = [{"name": "装备甲", "icon": "https://img.dataj.cc/a.png"}]
        flight = 'prefix "initialRows":' + json.dumps(rows, ensure_ascii=False) + " suffix"
        html = "S19 19.2d " + "self.__next_f.push([1," + json.dumps(flight, ensure_ascii=False) + "])"
        a = MODULE.parse_equipment_page(html)[0]["id"]
        b = MODULE.parse_equipment_page(html)[0]["id"]
        self.assertEqual(a, b)
        self.assertTrue(a.startswith("jcc_s19_item_"))


    def test_accepts_version_identity_embedded_in_flight_payload(self):
        rows = [{"name": "装备乙", "icon": "https://img.dataj.cc/b.png"}]
        flight = 'S19 19.2d "initialRows":' + json.dumps(rows, ensure_ascii=False)
        html = "self.__next_f.push([1," + json.dumps(flight, ensure_ascii=False) + "])"
        self.assertEqual("装备乙", MODULE.parse_equipment_page(html)[0]["name"])


    def test_accepts_current_patch_identity_from_homepage_proof(self):
        rows = [{"name": "装备丙", "icon": "https://img.dataj.cc/c.png"}]
        flight = '"initialRows":' + json.dumps(rows, ensure_ascii=False)
        html = "self.__next_f.push([1," + json.dumps(flight, ensure_ascii=False) + "])"
        self.assertEqual(
            "装备丙",
            MODULE.parse_equipment_page(html, identity_html="S19 19.2d")[0]["name"]
        )


    def test_external_audit_can_supply_version_proof_explicitly(self):
        rows = [{"name": "装备丁", "icon": "https://img.dataj.cc/d.png"}]
        flight = '"initialRows":' + json.dumps(rows, ensure_ascii=False)
        html = "self.__next_f.push([1," + json.dumps(flight, ensure_ascii=False) + "])"
        with self.assertRaises(ValueError):
            MODULE.parse_equipment_page(html)
        entries = MODULE.parse_equipment_page(html, allow_external_proof=True)
        self.assertEqual("external_web_audit", entries[0]["patchProofMethod"])


    def test_reads_official_tencent_picture_field(self):
        rows = [{"equipId": 2028, "name": "石像鬼石板甲",
                 "picture": "https://game.gtimg.cn/images/lol/act/jkzlk/gamedata/equip/2248.png"}]
        flight = '"initialRows":' + json.dumps(rows, ensure_ascii=False)
        html = "self.__next_f.push([1," + json.dumps(flight, ensure_ascii=False) + "])"
        entry = MODULE.parse_equipment_page(html, identity_html="S19 19.2d")[0]
        self.assertEqual("2028", entry["id"])
        self.assertEqual("https://game.gtimg.cn/images/lol/act/jkzlk/gamedata/equip/2248.png", entry["sourceUrl"])

    def test_rejects_wrong_patch_or_missing_icon(self):
        with self.assertRaises(ValueError):
            MODULE.parse_equipment_page("S19 19.1")
        rows = [{"name": "无图标装备"}]
        flight = 'prefix "initialRows":' + json.dumps(rows, ensure_ascii=False) + " suffix"
        html = "S19 19.2d " + "self.__next_f.push([1," + json.dumps(flight, ensure_ascii=False) + "])"
        with self.assertRaises(ValueError):
            MODULE.parse_equipment_page(html)


if __name__ == "__main__":
    unittest.main()
