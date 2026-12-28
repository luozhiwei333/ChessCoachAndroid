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

## 2026-12-28 MIT reference-code port update

- Wired the upstream JCC S18 silver/gold star-marker color classifier into the Android board-bar detector only when the captured aspect ratio is within the source's calibrated PC range (1.65–1.90). This is an explicit reuse of the MIT reference algorithm, with its attribution in `THIRD_PARTY_NOTICES.md`.
- The user's wide mobile capture (about 2.22:1) is still gated: star level remains null and board/bench area remains UNKNOWN. The S18 color thresholds are not being extrapolated to mobile without device-specific validation.
- Added synthetic tests for silver=2-star and gold=3-star marker detection on the calibrated PC layout, plus a mobile-layout test that verifies the classifier is not applied there.

## Equipment-box locator port

- Also ported the MIT reference's dark-framed equipment-square localization into `BoardUnitVision.kt`: search below each detected health bar, detect dark square borders, and reject low-texture empty slots.
- Capture logs now include equipment-box candidate counts. These are rectangles only; item identity is not inferred because no current-patch CN equipment-template catalogue has been packaged or validated.
- Synthetic tests cover a textured equipment box and an empty low-texture square. This does not yet validate the detector against real mobile match frames.

## Equipment icon matching port

- Ported the reference project's three-feature item matcher into `EquipmentIconMatcher.kt`: normalized grayscale NCC, HSV histogram Bhattacharyya similarity, and 3×3 grayscale-cell similarity, combined with the upstream 0.42/0.30/0.28 weights.
- The Android implementation also requires a best-vs-runner-up margin before calling a match reliable, so similar-looking templates remain unknown.
- This module accepts supplied templates, but no S18 or unverified equipment artwork is packaged. It is not yet connected to live capture because a version-pinned S19 CN equipment icon set is still missing.


## 2026-12-28 portrait and equipment pipeline integration

- Added `BoardVisionAnalyzer` to connect detected health-bar rectangles to proportional unit-body crops, champion portrait matching, equipment-box crops and equipment icon matching.
- Added end-to-end synthetic tests using caller-supplied templates, plus explicit fail-closed tests when templates are absent.
- Reworked the portrait descriptor to follow the upstream preprocessing order: grayscale, Lanczos 16×16 resize, Gaussian blur (sigma 1.4), and zero-mean/unit-variance normalization. Similarity is the mean product of standardized descriptors; tests cover different portraits, ambiguous duplicate templates and small horizontal capture jitter.
- Lower-screen green health-bar candidates are no longer discarded on wide mobile captures. They remain `Area.UNKNOWN`; this broadens candidate coverage but does not establish bench classification.
- No verified S19/19.2d JCC CN 3D champion portrait or equipment icon template pack is packaged. The live capture pipeline therefore returns UNKNOWN for identities rather than guessing.

## Remaining acceptance gaps

- Obtain or build a patch-pinned, game-rendered JCC CN S19 portrait/equipment template set and validate it on actual match frames.
- Calibrate board/bench separation and star markers for the 2.22:1 mobile layout.
- Track unit identities through stable temporal observations and confirmed purchase events where image templates are unavailable.
- Validate the complete analyzer against combat effects, occlusion, multiple star levels, equipment overlap and changing game themes before sending unit observations to the strategy engine.


## 2026-12-29 calibrated board-to-agent bridge

- Added `BoardLayoutCalibration`: explicit health-bar detection anchors mapped to board drop targets or bench indices, pinned to a game build and captured-frame aspect ratio. No default coordinates are bundled.
- Added `BoardUnitObservationAdapter`: it emits an agent unit only when the portrait template matcher reports a reliable, high-scoring identity, geometry is valid, and exactly one candidate maps to a calibrated anchor. Duplicate candidates claiming the same cell are discarded.
- Star level remains null because the wide mobile layout still lacks a verified star-marker calibration. Item rectangles remain diagnostic-only.
- Added `FrameBoardEvidence` and `CalibratedBoardObservationAdapter` to carry only exact-frame, exact-build, device-verified board results into `GameObservation.board`. Frame mismatch, build mismatch, absent calibration, and unverified calibration produce an empty board.
- Added unit tests for board/bench mapping, wrong build/aspect rejection, unreliable portrait rejection, duplicate-cell ambiguity, and exact-frame provenance.
- **Not yet live-enabled:** CaptureService still has no verified JCC CN S19 device calibration or packaged portrait templates, so it does not create `FrameBoardEvidence` and continues to publish HUD/image-only agent frames. Synthetic test calibration is test-only and is not a real device profile.
