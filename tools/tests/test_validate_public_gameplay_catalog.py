import copy
import importlib.util
import json
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "tools" / "validate_public_gameplay_catalog.py"
SPEC = importlib.util.spec_from_file_location("validate_public_gameplay_catalog", SCRIPT)
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)
CATALOG = json.loads((ROOT / "data" / "public_gameplay_sources" / "s19_cn_video_catalog.json").read_text(encoding="utf-8"))

class PublicGameplayCatalogTest(unittest.TestCase):
    def test_repository_catalog_is_valid(self):
        self.assertEqual([], MODULE.validate_catalog(CATALOG))

    def test_rejects_non_https_url(self):
        data = copy.deepcopy(CATALOG)
        data["entries"][0]["url"] = "http://bilibili.com/video/BV1d6CTzgExe/"
        self.assertTrue(any("HTTPS" in error for error in MODULE.validate_catalog(data)))

    def test_rejects_duplicate_source_ids(self):
        data = copy.deepcopy(CATALOG)
        data["entries"][1]["id"] = data["entries"][0]["id"]
        self.assertTrue(any("duplicated" in error for error in MODULE.validate_catalog(data)))

    def test_rejects_download_without_creator_permission(self):
        data = copy.deepcopy(CATALOG)
        data["entries"][0]["downloadable"] = True
        self.assertTrue(any("creator permission" in error for error in MODULE.validate_catalog(data)))

    def test_rejects_patch_verified_from_title_only(self):
        data = copy.deepcopy(CATALOG)
        data["entries"][0]["patchVerified"] = True
        self.assertTrue(any("frame_verified" in error for error in MODULE.validate_catalog(data)))

    def test_rejects_unreviewed_frame_extraction(self):
        data = copy.deepcopy(CATALOG)
        data["entries"][0]["excludedUse"].remove("frame_extraction")
        self.assertTrue(any("must exclude restricted uses" in error for error in MODULE.validate_catalog(data)))

    def test_rejects_unsafe_policy_flags(self):
        data = copy.deepcopy(CATALOG)
        data["policy"]["automaticVideoDownload"] = True
        self.assertTrue(any("automaticVideoDownload" in error for error in MODULE.validate_catalog(data)))

if __name__ == "__main__":
    unittest.main()
