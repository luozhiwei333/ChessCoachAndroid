# User gameplay video — native-resolution calibration analysis

Date: 2026-12-30

## Source and reproducibility

- Source asset: `Screenrecording_20261229_140022_com.tencent.jkchess.mp4` (GitHub Release tag `video-test-2026-12-29`).
- Source byte length: 1,951,853,732.
- Source SHA-256: `a8b1bbccc009645feb87d8008ad8e34e2e36fd4c72cf3b48a28a71bb48b3479b`.
- FFprobe stream metadata: 720×1600, duration 1933.450433 s; format duration 1933.491541 s.
- FFmpeg autorotation produced landscape JPEG frames at 1600×720. This is a display rotation, not a crop or a change in source resolution.
- Native-window workflow: run `52558421012`, successful; artifact `jcc-native-calibration-windows`, ID `18164487414`, ZIP SHA-256 `8769df76f4a409942950391451275853adaa4444b1a67375d5a1627e447cdf5c`, 15,880,562 bytes, expires 2027-01-12 16:49:49Z.
- Artifact contains 50 original-resolution JPEG frames across four windows plus `source-video-metadata.json` and `frame-index.json`. Frame index preserves source timestamps to 0.5-second increments. The ZIP was downloaded and locally inspected in this session.

## Directly inspected frames

| Source timestamp | Artifact frame | Visible state | Calibration value |
|---|---|---|---|
| 11:09.0 | `11m07-11m13/frame-05.jpg` | Preparation board, 5/5, cyan hex placement overlay, visible bench | Clear example of the 7×4 board overlay and bottom bench row |
| 11:27.5 | `11m24-11m30/frame-08.jpg` | Preparation board, 6/6, no hex overlay | Hard negative: the same board area can be visible without the grid overlay |
| 18:26.5 | `18m23-18m30/frame-08.jpg` | Preparation board, 7/7, cyan hex overlay, several board and bench units | Best current geometry reference; all four board rows are visible |
| 29:41.5 | `29m38-29m44/frame-08.jpg` | Late-game board, 9/9, no hex overlay | Hard negative for overlay-dependent detection; units overlap densely |

## Geometry observations

- The actual gameplay viewport is a 1600×720 landscape image after FFmpeg autorotation. Do not reuse the earlier 640×288 active-area coordinates as pixel coordinates for this source.
- In the 18:26.5 frame, the visible placement overlay has a regular 7-column × 4-row layout (28 hexes). Rows alternate by approximately half a cell horizontally.
- A manual first-pass visual estimate from the 18:26.5 frame gives these approximate cell-center bands in full-frame normalized coordinates (x/1600, y/720):
  - rows 0 and 2: x ≈ 0.323 + column×0.0625, y ≈ 0.468 and 0.699;
  - rows 1 and 3: x ≈ 0.292 + column×0.0625, y ≈ 0.583 and 0.815.
- These values are only a human visual estimate from one frame, not a measured calibration. They must not be copied into runtime configuration or used for touch automation. A follow-up should fit hex polygon edges/centers across multiple 18:23–18:30 frames and independently cross-check against 11:07–11:13.
- The placement overlay is transient. It is visible in selected placement frames but absent in other preparation frames (11:27.5 and 29:41.5). Therefore the production scanner cannot depend on cyan grid pixels being present; it needs a calibrated geometry prior plus robust board/bench region evidence.
- Board units, health bars, item icons, synergy panel, player list, top HUD and decorative board art can overlap or occlude cells. A cell with no detected unit is not automatically EMPTY. The future scanner must emit explicit OCCUPIED/EMPTY/UNKNOWN/OCCLUDED per cell and preserve frame/calibration/build provenance.
- Bench slots are visibly arranged along the bottom. This artifact confirms the row exists, but current visual inspection has not yet produced a reliable nine-center measurement. Do not invent bench coordinates.

## Dataset labeling plan

For every extracted frame, annotate:
1. source timestamp and frame dimensions;
2. own-board vs opponent-board vs transition/unknown;
3. preparation vs combat vs shop/augment/modal/transition;
4. grid overlay visible/absent/occluded;
5. board region and bench region visibility;
6. theme/background, occlusion, motion blur, and image quality;
7. per-cell labels only where evidence is unambiguous.

Use the grid-visible 11:09 and 18:26 frames as positive geometry examples; use 11:27 and 29:41 as explicit overlay-absent negatives. Keep all estimates separate from verified on-device calibration.

## Engineering consequence

The mobile detector's current `Area.UNKNOWN` behavior for wide aspect ratios remains correct and should not be bypassed. The next safe implementation step is a standalone mobile ROI/grid analyzer with unit tests against labeled frames. It should not feed `FrameBoardEvidence` until it can produce complete, confidence-qualified 37-cell coverage on the same fresh frame and pass the existing fail-closed verifier.
