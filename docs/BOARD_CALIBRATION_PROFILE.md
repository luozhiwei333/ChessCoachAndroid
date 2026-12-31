# JCC CN S19 board geometry calibration profile

Schema version: `1`.

This document describes the current `BoardGridGeometryCalibration` path. It stores normalized visual centers for the 28 board hexes and 9 bench slots. These are static cell/slot centers, not unit health-bar detections and not occupancy labels.

## Geometry and compatibility

- `boardCellCenters` must contain exactly 28 normalized points, in the app's board-position order.
- `benchSlotCenters` must contain exactly 9 normalized points, indexed 0 through 8 by their list order.
- Every point has `x` and `y` in the inclusive range [0, 1].
- The profile is bound to a nonblank exact game-build identifier and frame aspect ratio. Runtime validation rejects a build mismatch or an aspect-ratio difference greater than 0.025.
- Detection tolerances must be finite and within 0.001..0.12.
- All 37 points must be unique. The calibration object defensively copies its coordinate lists and exposes unmodifiable views.

## Trust boundary

`BoardGridGeometryCodec.decode(json)` **always** returns `verifiedOnDevice = false`. The serialized `verifiedOnDevice` field is informational only; setting it to true in JSON cannot restore trust. There is no caller-controlled boolean override.

A draft can be promoted in memory only through `BoardGridGeometryVerifier.verify`. The verifier requires at least three independent frame samples (configurable minimum 3..10), unique frame IDs and SHA-256-shaped frame fingerprints, matching game build and aspect ratio, a visible grid overlay, exactly 28 detected board centers and 9 detected bench centers per frame, valid unique coordinates, and a one-to-one match of all 37 configured centers within tolerance.

The verifier is a pure algorithm. It requires positive, strictly increasing `elapsedRealtime` timestamps across the supplied frames and a minimum stable span of 1.2 seconds (configurable within 0.5–10 seconds). The capture-history component supplies frame IDs, timestamps, dimensions, game build and preview fingerprints from actual ImageReader acquisitions; the in-game overlay obtains only a fresh three-frame set and asks the user to label all 37 positions separately in each frame. The verifier itself does not collect screenshots or independently attest caller provenance. Do not treat a serialized boolean or a caller-provided sample as a complete production trust chain. Android Keystore-backed authenticated persistence is implemented separately in `BoardGridGeometrySecureStore`, but it has not yet been verified on the target phone.

## JSON shape

```json
{
  "schemaVersion": 1,
  "calibrationId": "device-profile-id",
  "gameBuild": "exact-jcc-cn-client-build",
  "frameAspectRatio": 2.2222223,
  "detectionToleranceX": 0.04,
  "detectionToleranceY": 0.05,
  "verifiedOnDevice": false,
  "boardCellCenters": [
    { "x": 0.25, "y": 0.40 }
  ],
  "benchSlotCenters": [
    { "x": 0.75, "y": 0.82 }
  ]
}
```

The arrays above are abbreviated for illustration only: production decoding requires exactly 28 board points and 9 bench points. The codec validates schema version, point bounds, complete geometry, uniqueness, build/aspect metadata and tolerances. The serialized trust flag is never restored.

## Legacy layout profile

`BoardLayoutCalibrationCodec` and `BoardCalibrationVerifier` belong to a separate, older anchor-based model. `BoardLayoutCalibration` and `BoardUnitObservationAdapter` are still referenced by `AgentFrameBridge.FrameBoardEvidence.fromAnalysis`, but the current `CaptureService` does not supply `boardEvidence` to `AgentFrameEncoder`; it therefore does not publish board units through that legacy path. `CaptureService` and `MainActivity` do not call the legacy codec/verifier. The current CaptureService separately loads `BoardGridGeometryCalibration` and the authenticated empty-appearance profile and runs `BoardCellScanPipeline` against the same captured frame/pixel buffer for diagnostic logging only. The legacy adapter is not a trusted live board-observation pipeline. Do not mix its detection-center/board-target schema or caller opt-in trust semantics with `BoardGridGeometryCodec`.

## Implementation status and next stage

- Implemented: immutable geometry value, strict JSON geometry validation, decode-always-untrusted boundary, multi-frame pure verifier, Android Keystore HMAC persistence, and unit tests.
- Implemented in code: multi-frame empty-appearance acquisition primitive, empty-profile JSON codec and Keystore HMAC store, plus CaptureService diagnostic-only invocation of the same-frame 37-cell scan using the existing MediaProjection bitmap/pixel buffer. The scan loads geometry and empty profiles through authenticated stores and emits a bounded reason/state-count diagnostic; it does not publish board evidence to the agent or authorize actions.
- The pixel classifier's KDoc and older persistence/scan sections below were reconciled to this runtime status; prior statements that the scan was not connected to CaptureService are historical and no longer current.
- Implemented: process-local five-frame capture history bound to ImageReader frame IDs, monotonic callback timestamps, original dimensions, installed game build and preview SHA-256; an in-game overlay lets the user label all 37 board/bench centers in each of three independent frames, verifies ordered-index stability, and saves the result through the Android Keystore HMAC store.
- Not yet implemented/validated: target-device calibration accuracy and Keystore behavior, production positive unit-to-cell mapping, champion identity, validated occlusion detection, and agent action gating. The manual 37-point-per-frame workflow is intentionally conservative and has not been tested on the target phone. The CaptureService does publish HUD/shop frames to `LatestAgentFrameStore`, and the network monitor is instantiated, but the `SingleStepAgentCoordinator` and `CalibratedShopGestureExecutor` are not wired into a single runtime owner; board evidence is not supplied to the frame encoder.
- No real-device geometry profile is bundled. Synthetic test fixtures are not device calibration.
- Next: validate the in-game three-frame 37-anchor and empty-appearance workflows on a real device. Keep unvalidated scan results out of the agent action path.


## Device-local authenticated persistence foundation

`BoardGridGeometrySecureStore` provides an Android Keystore HMAC-SHA256 persistence boundary for a verified 28+9 geometry profile. Save requires the profile to validate against active width, height, and exact game build. Load authenticates the exact JSON before restoring the in-memory verified flag, then revalidates dimensions, aspect ratio, and build. Missing/invalid MAC or key, malformed data, and mismatched runtime dimensions/build return no trusted profile.

This remains persistence infrastructure paired with a manual in-game geometry acquisition workflow. Both geometry and empty-appearance secure stores are loaded by CaptureService for the same-frame diagnostic scan described below. The geometry overlay is implemented but has not yet produced a real-device sample; empty-appearance acquisition UI and target-device Keystore verification remain outstanding. Synthetic unit tests do not establish game-layout accuracy.


## Same-frame scan composition

`BoardCellScanPipeline.scan` joins pixel appearance classification and 37-cell coverage validation. It requires the empty appearance profile to match the active geometry calibration ID, game build, and aspect ratio. A scan is accepted only when the classifier accepts the current frame and all 28 board cells plus 9 bench slots pass coverage.

If geometry is trusted but the profile or external evidence is missing, stale, mismatched, ambiguous, or low-confidence, the pipeline emits 37 UNKNOWN cells and incomplete coverage. If geometry itself is not trusted, it emits no addressable cell results. It never carries observations forward from a previous frame.

CaptureService now calls this pipeline on the exact MediaProjection-derived bitmap/pixel buffer used by the current OCR pass, but only for diagnostics. The empty-profile codec and Android Keystore HMAC store are implemented. The manual geometry acquisition overlay is implemented; empty-appearance acquisition UI, real-device calibration, positive unit-to-cell mapper, validated occlusion detector, and champion identity feed remain unavailable. The scan is not published to AgentFrameEncoder or any action path. Do not feed results into automatic actions until real-device calibration and visual accuracy have been validated.


## CaptureService diagnostic scan integration

The active CaptureService now reuses the pixel buffer already produced for BoardUnitVision and invokes BoardCellScanPipeline on the same captured frame when both authenticated geometry and empty-appearance profiles are available. The frame ID is shared with the downstream OCR/shop observation path. The service records only a reason code and aggregate cell-state counts when the scan status changes.

This is diagnostic-only. No positive unit-to-cell evidence or validated occlusion evidence is supplied, so occupied/changed cells remain UNKNOWN and complete coverage is not expected during ordinary gameplay. The scan is not passed to AgentFrameEncoder, LatestAgentFrameStore, the coordinator, or any action executor. Missing or mismatched profiles remain fail-closed. The manual geometry UI and empty-appearance acquisition overlay are implemented but not yet device-validated; target-device Keystore validation and positive occupancy mapping are still outstanding.


## Capture-bound calibration frame history

`LatestCapturePreview` now retains a bounded process-local history of up to five independently acquired landscape MediaProjection frames, rather than only the latest preview. Each snapshot carries the unique frame ID and capture-session ID assigned at ImageReader acquisition, monotonic callback timestamp, original capture dimensions, exact installed game build, a SHA-256 fingerprint of its downscaled preview pixels, and an owned preview bitmap copy. Old coroutine work is rejected after capture-session replacement. The history accepts frames only after an explicit begin-session call, and end-session atomically invalidates the session and clears frames under the same lock; all frames in a calibration set must share one session. History is reset when capture dimensions or game build change. A consumer can request the newest three (or another requested count of at least three) recent frames; older retained frames are not allowed to make a fresh trailing sample set fail. The request fails closed if any selected frame is stale, recycled, out of order, duplicated by ID, or from a different capture context. History is cleared when capture is released or when source dimensions/game build change. Returned bitmap copies are owned by the caller and must be recycled.

This history is a capture-provenance primitive consumed by the in-game geometry overlay described below. It is process-local and is lost when CaptureService/app process stops. It does not infer the 37 landmarks or verify board-layout stability; the overlay requires the user to label each landmark separately on all three captured frames and then runs the ordered-index verifier. It must not synthesize detector outputs from selected points.


## Geometry index-preservation validation

The geometry verifier compares each observed board/bench center to the corresponding ordered draft index, not merely to an unordered set of 37 points. This prevents a frame with two swapped cells or bench slots from passing a set-wise geometry check. The verifier still allows identical pixel fingerprints across independently acquired frames; unique frame IDs and monotonic timestamps establish separate acquisitions.


## In-game geometry acquisition UI

The floating assistant now exposes a separate `棋盘格位校准` control. It is available only while recognition is enabled and the official game is foreground. The overlay takes the newest three fresh MediaProjection snapshots from the bounded capture history and requires a matching installed game build, identical source dimensions, unique frame IDs, monotonic timestamps, and at least 1.2 seconds between the first and last frame.

The operator labels 28 board cells in row-major order (four rows, left to right) followed by bench slots 0–8 from left to right, separately on each of the three captured images. The overlay provides per-frame undo/reset/navigation and does not enable save until all 111 point selections are complete and the operator explicitly confirms that all 37 placement-cell boundaries are clearly visible in all three original captures. That confirmation is recorded in each verifier sample; it is not an automatic visual attestation. The verifier checks each point against the same semantic cell index in every frame, not merely an unordered point set. It requires all 37 points to be unique and within the configured 0.04 normalized tolerance. Only a verified result can be persisted through `BoardGridGeometrySecureStore` (Android Keystore HMAC). The calibration overlay pauses new OCR/observation processing while it is visible.

This is a manual acquisition path, not automatic grid detection. It has not yet been tested on the target device, and CI does not prove that a user can accurately tap all 37 positions. If the three manual annotations disagree, verification rejects the calibration. The result is still geometry only; it does not establish empty appearance, occupancy, champion identity, or permission to execute actions.


## Stable empty-frame fingerprint semantics

Three separately acquired empty-board frames may be pixel-identical when the board and UI are static. The stable empty-profile verifier therefore requires distinct frame IDs and strictly increasing positive capture timestamps, but does not require different pixel fingerprints. It still compares the 48-value per-cell descriptors across all frames and rejects any cell whose appearance varies beyond the stability threshold. Repeated pixels are not treated as repeated acquisitions because the ImageReader frame IDs/timestamps are captured independently.


## Unit ground-point calibration

The in-game “棋子落点校准” overlay requires a verified 37-anchor geometry profile and three recent MediaProjection frames from one capture session and game build. On each frame, the operator pairs a health-bar center with the corresponding numbered board or bench anchor. Each frame must contribute both regions. The verifier requires unique cell labels per frame, monotonic capture times spanning at least 1.2 seconds, matching frame dimensions/build/geometry, and bounded residuals. Separate board and bench vertical offsets are derived and stored with an Android Keystore HMAC. The resulting profile is not a champion identity model and does not itself enable automatic actions.


## Ground-point tolerance bounds

Ground-point X/Y tolerances are now derived independently from measured residuals, include a small measurement margin, and are capped by both the geometry profile's detection tolerance and an absolute 0.04 normalized maximum. Profiles with looser residuals are rejected rather than widening the mapper's acceptance window. The secure profile codec enforces the same bound.
