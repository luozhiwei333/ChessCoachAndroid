import importlib.util
import json
import os
import unittest
from unittest import mock
import urllib.error

SCRIPT = os.path.join(os.path.dirname(os.path.dirname(__file__)), "fetch_s19_jcc_augment_icons.py")
SPEC = importlib.util.spec_from_file_location("fetch_s19_jcc_augment_icons", SCRIPT)
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class FetchS19JccAugmentIconsTest(unittest.TestCase):
    def test_parses_set19_catalog_entries_and_keeps_source_provenance(self):
        payload = {
            "data": {
                "hex": [
                    {"id": "hex_1", "name": "测试符文", "descText": "测试描述",
                     "icon": "https://img.dataj.cc/hex_1.png", "level": 2,
                     "setId": 19, "version": "19.2d"}
                ]
            }
        }
        entries = MODULE.parse_catalog(json.dumps(payload).encode("utf-8"))
        self.assertEqual(1, len(entries))
        self.assertEqual("hex_1", entries[0]["id"])
        self.assertEqual("测试符文", entries[0]["name"])
        self.assertEqual("19.2d", entries[0]["sourceVersion"])


    def test_reconciles_by_id_and_name_and_attaches_description(self):
        stats = [{"id": "hex_1", "name": "测试符文", "sourceUrl": "https://img.dataj.cc/a.png"}]
        api = [{"id": "hex_1", "name": "测试符文", "sourceUrl": "https://img.dataj.cc/a.png",
                "description": "效果描述", "sourceVersion": "19.2d", "setId": "19"}]
        result = MODULE.reconcile_stats_with_catalog(stats, api)[0]
        self.assertTrue(result["apiMatched"])
        self.assertEqual("id_and_name", result["apiMatchMethod"])
        self.assertEqual("效果描述", result["description"])
        self.assertEqual("19.19.1", result["apiVersion"])

    def test_reconciles_by_name_and_icon_when_ids_differ(self):
        stats = [{"id": "stats_1", "name": "测试符文", "sourceUrl": "https://img.dataj.cc/a.png"}]
        api = [{"id": "api_9", "name": "测试符文", "sourceUrl": "https://cdn.example/a.png",
                "description": "效果", "sourceVersion": "19.19.1", "setId": "19"}]
        result = MODULE.reconcile_stats_with_catalog(stats, api)[0]
        self.assertTrue(result["apiMatched"])
        self.assertEqual("name_and_icon", result["apiMatchMethod"])

    def test_rejects_cross_patch_api_description_even_when_id_and_name_match(self):
        stats = [{"id": "hex_1", "name": "测试符文",
                  "sourceUrl": "https://img.dataj.cc/a.png",
                  "description": "当前19.2d页面描述"}]
        api = [{"id": "hex_1", "name": "测试符文",
                "sourceUrl": "https://img.dataj.cc/a.png",
                "description": "旧版本描述", "sourceVersion": "19.19.1", "setId": "19"}]
        result = MODULE.reconcile_stats_with_catalog(stats, api)[0]
        self.assertFalse(result["apiMatched"])
        self.assertIsNone(result["apiId"])
        self.assertEqual("当前19.2d页面描述", result["description"])

    def test_rejects_api_rows_without_exact_patch_identity(self):
        stats = [{"id": "hex_1", "name": "测试符文",
                  "sourceUrl": "https://img.dataj.cc/a.png"}]
        for api_row in (
            {"id": "hex_1", "name": "测试符文", "sourceUrl": "https://img.dataj.cc/a.png",
             "description": "描述", "sourceVersion": "19.2d", "setId": "18"},
            {"id": "hex_1", "name": "测试符文", "sourceUrl": "https://img.dataj.cc/a.png",
             "description": "描述", "sourceVersion": "", "setId": "19"},
        ):
            result = MODULE.reconcile_stats_with_catalog(stats, [api_row])[0]
            self.assertFalse(result["apiMatched"])

    def test_does_not_reconcile_same_name_with_different_icon(self):
        stats = [{"id": "stats_1", "name": "测试符文", "sourceUrl": "https://img.dataj.cc/a.png"}]
        api = [{"id": "api_9", "name": "测试符文", "sourceUrl": "https://cdn.example/b.png",
                "description": "效果", "sourceVersion": "19.19.1", "setId": "19"}]
        result = MODULE.reconcile_stats_with_catalog(stats, api)[0]
        self.assertFalse(result["apiMatched"])
        self.assertEqual("", result["description"])

    def test_rejects_missing_or_empty_catalog(self):
        for payload in ({"data": {}}, {"data": {"hex": []}}):
            with self.assertRaises(ValueError):
                MODULE.parse_catalog(json.dumps(payload).encode("utf-8"))


    def test_rejects_cross_set_catalog_rows(self):
        payload = {"data": {"hex": [
            {"id": "hex_1", "name": "错误赛季", "setId": 18, "version": "19.2d",
             "icon": "https://img.dataj.cc/hex_1.png"}
        ]}}
        with self.assertRaises(ValueError):
            MODULE.parse_catalog(json.dumps(payload).encode("utf-8"))

    def test_rejects_old_or_missing_patch_identity(self):
        for row in (
            {"id": "old", "name": "旧版本", "setId": 19, "version": "19.1"},
            {"id": "missing", "name": "无版本", "setId": 19},
            {"id": "no_set", "name": "无赛季", "version": "19.2d"},
        ):
            payload = {"data": {"hex": [row]}}
            with self.assertRaises(ValueError):
                MODULE.parse_catalog(json.dumps(payload).encode("utf-8"))

    def test_rejects_duplicate_ids(self):
        row = {"id": "same", "name": "符文", "setId": 19, "version": "19.2d",
               "icon": "https://img.dataj.cc/a.png"}
        payload = {"data": {"hex": [row, row]}}
        with self.assertRaises(ValueError):
            MODULE.parse_catalog(json.dumps(payload).encode("utf-8"))

    def test_detects_png_jpeg_and_webp_signatures(self):
        self.assertEqual(".png", MODULE.image_extension(b"\x89PNG\r\n\x1a\nrest", ""))
        self.assertEqual(".jpg", MODULE.image_extension(b"\xff\xd8\xffrest", ""))
        self.assertEqual(".webp", MODULE.image_extension(b"RIFF0000WEBPrest", ""))

    def test_get_bytes_retries_transient_network_errors(self):
        response = mock.MagicMock()
        response.__enter__.return_value.read.return_value = b"image-bytes"
        response.__enter__.return_value.headers.get.return_value = "image/png"
        with mock.patch.object(MODULE.urllib.request, "urlopen",
                               side_effect=[urllib.error.URLError("TLS timeout"),
                                            TimeoutError("read timeout"), response]) as fetch, \
             mock.patch.object(MODULE.time, "sleep") as sleep:
            body, content_type = MODULE.get_bytes("https://cdn.example/icon.png")
        self.assertEqual(b"image-bytes", body)
        self.assertEqual("image/png", content_type)
        self.assertEqual(3, fetch.call_count)
        self.assertEqual(2, sleep.call_count)

    def test_get_bytes_does_not_retry_missing_assets(self):
        missing = urllib.error.HTTPError("https://cdn.example/missing.png", 404,
                                         "Not Found", {}, None)
        with mock.patch.object(MODULE.urllib.request, "urlopen", side_effect=missing) as fetch, \
             mock.patch.object(MODULE.time, "sleep") as sleep:
            with self.assertRaises(urllib.error.HTTPError):
                MODULE.get_bytes("https://cdn.example/missing.png")
        self.assertEqual(1, fetch.call_count)
        sleep.assert_not_called()


    def test_parses_version_pinned_next_flight_stats_page_fallback(self):
        rows = [
            {"hexId": "augment_19_a", "name": "四喜临门",
             "icon": "https://img.dataj.cc/a.png", "sampleCount": 100}
        ]
        flight = 'prefix "initialRows":' + json.dumps(rows, ensure_ascii=False) + " suffix"
        html = "S19 19.2d " + "self.__next_f.push([1," + json.dumps(flight, ensure_ascii=False) + "])"
        entries = MODULE.entries_from_stats_page(html)
        self.assertEqual(1, len(entries))
        self.assertEqual("augment_19_a", entries[0]["id"])
        self.assertEqual("四喜临门", entries[0]["name"])
        self.assertEqual("19.2d", entries[0]["sourceVersion"])


    def test_accepts_patch_identity_from_homepage_when_stats_page_is_dynamic(self):
        rows = [{"hexId": "augment_b", "name": "便携锻炉",
                 "icon": "https://img.dataj.cc/b.png"}]
        flight = '"initialRows":' + json.dumps(rows, ensure_ascii=False)
        html = "self.__next_f.push([1," + json.dumps(flight, ensure_ascii=False) + "])"
        entries = MODULE.entries_from_stats_page(html, identity_html="S19 19.2d")
        self.assertEqual("便携锻炉", entries[0]["name"])


    def test_external_audit_can_supply_version_proof_explicitly(self):
        rows = [{"hexId": "augment_c", "name": "便携锻炉",
                 "icon": "https://img.dataj.cc/c.png"}]
        flight = '"initialRows":' + json.dumps(rows, ensure_ascii=False)
        html = "self.__next_f.push([1," + json.dumps(flight, ensure_ascii=False) + "])"
        with self.assertRaises(ValueError):
            MODULE.entries_from_stats_page(html)
        entries = MODULE.entries_from_stats_page(html, allow_external_proof=True)
        self.assertEqual("external_web_audit", entries[0]["patchProofMethod"])

    def test_rejects_stats_page_from_wrong_patch(self):
        with self.assertRaises(ValueError):
            MODULE.entries_from_stats_page("S19 19.1 no data payload")

    def test_rejects_non_image_payload(self):
        self.assertIsNone(MODULE.image_extension(b"<html>blocked</html>", "text/html"))


if __name__ == "__main__":
    unittest.main()
