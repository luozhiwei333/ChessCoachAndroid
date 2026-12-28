#!/usr/bin/env python3
"""Validate a rights-aware index of public JCC CN gameplay video pages.

Metadata validation only: no video download, stream resolution, frame extraction,
or bypass of platform access controls.
"""
from __future__ import annotations
import argparse
import json
import re
import sys
from pathlib import Path
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_CATALOG = ROOT / "data" / "public_gameplay_sources" / "s19_cn_video_catalog.json"
ALLOWED_PLATFORMS = {"bilibili", "douyin"}
REQUIRED_FIELDS = {
    "id", "platform", "url", "title", "contentType",
    "gameVersionClaim", "gameVersionConfidence", "patchVerified",
    "pageMetadataObserved", "playableVideoVerified", "downloadable",
    "creatorPermission", "platformTermsReview", "allowedUse", "excludedUse",
}

def validate_catalog(data: object) -> list[str]:
    errors: list[str] = []
    if not isinstance(data, dict):
        return ["catalog root must be an object"]
    if data.get("schemaVersion") != 1:
        errors.append("schemaVersion must be 1")
    if data.get("productId") != "jcc_cn" or data.get("region") != "CN":
        errors.append("catalog identity must be jcc_cn / CN")
    if data.get("targetSet") != "19" or data.get("locale") != "zh_CN":
        errors.append("catalog must target S19 zh_CN")
    policy = data.get("policy")
    if not isinstance(policy, dict):
        errors.append("policy must be an object")
    else:
        if policy.get("fetchMode") != "metadata_only":
            errors.append("fetchMode must remain metadata_only")
        for key in ("automaticVideoDownload", "redistributeVideo",
                    "extractFramesWithoutRightsReview", "packageGameArtwork"):
            if policy.get(key) is not False:
                errors.append(f"policy.{key} must be false")
    entries = data.get("entries")
    if not isinstance(entries, list):
        return errors + ["entries must be an array"]
    seen_ids: set[str] = set()
    seen_urls: set[str] = set()
    for index, entry in enumerate(entries):
        prefix = f"entries[{index}]"
        if not isinstance(entry, dict):
            errors.append(f"{prefix} must be an object")
            continue
        missing = REQUIRED_FIELDS - entry.keys()
        if missing:
            errors.append(f"{prefix} missing fields: {', '.join(sorted(missing))}")
            continue
        source_id = entry["id"]
        if not isinstance(source_id, str) or not source_id.strip():
            errors.append(f"{prefix}.id must be a non-empty string")
        elif source_id in seen_ids:
            errors.append(f"{prefix}.id is duplicated")
        else:
            seen_ids.add(source_id)
        if entry["platform"] not in ALLOWED_PLATFORMS:
            errors.append(f"{prefix}.platform is unsupported")
        parsed = urlparse(entry["url"] if isinstance(entry["url"], str) else "")
        if parsed.scheme != "https" or not parsed.hostname:
            errors.append(f"{prefix}.url must be an HTTPS URL")
        elif entry["platform"] == "bilibili":
            if parsed.hostname not in {"www.bilibili.com", "bilibili.com"}:
                errors.append(f"{prefix}.url host does not match bilibili platform")
            match = re.fullmatch(r"/video/(BV[0-9A-Za-z]{10})/?", parsed.path)
            if not match:
                errors.append(f"{prefix}.url must be a canonical Bilibili BV video URL")
            if entry["id"] != "bilibili_" + (match.group(1) if match else ""):
                errors.append(f"{prefix}.id must match its Bilibili BV id")
        elif entry["platform"] == "douyin":
            if parsed.hostname not in {"www.douyin.com", "douyin.com", "v.douyin.com"}:
                errors.append(f"{prefix}.url host does not match Douyin platform")
        if entry["url"] in seen_urls:
            errors.append(f"{prefix}.url is duplicated")
        seen_urls.add(entry["url"])
        if entry["gameVersionConfidence"] not in {
            "title_claim_only", "metadata_cross_checked", "frame_verified"
        }:
            errors.append(f"{prefix}.gameVersionConfidence is invalid")
        if entry["patchVerified"] and entry["gameVersionConfidence"] != "frame_verified":
            errors.append(f"{prefix} cannot claim patchVerified without frame_verified")
        if entry["downloadable"] and entry["creatorPermission"] != "granted":
            errors.append(f"{prefix} cannot mark downloadable without creator permission")
        if not isinstance(entry["allowedUse"], list) or not isinstance(entry["excludedUse"], list):
            errors.append(f"{prefix} allowedUse/excludedUse must be arrays")
        else:
            forbidden = {"video_download", "frame_extraction", "model_training",
                         "redistribution", "apk_packaging"}
            if entry["creatorPermission"] != "granted" and not forbidden.issubset(set(entry["excludedUse"])):
                errors.append(f"{prefix} must exclude restricted uses until permission is granted")
    return errors

def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--catalog", type=Path, default=DEFAULT_CATALOG)
    args = parser.parse_args()
    try:
        data = json.loads(args.catalog.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        print(f"catalog read failed: {exc}", file=sys.stderr)
        return 2
    errors = validate_catalog(data)
    if errors:
        print("\n".join(f"ERROR: {error}" for error in errors), file=sys.stderr)
        return 1
    print(f"Validated {len(data['entries'])} public gameplay source records (metadata only).")
    return 0

if __name__ == "__main__":
    sys.exit(main())
