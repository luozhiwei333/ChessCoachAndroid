#!/usr/bin/env python3
"""Fetch candidate S19 JCC CN equipment icon URLs from the DataJ equipment page.

Uses the Next.js Flight initialRows extraction method documented in the MIT
zhansan379/jcc_s18 dataj extractor. Downloads are verification-only by default
in CI; no candidate artwork is packaged into the Android APK.
"""
from __future__ import annotations

import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
import os
import re
import sys
import time
from urllib.parse import urlparse

from fetch_s19_jcc_augment_icons import get_bytes, parse_stats_page, extract_flight_payload, image_extension

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PAGE = "https://www.dataj.cc/equip"
HOME_PAGE = "https://www.dataj.cc/"
OUT = os.path.join(ROOT, "data", "s19_visual_staging", "equipment")


def parse_equipment_page(html: str, identity_html: str = "", allow_external_proof: bool = False) -> list[dict]:
    identity_text = html + extract_flight_payload(html) + identity_html + extract_flight_payload(identity_html)
    has_page_identity = "S19" in identity_text and "19.2d" in identity_text
    if not has_page_identity and not allow_external_proof:
        raise ValueError("DataJ homepage and /equip page do not expose S19 19.2d in raw/Flight HTML")
    patch_proof_method = "raw_html_or_flight" if has_page_identity else "external_web_audit"
    rows = parse_stats_page(html)
    entries = []
    seen = set()
    for index, row in enumerate(rows):
        if not isinstance(row, dict):
            continue
        source_id = str(
            row.get("equipId") or row.get("itemId") or row.get("id") or row.get("item_id") or ""
        ).strip()
        name = str(row.get("name") or "").strip()
        icon_url = str(row.get("picture") or row.get("icon") or row.get("img") or row.get("image") or "").strip()
        if not name or not icon_url:
            continue
        derived_id = "jcc_s19_item_" + hashlib.sha1(
            (name + "|" + icon_url).encode("utf-8")
        ).hexdigest()[:16]
        item_id = source_id or derived_id
        if item_id in seen:
            continue
        seen.add(item_id)
        entries.append({
            "id": item_id,
            "idKind": "source" if source_id else "derived_sha1_name_url",
            "name": name,
            "kind": str(row.get("kind") or row.get("quality") or ""),
            "sourceId": source_id or None,
            "sourceUrl": icon_url,
            "sampleCount": row.get("sampleCount"),
            "sourceVersion": "19.2d",
            "setId": "19",
            "patchProofMethod": patch_proof_method,
        })
    if not entries:
        sample = rows[0] if rows else {}
        raise ValueError(
            "DataJ S19 equipment page yielded no usable icon rows; "
            f"rowKeys={sorted(sample.keys())}; sample={json.dumps(sample, ensure_ascii=False)[:1200]}"
        )
    return entries


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--limit", type=int, default=0)
    parser.add_argument("--no-retain", action="store_true")
    parser.add_argument("--out", default=OUT)
    parser.add_argument("--workers", type=int, default=6)
    parser.add_argument("--allow-external-proof", action="store_true")
    args = parser.parse_args()

    home, _ = get_bytes(HOME_PAGE)
    html, _ = get_bytes(PAGE)
    entries = parse_equipment_page(
        html.decode("utf-8", "replace"), home.decode("utf-8", "replace"), args.allow_external_proof
    )
    source_count = len(entries)
    if args.limit > 0:
        entries = entries[:args.limit]
    os.makedirs(args.out, exist_ok=True)
    if not 1 <= args.workers <= 16:
        raise ValueError("--workers must be between 1 and 16")

    def verify_entry(original: dict):
        entry = dict(original)
        try:
            blob, content_type = get_bytes(entry["sourceUrl"])
            ext = image_extension(blob, content_type)
            if not ext:
                raise ValueError("response is not a PNG/JPEG/WebP image")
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
            entry["sha256"] = None
            entry["imageVerified"] = False
            entry["stagedPath"] = None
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

    manifest = {
        "schemaVersion": 1,
        "productId": "jcc_cn",
        "region": "CN",
        "setId": "19",
        "gamePatch": "19.2d",
        "locale": "zh_CN",
        "source": PAGE,
        "sourceVersionProof": HOME_PAGE,
        "sourceStatus": "third_party_unverified_candidate",
        "patchProofMethod": entries[0].get("patchProofMethod") if entries else None,
        "redistributionAllowed": False,
        "binaryRetention": not args.no_retain,
        "sourceCatalogCount": source_count,
        "sourceHostCounts": host_counts,
        "catalogCount": len(entries),
        "sampleLimit": args.limit if args.limit > 0 else None,
        "downloadedCount": downloaded,
        "failed": failures,
        "entries": entries,
        "notice": "DataJ S19 19.2d equipment-page candidates; client parity and rights are unverified.",
    }
    manifest_path = os.path.join(args.out, "candidate_manifest.json")
    with open(manifest_path, "w", encoding="utf-8") as output:
        json.dump(manifest, output, ensure_ascii=False, indent=2)
    print(json.dumps({
        "sourceCatalog": source_count,
        "sourceHosts": host_counts,
        "sampled": len(entries),
        "downloaded": downloaded,
        "failed": len(failures),
        "manifest": os.path.relpath(manifest_path, ROOT),
        "redistributionAllowed": False,
    }, ensure_ascii=False, indent=2))
    return 0 if entries else 2


if __name__ == "__main__":
    sys.exit(main())
