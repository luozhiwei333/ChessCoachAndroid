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


## Automated grid-overlay candidate triage (50-frame set)

A simple HSV mask was run over the native-resolution set to rank frames for manual review. The ROI was x=400..1249, y=250..649 in the 1600×720 autorotated frame; mask thresholds were OpenCV HSV H=78..112, S≥55, V≥100. Frames with cyan-mask occupancy above 7% were selected. This is a triage heuristic, not a trained detector or ground-truth label; blue UI accents can create false positives.

| Timestamp | Frame | Cyan-mask occupancy | Manual observation |
|---|---|---:|---|
| 11:09.0 | 11m07-11m13/frame-05.jpg | 14.1% | 5/5, 7×4 grid overlay visible |
| 11:27.0 | 11m24-11m30/frame-07.jpg | 13.1% | 5/6, grid overlay visible during unit interaction |
| 18:26.0 | 18m23-18m30/frame-07.jpg | 12.9% | 7/7, grid overlay visible |
| 18:26.5 | 18m23-18m30/frame-08.jpg | 10.0% | 7/7, grid overlay visible |
| 18:27.0 | 18m23-18m30/frame-09.jpg | 9.7% | 7/7, grid overlay visible |
| 18:27.5 | 18m23-18m30/frame-10.jpg | 9.2% | 7/7, grid overlay visible |
| 18:28.0 | 18m23-18m30/frame-11.jpg | 10.8% | 7/7, grid overlay visible |
| 18:28.5 | 18m23-18m30/frame-12.jpg | 9.4% | 7/7, grid overlay visible |
| 18:29.0 | 18m23-18m30/frame-13.jpg | 9.6% | 7/7, grid overlay visible |
| 29:40.0 | 29m38-29m44/frame-05.jpg | 10.5% | 9/9, grid overlay visible |
| 29:40.5 | 29m38-29m44/frame-06.jpg | 10.4% | 9/9, grid visible while a lower shop/modal panel occludes the bench and lower board |
| 29:43.5 | 29m38-29m44/frame-12.jpg | 11.2% | 9/9, grid visible with the lower panel closed |

The overlay toggles within half-second intervals: 11:27.0 is positive but 11:27.5 is absent; 29:40.0/29:40.5 are positive, 29:41.5 is absent, and 29:43.5 is positive again. This reinforces that grid-line presence is transient and that the scanner needs a fallback geometry model. The 29:40.5 sample is especially useful as a hard occlusion case: a visible grid does not imply all 37 cells/bench slots are observable.

## Calibration-model boundary to resolve before live integration

The current experimental `BoardAnchor` contains both `detectionCenter` and `boardPosition`; the unit adapter currently compares a detected green-health-bar center to `detectionCenter`, while the calibration verifier requires all 37 configured centers to be reproduced in every verification frame. These meanings are not yet proven compatible with real match occupancy: a real board is sparse, units have different health-bar vertical offsets, and a frame cannot contain 37 occupied units. Before connecting this path to live observations, separate (a) static board-cell/bench geometry landmarks from (b) per-frame unit detections and occupancy classification. The 37-cell coverage verifier remains a per-frame OCCUPIED/EMPTY/UNKNOWN/OCCLUDED contract, not a requirement to have 37 units on screen.


## Full-video theme and phase sweep from the 1-fps timeline

Downloaded and reviewed the 121 contact sheets from dense Artifact `18160810197` (1,933 one-second samples). The following intervals are useful targets for the next native-resolution extraction; labels below are coarse contact-sheet observations, not final own/opponent ground truth.

| Source interval | Dense contact sheet | Coarse visual label | Why it matters |
|---|---|---|---|
| 07:28–07:43 | `dense-029.jpg` | Green/forest arena; mostly battle/transition, then pink shop scene | Background/theme variation and potential board-switch/scouting negative |
| 08:32–08:47 | `dense-033.jpg` | Purple arena; battle and player-list UI | Strong non-pink background negative |
| 10:08–10:23 | `dense-039.jpg` | Pink shop/transition followed by icy-blue arena; augment/modal appears | Theme transition, modal occlusion, and screen-state classification |
| 21:04–21:19 | `dense-080.jpg` | Special circular carousel/selection arena | Must be classified as a special phase, not forced into the normal 7×4 board geometry |
| 27:28–27:43 | `dense-104.jpg` | Icy-blue arena with dense combat | Combat-phase and effects/occlusion samples |
| 28:32–28:47 | `dense-108.jpg` | Pink own-board-looking scene, 9/9; shop cards open/close | High-occupancy board and shop/modal overlay examples |
| 29:20–29:35 | `dense-111.jpg` | Icy-blue arena transitions through dark/loading frames into pink shop | Board identity, transition detection, and phase boundaries |

The dense timeline confirms that one match recording contains multiple board themes and special layouts. The detector must not assume one background palette or interpret every centered arena as the user's own board. Before board-unit analysis, a screen-state gate must distinguish own board, opponent/scouting board, carousel/special selection, combat, shop/modal, loading and unknown. Until this is validated, opponent/special-phase frames must not enter the trusted own-board observation path.

A follow-up native-resolution extraction was queued on the video-processing branch with six additional 16-second windows (07:28, 08:32, 10:08, 21:04, 27:28, 29:20), alongside the four previously extracted calibration windows. Workflow run: `52664281571`; its artifact is not yet available at the time of this note.


## Expanded native-resolution theme/phase artifact

- Workflow run `52664281571` completed successfully after re-downloading and SHA-256-verifying the original 1,951,853,732-byte video.
- Artifact: `jcc-native-theme-and-phase-windows`, ID `18205172072`, 69,003,247 bytes, ZIP SHA-256 `66cc00cc52d77dafee74e46803df59f94f12956e1769b8fbfafa914744134fe9`, expires 2027-01-13 02:38:15Z.
- It contains 242 native-resolution JPEG frames (all 1600×720 after rotation) across ten windows, plus metadata and a timestamped frame index. The six added windows contain 32 frames each at 0.5-second intervals.
- Direct high-resolution spot checks confirmed: 07:28 green/forest combat arena; 08:32 purple combat arena; 10:08 pink board then dark transition and icy-blue arena; 21:06 circular carousel/selection scene; 27:28 icy-blue combat arena; 29:20 icy-blue combat arena. These samples demonstrate theme and layout diversity; ownership of each arena is not yet reliably labeled.

### Color-mask failure across themes

The same cyan HSV triage (ROI x=400..1249, y=250..649; H=78..112, S≥55, V≥100; threshold >7%) was applied to the expanded windows:
- 10:08–10:24 icy-blue window: 29/32 frames exceed the threshold even when no hex placement overlay is visible.
- 27:28–27:44 icy-blue combat window: 32/32 frames exceed the threshold without a visible placement overlay.
- 29:20–29:36 icy-blue window: 23/32 exceed the threshold, again largely due to the blue arena/background.
This is a confirmed theme-dependent false-positive failure. The mask may help triage pink-board frames but must not be used as a general grid detector. A robust detector should look for hexagonal topology/edge geometry and validate the 7×4 arrangement, not rely on cyan pixel density.


## Temporal-difference probe for transient placement-grid overlay

The native-resolution pairs show a stronger candidate signal than a single-frame color threshold:

- 11:27.0 (grid visible) → 11:27.5 (grid absent);
- 18:29.0 (grid visible) → 18:29.5 (grid absent);
- 29:40.5 (grid visible) → 29:41.5 (grid absent).
- Negative control: 11:27.5 → 11:28.0, with no grid overlay in either frame.

Absolute frame differences make the repeated 7×4 hex outlines stand out in the positive transitions, while the negative control has no coherent hex lattice. A preliminary offline OpenCV Canny probe, using the manually estimated 28-cell polygon layout, measured the expected-edge density relative to a surrounding control ring at approximately 1.064–1.086 for the three positive pairs and 0.953 for the negative pair. This is only an exploratory signal: the geometry is still manually estimated, the margin is modest, and motion/animations also appear in the difference image.

Potential runtime strategy: monitor consecutive frames for the *appearance* of a coherent 7×4 hex lattice in temporal difference; use that onset to bootstrap/refine static grid geometry, then cache geometry after the overlay disappears. If the topology score is weak, the screen is transitioning, or the board is occluded, keep the grid/board state UNKNOWN. Do not treat this preliminary probe as production code or trusted calibration. Cross-theme positive overlay pairs are still needed; the expanded icy-blue windows currently provide important color-mask hard negatives but no confirmed grid-overlay positive.


### Refined 7×4 geometry hypothesis from temporal differences

A small offline fit over the three positive transition pairs and six negative pairs found a consistent first-pass lattice hypothesis in the 1600×720 autorotated frame:

- first even-row center approximately (510, 335) px;
- horizontal center spacing approximately 95 px;
- vertical row spacing approximately 88 px;
- odd rows shifted left by half a column;
- pointy-top hex radius approximately 54 px.

That yields approximate row centers:
- row 0: x = 510 + 95×column, y = 335;
- row 1: x = 462.5 + 95×column, y = 423;
- row 2: x = 510 + 95×column, y = 511;
- row 3: x = 462.5 + 95×column, y = 599.

Normalized by the 1600×720 frame, these are approximately:
- rows 0/2: x = 0.319 + 0.0594×column, y = 0.465 / 0.710;
- rows 1/3: x = 0.289 + 0.0594×column, y = 0.588 / 0.832.

This is a fitted geometry hypothesis from the pink-theme placement-overlay transitions, not a production calibration. The fitting used Canny edge density along the predicted hex boundaries versus nearby control points. The boundary-minus-control signal was +0.037 at 11:27, +0.043 at 18:29, and +0.031 at 29:40; negative pairs were −0.002 (11:28 pink), −0.007 (10:10 icy blue), +0.003 (27:28 icy blue), 0.000 (29:20 icy blue), +0.001 (07:28 green), and +0.005 (08:32 purple). This separation is promising but comes from a small hand-selected set and a manually initialized grid search. It must be revalidated on more positive frames and a different device before use.

The current fitted geometry does not include reliable nine-slot bench centers, health-bar offset regions, or cell occupancy classification. It must not be copied into `BoardLayoutCalibration` yet.


### First-pass nine-slot bench geometry

The bottom bench row is clearer than the initial thumbnail review suggested. In `18m23-18m30/frame-08.jpg` (18:26.5), a cyan-border contour pass found all nine slot rectangles. Their measured bounding-box centers were approximately x=[393.5, 496.5, 596.5, 696.5, 797.0, 896.0, 997.0, 1099.0, 1188.0] px and y≈645–647 px. The last rectangle is partially clipped/occluded, so a linear fit to the first eight centers gives:
- slot-center x ≈ 394.8 + 100.48×slotIndex px (index 0–8);
- slot-center y ≈ 645.8 px;
- normalized x ≈ 0.2468 + 0.0628×slotIndex, y ≈ 0.897.

Cross-checks: 11:09.0 shows eight visible slots corresponding to indices 1–8 with centers within roughly 2 px of this fit for the first seven visible slots; 29:43.5 shows six clearly detectable slots corresponding to indices 2,4,5,6,7,8, also aligning with the same positions. The clipped final slot and partially occluded slots explain the missing contours; absence of a detected border is not proof that a bench slot is absent.

This is a much stronger video-derived bench-center hypothesis than the earlier rough estimate, but it remains a single-device, single-aspect-ratio visual measurement. It is not yet stored as a verified profile. Unit health-bar centers are vertically offset from these slot centers and must be mapped separately.


## Existing green-health-bar detector audit against the native video

A local Python audit ported the current `BoardUnitVision.detect` mint-green segmentation thresholds to three original-resolution pink-board frames. It found:
- 11:09.0, UI count 5/5: 3 candidate bars;
- 18:26.5, UI count 7/7: 2 candidate bars;
- 29:43.5, UI count 9/9: 2 candidate bars.

These are candidate-count comparisons, not a precise false-negative rate: own/opponent ownership and exact on-board-vs-bench placement have not been manually labeled for every visible unit, and the Python port is not an Android runtime execution. Still, the gap shows that the current mint-green segmentation alone is insufficient to provide complete board occupancy.

Some recurring candidate centers are horizontally close to the fitted static grid/bench centers, but their vertical offsets vary. For example, a candidate near normalized (0.381, 0.373) aligns horizontally with a top-row cell center near x≈0.378, while a candidate near (0.237, 0.793) aligns with bench slot 0 near x≈0.247. The candidate y coordinates are above the corresponding static centers by roughly 0.09–0.13 in these examples. Other candidates show different offsets. Therefore a unit health-bar center is not itself a static cell center; the mapper needs calibrated per-unit detection regions or a body/ground-contact anchor, and must return UNKNOWN when multiple rows/slots are plausible.

This is why `BoardGridGeometryCalibration` is separate from unit detection. The next mapper should use x/row geometry plus measured health-bar offset ranges or sprite-footpoint evidence, not 37 fixed health-bar centers. Until that is validated, do not convert partial green-bar detections into complete board evidence.

## 2027-01-01 · 逐格复核与空格回放

重新检查 A05、C08、D12 的可见边界（窗口代号见 tools/board/replay_empty.py）。旧版 88 px 行距、末行 y≈599 的假设与画面不符，请勿用于裁剪。1600×720 画面四行中心目测约 y=351、411、475、541，第二行相对第一行向右错开，近端格距较宽。脚本只取 9 个可定位棋盘格和 7 个备战席位置的 48×40 中心区域。其余位置没有据此取得校准资格。

使用 Python 3、NumPy、Pillow，执行 `python3 tools/board/replay_empty.py /path/to/18164487414.zip`。输入为 run 52558421012 的原始归档，工具先验 SHA-256。按 1 起算的帧号读图，格位索引从 0 起算。四张参考画面与 16 张评分画面互斥，标签由目视判读得出。单场粉色场景，存在相邻帧相关性。脚本模拟像素分支，不启用全盘校准、身份检测或执行。

| 真值 | 数量 | 旧规则判空 | 新规则判空 | 仅备战席 6 改三帧中位数 |
|---|---:|---:|---:|---:|
| 棋盘空 | 87 | 64 | 64 | 64 |
| 备战席空 | 44 | 26 | 26 | 35 |
| 有单位 | 99 | 0 | 0 | 0 |
| 面板遮挡 | 8 | 0 | 0 | 0 |

1600×720、1280×576、640×288 各自结果相同，不能相加计为独立样本。18 处不明确标注排除。这里未判空即未知。旧规则只检查整格差，新规则额外检查逐块及跨界差。两者在该批次没有差别。观察 A09 星形底纹亮度变化后尝试 A09/B09/D09 的逐分量中位数，属于事后探索，跨时间窗口参考不能写入设备校准。需与同帧组均值对照并留出新画面。

### 保留窗口与校准边界

执行 `python3 tools/board/compare_bench_reference.py /path/to/18205172072.zip`。归档来自 52664281571。三张参考图与小归档同名帧字节一致。另取 07:28、10:08、29:20 窗口中未参与前一批评分的 16 帧，单独检查备战席索引 6。每种尺寸下，粉色背景空格 8 例按单帧 A09、三帧均值、三帧中位数分别判空 0、1、8 例。其他主题有单位 4 例、过渡画面 4 例均无判空。时间相邻且只有一场对局，不能由此推算跨设备准确率。

此实验单独比较参考值，不能使用它跳过全盘稳定性校验。实际 A09/B09/D09 并非同一组连续采集帧，局部差也会触发稳定性拒绝。Android 仍先要求所有帧通过原均值稳定检查，再判断参考能否按默认运行阈值认回严格多数样本。均值有效时不变。否则仅当中位数也符合所有帧稳定条件并认回严格多数时才采用，失败则拒绝建立该组校准。此处不放宽任何判空阈值。

### 2027-01-01 · 宽屏单位血条复核

运行 `python3 tools/board/replay_unit_bars.py /path/to/18205172072.zip`。使用同一场录像 7 个时间点的 66 条可见绿色单位血条，含拖动中单位，不包含玩家条和红条。脚本用 Python 模拟候选检测，按原图水平 ±14、垂直 ±6 像素一对一匹配。坐标由目视和候选复核，前三帧用于调试，另外四帧包含战斗、备战及选秀。不是独立标注盲测。

| 分辨率 | 旧规则命中 | 新规则命中 | 新增未匹配候选 |
|---|---:|---:|---:|
| 1600×720 | 11 | 61 | 0 |
| 1280×576 | 3 | 62 | 0 |
| 640×288 | 0 | 24 | 0 |

浅色背景会触发白色玩家数字排除，压缩会抬高边框亮度。仅宽屏在原检查失败时增加形状复核，要求上下边界、左边界、绿色密度、内部暗刻度及两侧填充。既有星级和区域规则不变。低分辨率、残血、重叠和同色装饰仍是风险。此处没有确认身份、阵营、占格或动作资格。完整 Android 设备链路尚未实测。

上表使用 Pillow 双线性缩放。增加第二种模式，仅模拟 CaptureService.imageToSmallBitmap 的向下取整采样（不模拟系统虚拟显示、颜色转换或压缩）。同一 66 条标签，1600、1280、640 宽分别命中 11→61、13→60、26→54，每组未匹配候选均为 0。尤其 640 宽受插值影响大，不应合并成统一准确率。两种模式都只测单帧候选。
