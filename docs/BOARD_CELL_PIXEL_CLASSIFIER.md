# Board cell pixel classifier — S19 CN mobile

## Purpose

`BoardCellPixelClassifier` is a pure Kotlin pixel-backed classification primitive between captured ARGB frames and the existing `BoardFrameScanAssembler`.

It uses a 4×4 grid of average RGB samples (48 normalized values) for each calibrated cell crop. The profile stores a known-empty appearance reference independently for all 28 board cells and 9 bench slots.

## Fail-closed semantics

- `EMPTY`: only when the current crop matches that exact cell's trusted empty reference within its configured appearance distance and the resulting similarity confidence passes the threshold.
- `OCCUPIED`: only when exactly one same-frame, same-calibration positive unit mapping claims the cell, with sufficient confidence, and the current crop does not simultaneously match the empty reference.
- `OCCLUDED`: only when one same-frame explicit occlusion result passes the confidence threshold and there is no conflicting positive-unit evidence.
- `UNKNOWN`: changed appearance without positive unit evidence, ambiguous/duplicate evidence, stale or mismatched positive evidence, conflicting signals, or a crop that does not match the empty reference.

A changed pixel patch is never enough to infer an occupied unit. This avoids treating combat effects, board theme changes, particles, or unrelated overlays as a champion.

## Trust boundary

The classifier requires a complete 37-cell `BoardCellEmptyAppearanceProfile` marked device-verified and pinned to a game build and frame aspect ratio. Positive unit evidence must be produced by a separately calibrated detector/ground-point mapper. Occlusion evidence must come from a separately validated occlusion detector.

CaptureService invokes the classifier through the 37-cell scan pipeline for diagnostic-only same-frame scans when authenticated geometry and empty-appearance profiles are available. A user-facing ground-point calibration overlay now labels health-bar centers against numbered cell anchors across three real capture frames; its verifier derives separate board/bench offsets and persists the profile with a Keystore HMAC. The stable unit tracker and ground-point evidence assembler now produce unique current-frame cell evidence only when the exact frame ID, game build, geometry identity, confidence floor, temporal support and non-colliding cell mapping all match. The current sparse mint-green detector still does not identify champions and has no validated occlusion producer. Scan output is not published into AgentFrameEncoder or action execution.

## Validation

Synthetic unit tests cover descriptor dimensions/range, exact empty-reference matches, changed-patch UNKNOWN behavior, unique mapped-unit OCCUPIED behavior, duplicate evidence, explicit occlusion, conflicting signals, untrusted/mismatched profiles, and invalid frame/threshold inputs.

These tests verify code semantics only. They do not establish accuracy on real JCC CN S19 screenshots. Before runtime use, create geometry, empty-appearance and ground-point profiles on the target device/game build, validate them across multiple board themes, unit sizes and effects, and add a separately validated occlusion signal. The resulting 37 assessments must still pass `BoardFrameScanAssembler` and `BoardScanCoverageVerifier` on the same frame.


## Additional trust-boundary hardening

- Every one of the 37 cell references must have a distinct normalized pixel ROI. A profile that aliases multiple cells to the same crop is rejected.
- All external positive-unit and occlusion evidence must belong to the exact frame being classified. Stale evidence rejects the entire frame rather than being silently ignored.
- Both positive-unit and occlusion evidence must carry the same calibration ID as the trusted empty-reference profile.
- Pixel buffer size validation uses 64-bit dimension multiplication to avoid integer overflow in malformed frame metadata.
- Synthetic tests use distinct cell ROIs and cover duplicate ROI rejection, stale evidence rejection, and calibration mismatch rejection.


## Explicit empty-frame profile creation

The profile constructor is now private. A profile can only be created through `fromExplicitlyLabeledEmptyFrame`, which requires:

- A complete frame with a nonblank frame ID and exact pixel-buffer dimensions.
- A verified device geometry calibration matching the frame dimensions and game build.
- An explicit operator confirmation that all 37 board/bench cells are empty in that frame.
- Exactly 37 valid, cell-specific ROIs in board-then-bench order.
- ROI centers consistent with the corresponding calibrated cell centers.
- No duplicate or overlapping ROIs.

The factory only creates a calibration profile; it does not persist or activate one, infer that an unlabeled frame is empty, or connect the classifier to CaptureService.


## Low-confidence evidence and frame-size hardening

- A low-confidence occlusion candidate is still treated as uncertainty. It now yields `UNKNOWN` rather than falling through to a matching empty-patch result.
- The classifier entry point validates pixel-buffer dimensions using 64-bit multiplication, consistent with the patch descriptor and profile factory.
- Synthetic tests cover both cases, including dimensions whose product would overflow a 32-bit integer.


## Immutable trusted profile snapshots

A profile now defensively copies its 37 cell references and every nested RGB descriptor, then exposes unmodifiable lists. This prevents a caller from changing a previously validated empty-reference baseline after profile creation. Unit tests attempt mutation at both collection levels and verify the profile remains valid and classifies the original empty frame consistently.


## Immutable geometry calibration

The 37 board/bench center coordinates in `BoardGridGeometryCalibration` are now defensively copied and exposed as unmodifiable lists. A verified geometry object can no longer be altered through a mutable list originally supplied by its caller or through the public coordinate properties. This keeps geometry validation meaningful after verification and when the calibration is reused to create an empty-appearance profile.


## Same-frame stable unit evidence assembly

- CaptureService runs the health-bar detector and temporal tracker on the same MediaProjection-derived pixel buffer used by the 37-cell scan.
- The temporal tracker attaches the current capture frame ID to each stable candidate. The assembler rejects candidates whose frame ID does not equal the scan frame.
- Only a matching Keystore-authenticated ground-point profile and geometry profile may map a candidate. The mapper's 0.65 minimum confidence floor and at least two supporting frames are required.
- If more than one candidate maps to the same cell, all candidates for that cell are withheld. The assembler emits no evidence for ambiguous, stale, low-confidence or uncalibrated candidates.
- The positive-evidence confidence floor (0.65) is separate from the 0.90 cell appearance/coverage threshold. This does not lower the empty-cell threshold.
- Output is currently diagnostic-only. No unit identity, complete board state, occlusion classification, AgentFrameEncoder publication, or game action is inferred from this integration.


## Temporal context boundaries

- Unit temporal support is reset whenever the foreground app cannot be confirmed as the target game, any calibration overlay pauses recognition, or the capture resolution changes.
- Board-unit detection and 37-cell scanning now run only when the target game foreground and current MediaProjection capture session are both verified. Local OCR may still run under explicit user consent when Accessibility foreground state is unavailable, but that fallback cannot produce board-cell evidence.
- Stable unit candidates also carry the current game build. The temporal tracker resets its history on a build change, and the cell evidence assembler rejects mismatched build provenance.


## Agent observation boundary

The 37-cell pixel scan and stable health-bar ground-point evidence are currently diagnostic-only. CaptureService does not pass them into `AgentFrameEncoder` or `GameObservation.board`. The existing board observation adapter is a separate portrait-identity path and requires a verified `FrameBoardEvidence`; it must not be populated from cell occupancy alone. Before connecting board scan output to agent decisions, validate device calibration, empty-cell references, same-frame unit mapping, unknown/occlusion behavior, and full 37-cell coverage on real S19 game frames.
