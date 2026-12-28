# Board vision status — S19 CN mobile

## Current implementation

- `BoardUnitVision` is an Android/Kotlin adaptation of the MIT-licensed green-health-bar segmentation approach from `zhansan379/jcc_s18`.
- It scans the MediaProjection bitmap for mint-green horizontal segments with a dark frame and emits normalized candidate rectangles.
- The current capture integration logs candidate count, normalized position, width, height, area classification and confidence.
- The 1280×576 (approximately 2.22:1) mobile frame is deliberately classified as `Area.UNKNOWN`; the upstream S18 implementation was calibrated for a PC/simulator layout and cannot establish the mobile board/bench boundary.
- Star level remains null. Color-only star heuristics are not enabled because they produced false positives without calibrated badge regions.
- OCR champion-name candidates are separately recorded, but they are not yet reliably associated with individual health bars.

## What is not complete

- Champion identity on the board.
- Reliable 1/2/3-star recognition.
- Board grid row/column assignment.
- Bench versus board classification on the user's mobile aspect ratio.
- Equipment-to-unit association and active trait reconstruction.
- A validated bridge from visual observations to buy/sell/position decisions.

## Safety and acceptance rules

1. A green bar candidate is not a confirmed champion.
2. Do not convert `Area.UNKNOWN` to BOARD or BENCH by guesswork.
3. Do not infer star level from uncalibrated color samples.
4. Do not send candidate rectangles into the strategy engine as unit observations.
5. Enable identity/position output only after tests cover representative mobile aspect ratios and actual CN game frames, including effects, combat, overlapping units and different board themes.

## Next technical steps

- Collect candidate rectangle geometry and confidence from real frames without asking the user to repeatedly upload screenshots; use authorized screen-capture logs and any legally accessible sample gameplay footage.
- Search for and audit mature, reusable S19-compatible champion portrait/template or object-detection assets. Reuse only after license and model provenance review.
- Build a multi-signal association layer: health-bar geometry + portrait/template evidence + OCR text (when present) + temporal tracking. Each signal must retain its own confidence.
- Add board-grid calibration and bench segmentation only after the mobile coordinate transform is verified.
- Keep strategy actions disabled for units whose identity, star level or position is uncertain.
