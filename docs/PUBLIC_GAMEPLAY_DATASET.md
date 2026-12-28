# Public gameplay source index — JCC CN S19

## Purpose

This is a discovery and evidence index for publicly visible JCC CN S19 gameplay pages. It is not a video downloader, mirror, training corpus, or grant of rights. The first implementation stores metadata only.

## Seed sources discovered on 2026-12-29

| Platform/source | Page | Metadata indication | Evidence level |
|---|---|---|---|
| Bilibili BV1d6CTzgExe | https://www.bilibili.com/video/BV1d6CTzgExe/ | 2026-12-06 S19 livestream archive collection; multiple long segments | Page metadata only |
| Bilibili BV1fJCYzSEQ3 | https://www.bilibili.com/video/BV1fJCYzSEQ3/ | 2026-12-09 S19 livestream archive collection; multiple long segments | Page metadata only |
| Bilibili BV1DZkqzjEjd | https://www.bilibili.com/video/BV1DZkqzjEjd/ | 2026-12-03 S19 livestream archive collection; multiple long segments | Page metadata only |
| Douyin 7717351705678974271 | https://www.douyin.com/video/7717351705678974271 | 2026-12-10 tutorial description says it builds from 1-1 onward | Page metadata only |
| Douyin 7716587615515872512 | https://www.douyin.com/video/7716587615515872512 | 2026-12-07 "one-take" S19 strategy tutorial claim | Page metadata only |
| Bilibili BV11TkBzgEDN | https://www.bilibili.com/video/BV11TkBzgEDN/ | 2026-12-03 S19 match series, 56 parts; individual videos shown around 28–42 minutes | Page metadata only |
| Bilibili BV1vGyMzGEPP | https://www.bilibili.com/video/BV1vGyMzGEPP/ | 2026-12-13 S19 livestream archive; multiple one-hour segments | Page metadata only |
| Bilibili BV1sVCvzYEhL | https://www.bilibili.com/video/BV1sVCvzYEhL/ | 2026-12-09 S19 tournament-day archive; multiple 30-minute segments, mixed dates/seasons in collection | Page metadata only |
| Bilibili BV19NywzXET1 | https://www.bilibili.com/video/BV19NywzXET1/ | 2026-12-12 S19 livestream archive; multiple long segments and adjacent sessions | Page metadata only |

Search-result metadata is not equivalent to having watched the video. Titles can be inaccurate, pages can be unavailable, and a page can contain mixed-date or mixed-patch segments. Do not mark patchVerified until an actual frame or authoritative metadata establishes the game build/patch.

## Workflow

1. Discover candidate pages through ordinary platform search and public page metadata.
2. Store canonical page URL, platform ID, title, uploader/creator label, publication date, content type, and exact evidence observed.
3. Keep access at metadata_only by default. Do not use unofficial download endpoints, cookies, tokens, stream URL extraction, or access-control bypasses.
4. Verify footage is actually JCC CN (not PC TFT) and S19. Record visible client/build and patch evidence separately; title text alone is only title_claim_only.
5. Before playback capture, frame extraction, annotation, model training, or redistribution, check platform terms and obtain creator permission required for the intended use. Record permission scope, duration, and source.
6. If permission is not established, retain only discovery metadata and a link. Do not extract or retain video frames.
7. Rights-cleared frames belong in a separate, access-controlled evaluation set, with source URL, timestamp, frame hash, resolution, client type, patch evidence, and annotation provenance.
8. Do not package creator video or Riot/Tencent game artwork into the public APK. The APK visual asset manifest remains governed by VISUAL_TEMPLATE_PIPELINE.md.

## Evidence labels

- title_claim_only: title/description claims S19; not proof of the patch or client.
- metadata_cross_checked: more than one trustworthy metadata source agrees, but no frame-level validation.
- frame_verified: an actual accessible frame has been reviewed and identified as JCC CN S19; still does not imply reuse rights.

## Automated validation

Run:

~~~bash
python3 tools/validate_public_gameplay_catalog.py
python3 -m unittest tools.tests.test_validate_public_gameplay_catalog
~~~

The validator rejects malformed platform URLs, duplicate records, unsafe policy changes, unverified patch claims, and attempts to mark a video downloadable without creator permission.

## Current limitations

- Nine seed records are indexed: seven Bilibili and two Douyin. All are metadata-only candidates.
- No video file has been downloaded or decoded by this pipeline.
- No frames have been extracted, annotated, or used for training.
- No source currently has creator permission recorded.
- PC footage is supplementary and cannot establish Android coordinate geometry.
