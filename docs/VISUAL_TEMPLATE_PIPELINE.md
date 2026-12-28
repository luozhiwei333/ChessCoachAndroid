# S19 CN visual template pipeline

The Android capture path loads visual templates only through
`VisualAssetCatalogLoader` and `s19_visual_assets_zh_cn.json`.

## Manifest identity

The manifest is pinned to:
- product: `jcc_cn`
- region: `CN`
- set: `19`
- patch: `19.2d`
- locale: `zh_CN`

A missing or invalid manifest disables template matching. An empty `assets`
array is an intentional, valid state: it means no image asset has passed
validation yet. The runtime must keep champion identities unknown rather than
substitute TFT/PC images or guesses.

## Champion portrait entries

A `CHAMPION_PORTRAIT` entry must include:
- unique asset ID and unique path under `s19_visual/`
- SHA-256 of the exact image bytes
- `championId` present in the pinned champion catalog
- optional `starLevel` in 1..3
- source URL and a specific rights note
- `redistributionAllowed: true` before it can be packaged and loaded

The display name used by the matcher comes from the pinned champion catalog,
not from an arbitrary image-manifest label. A template is not loaded if its
file is missing, its digest differs, the champion ID is unknown, or the
manifest does not match the expected JCC CN patch.

## Rights and validation

A manifest field is not proof of permission. Before setting
`redistributionAllowed` to true, maintainers must independently verify the
source terms and whether redistribution inside an APK is permitted. Do not
copy images from third-party repositories merely because their code license
is permissive; image assets can have separate rights.

The initial manifest intentionally contains zero images. It does not claim
that the 94 champion records have corresponding verified image templates.
The full-match video supplied by the user can be used to evaluate crops,
layout and recognition behavior, but must not automatically be treated as
permission to redistribute Riot game art in a public APK.

## Runtime status

`CaptureService` now obtains portrait and equipment templates from this
catalog instead of hardcoding empty lists at the analysis call site. If the
manifest or any individual image is absent/untrusted, the relevant template
list stays empty and identity recognition remains fail-closed. This wiring
does not mean that portrait recognition is calibrated or ready for automated
actions; the mobile crop geometry and similarity thresholds still require
validation against actual JCC CN S19 frames.
