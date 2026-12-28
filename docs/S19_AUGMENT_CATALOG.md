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
