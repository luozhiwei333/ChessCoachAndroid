# S19 augment catalog status

## Required runtime asset

The Android loader expects `app/src/main/assets/s19_augments_zh_cn.json` with this schema:

```json
{
  "schemaVersion": 1,
  "setId": "19",
  "gamePatch": "19.2d",
  "locale": "zh_CN",
  "source": "source name and exact build/version",
  "data": [
    {
      "id": "stable game augment id",
      "name": "简体中文游戏内名称",
      "description": "该版本完整效果描述"
    }
  ]
}
```

The loader rejects an empty catalog, missing descriptions, duplicate IDs/names, wrong set, wrong patch, or wrong locale. The in-game OCR path logs `AUGMENT_CATALOG_UNAVAILABLE` and refuses to invent a choice when the asset is absent.

## Source research and version gate

- Riot's TFT developer documentation says the live-set Data Dragon augment file contains augment IDs, localized names, descriptions, and images. It also warns that Data Dragon updates are manual and may lag a patch; Set 19.1 introduced a new Unreal export pipeline, new identifiers, and description markup changes. Therefore an old Data Dragon file must not be labeled as 19.2d without checking its build.
- CommunityDragon publishes localized `zh_cn.json` TFT data. Its current live directory listing observed during this work was timestamped 2026-12-16, earlier than the official CN 19.2d update on 2026-12-24. That snapshot is useful for schema research but is not accepted as a verified 19.2d catalog.
- CommunityDragon's CDTB exporter identifies set-specific augments by walking each set's item lists and selecting `TftItemData.IsAugment`. This is the preferred membership rule over taking every item whose name happens to look like an augment.
- The public English Data Dragon 19.1 sample confirms the Set 19 identifier family and descriptions, but English names are not a substitute for the Simplified Chinese strings required by this app.

## Current status

The OCR parser and CaptureService hook are present. The verified Simplified Chinese 19.2d catalog asset is **not yet packaged**. Do not enable live recommendations or mark augment recognition complete until a source build matching 19.2d is obtained, extracted, reviewed for completeness, and covered by catalog validation tests.

## 2026-12-28 19.2d evidence update

- Current official CN patch reference: https://news.17173.com/content/12232026/234523405.shtml (19.2d, effective 2026-12-24). It confirms the patch context and contains some augment-specific changes in the wider patch notes, but does not enumerate all augment names and descriptions.
- JCC augment performance table: https://www.dataj.cc/hex . The page currently identifies 19.2d and 94,121 games, with stage, pick-rate, average-placement, top-four and win-rate fields. It can support later empirical scoring only after each row is joined to a verified current-patch augment ID. It does not expose complete rules text in the retrieved page text; image-backed names and performance metrics are not a substitute for descriptions.
- AITFT JCC season database: https://jcc.aitft.com/jcc/database . Its current snapshot is marked 19.2d and updated 2026-12-25, with an augment section in navigation, but the retrieved text view does not expose the complete augment rows/descriptions. It remains a candidate source to inspect, not an import-ready catalogue.
- AITFT live data dashboard: https://www.aitft.com/jcc/data . It currently warns that 19.2d statistics are pending and that table snapshots may have different versions/timestamps. Do not treat the dashboard as a synchronized 19.2d mechanics database.
- Decision: do not manufacture s19_augments_zh_cn.json from the 19.1 355-entry candidate list or from pick-rate rows. The required current-patch CN name, complete description, stable ID, exclusions/mutual-exclusion rules and trigger conditions remain unverified. Keep the loader fail-closed and do not show augment-specific recommendations until a complete 19.2d source is obtained and reviewed.

## Reusable visual-recognition code ported (2026-12-28)

- Ported the MIT-licensed `zhansan379/jcc_s18/core/augments.py` shape-matching method into `AugmentIconMatcher.kt`: foreground-mask extraction, bounding-box scale normalization, small-translation IoU matching, top-candidate ranking, and dual acceptance gates (`score >= 0.80` and `best - runnerUp >= 0.03`).
- Added `AugmentChoiceParser.parseWithVisualFallback(...)` to fuse per-card visual matches with OCR titles. It fills only missing slots when the icon result is reliable and the template ID maps to the pinned CN catalogue; if OCR and icon identities disagree, it rejects the choice.
- Added JVM tests for scale normalization, translation tolerance, ambiguous templates, low-score rejection, missing-slot visual recovery, and OCR/icon conflicts.
- This is a code/algorithm port only. No S18 icon images, IDs, descriptions, or statistics were copied. No S19 CN icon templates are currently packaged, and the current augment catalogue is still absent, so this visual path is not yet active in real matches. It must remain fail-closed until a complete 19.2d CN template set is sourced and version-pinned.

## 19.2d patch balance evidence

A separate machine-readable evidence layer is maintained at `app/src/main/assets/s19_19_2d_balance_overrides_zh_cn.json`. It records only the 17 explicit numeric changes published in the JCC CN 19.2d announcement (champions, traits, and one item). It is not a full stat database and must not be used to infer unlisted values. The loader validates product, region, set, patch, locale, source URL, and duplicate change keys. Source: https://weibo.com/ttarticle/p/show?id=2309405379363272523837 .
