# User-uploaded JCC gameplay video — visual analysis record

Date: 2026-12-29

## Source and reproducible extraction

- Source: GitHub Release `video-test-2026-12-29`, asset `Screenrecording_20261229_140022_com.tencent.jkchess.mp4` (1,951,853,732 bytes).
- Source SHA-256 verified by Actions before decoding: `a8b1bbccc009645feb87d8008ad8e34e2e36fd4c72cf3b48a28a71bb48b3479b`.
- Original coarse extraction: run `52476263830`, one frame every 6 seconds, 322 frames, 21 contact sheets, artifact `18125962901`.
- Dense extraction workflow: `.github/workflows/video-frame-extract.yml` on branch `video-frame-extract-20261229`; latest workflow commit `4a0fc69b8fb802249daf86b41aadb53444493bd7` (followed by trigger commits on that branch).
- Dense Actions run `52556527926` succeeded. It decoded one frame per second at 640 px width and generated 1,933 frames (timestamps 00:00 through 32:12), 121 contact sheets (16 frames/sheet except final partial sheet), and `frame-index.csv`.
- Dense artifact: `jcc-dense-1fps-timeline`, ID `18160810197`, compressed size 99,563,215 bytes, SHA-256 `a36bba64ba0172ea3f7df6162a4aa6170f64515044d26996aa306d898893afc2`, expiry 2027-01-12 15:53:30Z. Downloaded and unpacked for analysis in this session.
- The one-second timeline is for scene transitions and candidate-window selection, not proof of exact touch gestures or action causality. The source video itself remains in the Release; extracted frames are derivative analysis data.

## Visual facts established from sampled frames

- The recording is a 16:9 mobile-game capture with the shop row at the top, board in the central area, bench along the bottom, player list on the right and traits/HUD on the left.
- Multiple board/background themes occur: pink/cake-like, blue/purple, green and other opponent arenas. A fixed color-only board detector or one global background template is therefore unsafe.
- UI states include shop/refresh, augment choice, carousel/selection, preparation, combat, opponent-board views and victory. Screen-state classification must precede any action proposal.
- The visible board placement grid is a useful calibration signal when a unit is being positioned. Dense 1-fps inspection found representative grid-overlay frames around 11:09–11:10, 11:27, 18:26–18:27 and 29:40. These are candidate source timestamps, not yet a complete calibration set.
- Frames around 11:09, 18:26 and 29:40 show the placement grid and bottom bench together at readable 640x360 analysis scale. These should be prioritized for high-resolution source-window extraction and cell-center/bench-anchor annotation.
- The recording contains both the player's pink board and other arena views. A board-view ownership/screen-state gate is needed before treating any detected units as the user's own units.

## Implications for current code

- `BoardUnitVision.detect` intentionally leaves mobile-wide candidates in `Area.UNKNOWN`; its current code only assigns BOARD/BENCH on the calibrated PC aspect-ratio family. The video supplies real mobile visual examples for a future mobile-specific calibration, but does not by itself authorize changing the classifier to guess areas.
- `BoardLayoutCalibrationCodec` and `BoardCalibrationVerifier` can validate a supplied draft profile, but they do not discover the 28 board cell centers or 9 bench anchors from the screen.
- `BoardScanCoverageVerifier` is a strict downstream contract, not a per-cell scanner. It requires all 37 cells explicitly classified on one frame with confidence >=0.90 and matching calibration/build provenance.
- The next safe step is to extract native-resolution short windows around the candidate timestamps, derive a geometric grid model from the visible placement overlay, test it across at least two distinct frames/themes, and record per-cell confidence/occlusion. Do not use low-resolution contact-sheet pixel coordinates as production calibration.
- Shop row geometry is visually consistent with the top-of-screen mobile shop, but champion card identities/costs need high-resolution crops and ground-truth labels before tuning OCR/templates.
- Do not bulk package the game's artwork from the recording into the APK. Use frames as private test fixtures/evaluation references only unless rights review explicitly permits redistribution.

## Annotation work still required

- For each selected frame/window: timestamp, frame resolution, scene type, own-board vs opponent-board, preparation vs combat, shop visibility, augment/carousel overlay, board/bench visibility, grid-overlay visibility, occlusion, quality and game-build evidence.
- Label board cell centers and bench slot centers from native-resolution frames; retain normalized coordinates and frame provenance.
- Add hard negatives: combat particle effects, player-list/trait panels, shop portraits, augment cards, opponent arenas, empty/occluded cells, and transitions.
- Do not infer exact unit identities, costs, round economy or official S19 rules from visually ambiguous contact-sheet thumbnails.

## Native-resolution ROI refinement

- The 640×360 dense derivative contains a stable black letterbox from rows 288–359; the rendered game viewport occupies rows 0–287 (640×288, 20:9). This was measured on representative frames around 11:09, 18:26 and 29:40 by row luminance, not inferred from the device model.
- For video-derived ROI work, crop the black letterbox first and normalize coordinates against the active 640×288 game viewport. Do not normalize shop/board/bench positions against the full 640×360 video canvas.
- Added `.github/workflows/video-hires-windows.yml` on the video-analysis branch. It verifies the same Release asset, probes the source dimensions/frame rate/duration, and extracts native-resolution 2-fps windows around 11:07–11:13, 11:24–11:30, 18:23–18:30 and 29:38–29:44. Run `52558421012` was still in progress at this checkpoint; no native-resolution dimensions or crop results are claimed until its artifact is inspected.
- These short windows are selected to capture the placement-grid overlay with surrounding before/after frames, the top shop, central board and bottom bench. They are intended for geometric cell-center and bench-anchor measurement, not action-label inference.
