#!/usr/bin/env python3
"""Fetch candidate S19 JCC CN augment icon assets from dataj.cc.

Adapted from zhansan379/jcc_s18/tools/fetch_dataj_hex.py (MIT).
Downloads are staging-only and explicitly NOT approved for APK redistribution.
No TFT Data Dragon fallback is used.
"""
from __future__ import annotations

import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
import os
import re
import ssl
import sys
import time
import urllib.error
import urllib.request
from urllib.parse import urlparse

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
API = "https://www.dataj.cc/api/web/gamedata?setId=19"
STATS_PAGE = "https://www.dataj.cc/hex"
HOME_PAGE = "https://www.dataj.cc/"
OUT = os.path.join(ROOT, "data", "s19_visual_staging", "augments")
MANIFEST = os.path.join(ROOT, "data", "s19_visual_staging", "candidate_manifest.json")
UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
      "Chrome/131.0 Safari/537.36")
CTX = ssl.create_default_context()


def get_bytes(url: str, tries: int = 4) -> tuple[bytes, str]:
    """Fetch a catalogue/image URL with bounded retries for transient CDN/TLS failures."""
    if tries < 1:
        raise ValueError("tries must be at least 1")
    last = None
    for attempt in range(tries):
        try:
            req = urllib.request.Request(
                url, headers={"User-Agent": UA, "Referer": "https://www.dataj.cc/"}
            )
            with urllib.request.urlopen(req, timeout=25, context=CTX) as response:
                return response.read(), response.headers.get("Content-Type", "")
        except urllib.error.HTTPError as exc:
            if exc.code == 404:
                raise
            last = exc
        except Exception as exc:  # TLS handshake/read timeouts and connection resets are retried
            last = exc
        if attempt + 1 < tries:
            time.sleep(min(2 ** attempt, 8))
    raise RuntimeError(f"download failed after {tries} attempts: {url}: {last}")


def image_extension(blob: bytes, content_type: str) -> str | None:
    if blob.startswith(b"\x89PNG\r\n\x1a\n"):
        return ".png"
    if blob.startswith(b"\xff\xd8\xff"):
        return ".jpg"
    if len(blob) >= 12 and blob[:4] == b"RIFF" and blob[8:12] == b"WEBP":
        return ".webp"
    return None


def parse_catalog(payload: bytes) -> list[dict]:
    root = json.loads(payload.decode("utf-8"))
    data = root.get("data") or {}
    rows = data.get("hex")
    if not isinstance(rows, list) or not rows:
        raise ValueError("data.hex missing/empty; dataj API schema changed or setId=19 unavailable")
    result = []
    seen_ids = set()
    for row in rows:
        if not isinstance(row, dict):
            continue
        item_id = str(row.get("id") or "").strip()
        name = str(row.get("name") or "").strip()
        icon_url = str(row.get("icon") or "").strip()
        row_set_id = str(row.get("setId") or "").strip()
        row_version = str(row.get("version") or "").strip().lower()
        if row_set_id != "19":
            raise ValueError(f"missing or non-JCC-S19 setId in response: {row_set_id or '(missing)'}")
        if row_version != "19.2d":
            raise ValueError(f"augment API row is not pinned to JCC CN 19.2d: {row_version or '(missing)'}")
        if not item_id or not name:
            continue
        if item_id in seen_ids:
            raise ValueError(f"duplicate augment id in API response: {item_id}")
        seen_ids.add(item_id)
        result.append({
            "id": item_id,
            "name": name,
            "description": str(row.get("descText") or "").strip(),
            "tier": row.get("level"),
            "setId": row_set_id or None,
            "sourceVersion": row_version,
            "sourceUrl": icon_url,
            "templateMode": "TRANSPARENT_ALPHA",
        })
    if not result:
        raise ValueError("API response contained no valid augment entries")
    return result



def extract_flight_payload(html: str) -> str:
    parts = []
    for raw in re.findall(r'self\.__next_f\.push\(\[1,("(?:[^"\\]|\\.)*")\]\)', html, re.S):
        try:
            parts.append(json.loads(raw))
        except ValueError:
            continue
    return "".join(parts)


def parse_stats_page(html: str) -> list[dict]:
    """Parse DataJ Next.js Flight initialRows, following the proven S18 extractor."""
    flight = extract_flight_payload(html)
    marker = '"initialRows":'
    start_at = flight.find(marker)
    if start_at < 0:
        raise ValueError("DataJ /hex page has no initialRows payload")
    start = flight.find("[", start_at)
    if start < 0:
        raise ValueError("DataJ initialRows array start not found")
    depth, in_string, escaped = 0, False, False
    for end in range(start, len(flight)):
        char = flight[end]
        if in_string:
            if escaped:
                escaped = False
            elif char == "\\":
                escaped = True
            elif char == '"':
                in_string = False
        else:
            if char == '"':
                in_string = True
            elif char in "[{":
                depth += 1
            elif char in "]}":
                depth -= 1
                if depth == 0:
                    rows = json.loads(flight[start:end + 1])
                    if not isinstance(rows, list) or not rows:
                        raise ValueError("DataJ initialRows is empty")
                    return rows
    raise ValueError("DataJ initialRows array is incomplete")


def entries_from_stats_page(html: str, identity_html: str = "", allow_external_proof: bool = False) -> list[dict]:
    # The stats page is only accepted while it explicitly identifies the current
    # CN season/patch. Do not silently use a later or older season's icon rows.
    identity_text = html + extract_flight_payload(html)
    identity_text += identity_html + extract_flight_payload(identity_html)
    has_page_identity = "S19" in identity_text and "19.2d" in identity_text
    if not has_page_identity and not allow_external_proof:
        raise ValueError("DataJ homepage and /hex page do not expose S19 19.2d in raw/Flight HTML")
    patch_proof_method = "raw_html_or_flight" if has_page_identity else "external_web_audit"
    rows = parse_stats_page(html)
    entries = []
    seen = set()
    for row in rows:
        item_id = str(row.get("hexId") or row.get("id") or "").strip()
        name = str(row.get("name") or "").strip()
        icon_url = str(row.get("icon") or "").strip()
        if not item_id or not name or item_id in seen:
            continue
        seen.add(item_id)
        entries.append({
            "id": item_id,
            "name": name,
            "description": str(row.get("descText") or "").strip(),
            "tier": row.get("level"),
            "setId": 19,
            "sourceVersion": "19.2d",
            "sourceUrl": icon_url,
            "templateMode": "TRANSPARENT_ALPHA",
            "patchProofMethod": patch_proof_method,
        })
    if not entries:
        raise ValueError("DataJ S19 19.2d page yielded no icon entries")
    return entries


def _norm_name(value: str) -> str:
    return re.sub(r"[\s\W_]+", "", (value or "").lower(), flags=re.UNICODE)


def _icon_key(value: str) -> str:
    tail = (value or "").split("?", 1)[0].rsplit("/", 1)[-1]
    return re.sub(r"[^a-z0-9]", "", re.sub(r"\.(png|webp|jpg)$", "", tail, flags=re.I).lower())


def reconcile_stats_with_catalog(stats_entries: list[dict], api_entries: list[dict]) -> list[dict]:
    """Attach API descriptions only when a 19.2d stats row matches by ID or icon+name."""
    # The stats page is explicitly pinned to JCC CN 19.2d. Never enrich it
    # with a season API row from a different build (for example 19.19.1): a
    # same-name/icon match does not prove that its description is current.
    current_patch_api = [
        entry for entry in api_entries
        if str(entry.get("setId") or "").strip() == "19"
        and str(entry.get("sourceVersion") or "").strip().lower() == "19.2d"
    ]
    by_id = {str(entry["id"]): entry for entry in current_patch_api}
    by_name = {}
    by_icon = {}
    for entry in current_patch_api:
        by_name.setdefault(_norm_name(entry.get("name", "")), []).append(entry)
        icon_key = _icon_key(entry.get("sourceUrl", ""))
        if icon_key:
            by_icon.setdefault(icon_key, []).append(entry)

    reconciled = []
    for stat in stats_entries:
        candidate = by_id.get(str(stat.get("id", "")))
        method = None
        if candidate and _norm_name(candidate.get("name", "")) == _norm_name(stat.get("name", "")):
            method = "id_and_name"
        else:
            stat_icon = _icon_key(stat.get("sourceUrl", ""))
            icon_candidates = by_icon.get(stat_icon, []) if stat_icon else []
            exact = [
                item for item in icon_candidates
                if _norm_name(item.get("name", "")) == _norm_name(stat.get("name", ""))
            ]
            if len(exact) == 1:
                candidate = exact[0]
                method = "name_and_icon"
            else:
                candidate = None

        row = dict(stat)
        row.setdefault("description", "")
        row["apiMatched"] = candidate is not None
        row["apiMatchMethod"] = method
        if candidate:
            row["apiId"] = candidate.get("id")
            row["apiVersion"] = candidate.get("sourceVersion")
            row["apiSetId"] = candidate.get("setId")
            row["description"] = candidate.get("description", "")
        else:
            row["apiId"] = None
            row["apiVersion"] = None
            row["apiSetId"] = None
            # Preserve any description already present on the current-patch
            # stats row; absence of a verified API match must not erase it.
        reconciled.append(row)
    return reconciled

def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", default=OUT)
    parser.add_argument("--no-images", action="store_true")
    parser.add_argument("--stats-page-only", action="store_true", help="use the 19.2d stats page, not the season API")
    parser.add_argument("--allow-external-proof", action="store_true", help="allow the separately audited public page version when raw HTML omits it")
    parser.add_argument("--reconcile-api", action="store_true", help="enrich current stats rows only when matched to the season API by ID/name or name/icon")
    parser.add_argument("--api-manifest", default="", help="reuse a previously fetched season API candidate manifest instead of making a second request")
    parser.add_argument("--limit", type=int, default=0, help="download only the first N entries for a smoke test")
    parser.add_argument("--workers", type=int, default=6, help="parallel image checks (1..16)")
    parser.add_argument("--no-retain", action="store_true", help="verify and hash images, then delete binary files")
    args = parser.parse_args()

    source_url = API
    api_error = None
    api_data_keys = []
    api_entries = []
    if args.stats_page_only:
        home, _ = get_bytes(HOME_PAGE)
        page, _ = get_bytes(STATS_PAGE)
        entries = entries_from_stats_page(
            page.decode("utf-8", "replace"), home.decode("utf-8", "replace"), args.allow_external_proof
        )
        source_url = STATS_PAGE
    else:
        try:
            payload, _ = get_bytes(API)
            api_data_keys = sorted(((json.loads(payload.decode("utf-8")).get("data") or {}).keys()))
            api_entries = parse_catalog(payload)
            entries = api_entries
        except Exception as exc:
            api_error = str(exc)
            home, _ = get_bytes(HOME_PAGE)
            page, _ = get_bytes(STATS_PAGE)
            entries = entries_from_stats_page(
                page.decode("utf-8", "replace"), home.decode("utf-8", "replace"), args.allow_external_proof
            )
            source_url = STATS_PAGE
    if args.stats_page_only and args.reconcile_api:
        try:
            if args.api_manifest:
                with open(args.api_manifest, "r", encoding="utf-8") as source:
                    api_manifest = json.load(source)
                api_entries = api_manifest.get("entries") or []
                api_data_keys = api_manifest.get("apiDataKeys") or []
                if not api_entries:
                    raise ValueError("provided API manifest contains no entries")
            else:
                api_payload, _ = get_bytes(API)
                api_root = json.loads(api_payload.decode("utf-8"))
                api_data_keys = sorted(((api_root.get("data") or {}).keys()))
                api_entries = parse_catalog(api_payload)
            entries = reconcile_stats_with_catalog(entries, api_entries)
        except Exception as exc:
            api_error = str(exc)
    source_catalog_count = len(entries)
    if args.limit > 0:
        entries = entries[:args.limit]
    os.makedirs(args.out, exist_ok=True)
    if not 1 <= args.workers <= 16:
        raise ValueError("--workers must be between 1 and 16")

    def verify_entry(original: dict):
        entry = dict(original)
        url = entry.get("sourceUrl") or ""
        if not url or args.no_images:
            entry["stagedPath"] = None
            entry["sha256"] = None
            entry["imageVerified"] = None
            return entry, None
        try:
            blob, content_type = get_bytes(url)
            ext = image_extension(blob, content_type)
            if not ext:
                raise ValueError(f"unsupported image payload ({content_type})")
            entry["sha256"] = hashlib.sha256(blob).hexdigest()
            entry["imageVerified"] = True
            if args.no_retain:
                entry["stagedPath"] = None
            else:
                filename = re.sub(r"[^A-Za-z0-9_-]", "_", entry["id"]) + ext
                path = os.path.join(args.out, filename)
                with open(path, "wb") as output:
                    output.write(blob)
                entry["stagedPath"] = os.path.relpath(path, ROOT).replace(os.sep, "/")
            return entry, None
        except Exception as exc:
            entry["stagedPath"] = None
            entry["sha256"] = None
            entry["imageVerified"] = False
            return entry, {"id": entry["id"], "name": entry["name"], "error": str(exc)}

    with ThreadPoolExecutor(max_workers=args.workers) as executor:
        verified = list(executor.map(verify_entry, entries))
    entries = [result[0] for result in verified]
    failures = [result[1] for result in verified if result[1] is not None]
    downloaded = sum(1 for entry in entries if entry.get("imageVerified") is True)

    host_counts = {}
    for entry in entries:
        host = urlparse(entry.get("sourceUrl") or "").hostname or "(missing)"
        host_counts[host] = host_counts.get(host, 0) + 1

    version_counts = {}
    set_id_counts = {}
    api_match_count = sum(1 for entry in entries if entry.get("apiMatched"))
    api_version_counts = {}
    for entry in api_entries:
        version = entry.get("sourceVersion") or "(missing)"
        api_version_counts[version] = api_version_counts.get(version, 0) + 1
    for entry in entries:
        version = entry.get("sourceVersion") or "(missing)"
        set_id = str(entry.get("setId") or "(missing)")
        version_counts[version] = version_counts.get(version, 0) + 1
        set_id_counts[set_id] = set_id_counts.get(set_id, 0) + 1

    manifest = {
        "schemaVersion": 1,
        "productId": "jcc_cn",
        "region": "CN",
        "setId": "19",
        "gamePatch": "19.2d",
        "locale": "zh_CN",
        "source": source_url,
        "apiError": api_error,
        "apiDataKeys": api_data_keys,
        "sourceStatus": "third_party_unverified_candidate",
        "patchProofMethod": (entries[0].get("patchProofMethod") if source_url == STATS_PAGE and entries else "api_set_id_and_row_version_only"),
        "redistributionAllowed": False,
        "binaryRetention": not args.no_retain,
        "catalogCount": len(entries),
        "sourceCatalogCount": source_catalog_count,
        "sourceHostCounts": host_counts,
        "sourceVersionCounts": version_counts,
        "sourceSetIdCounts": set_id_counts,
        "apiMatchCount": api_match_count,
        "apiUnmatchedCount": len(entries) - api_match_count if args.stats_page_only and args.reconcile_api else None,
        "apiVersionCounts": api_version_counts,
        "sampleLimit": args.limit if args.limit > 0 else None,
        "downloadedCount": downloaded,
        "failed": failures,
        "entries": entries,
        "notice": (
            "Staging-only candidates from dataj.cc. Confirm game client identity, "
            "current patch, descriptions and rights before any runtime use or redistribution. "
            "No TFT fallback or automatic APK packaging."
        ),
    }
    manifest_path = os.path.join(os.path.dirname(args.out), "candidate_manifest.json")
    os.makedirs(os.path.dirname(manifest_path), exist_ok=True)
    with open(manifest_path, "w", encoding="utf-8") as output:
        json.dump(manifest, output, ensure_ascii=False, indent=2)
    print(json.dumps({
        "catalog": len(entries),
        "sourceCatalog": source_catalog_count,
        "sourceHosts": host_counts,
        "apiDataKeys": api_data_keys,
        "sourceVersions": version_counts,
        "sourceSetIds": set_id_counts,
        "apiMatches": api_match_count,
        "apiVersions": api_version_counts,
        "downloaded": downloaded,
        "failed": len(failures),
        "manifest": os.path.relpath(manifest_path, ROOT),
        "redistributionAllowed": False,
    }, ensure_ascii=False, indent=2))
    return 0 if entries else 2


if __name__ == "__main__":
    sys.exit(main())
