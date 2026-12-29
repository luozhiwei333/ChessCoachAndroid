# Board calibration verification

`BoardCalibrationVerifier` is the verification boundary for a manually prepared JCC CN S19 layout draft.

## Input contract

- A draft `BoardLayoutCalibration` must have `verifiedOnDevice=false`.
- At least three distinct frame samples are required by default.
- Every sample must carry a nonblank frame ID and a 64-character SHA-256 image-content fingerprint, positive dimensions, the exact game build, and an aspect ratio within 0.025 of the draft.
- Frame IDs and image-content fingerprints must both be unique, so a caller cannot promote a profile by relabeling the same screenshot as multiple frames.
- Every sample must contain exactly one detected center for every configured board and bench anchor.
- Each configured anchor must be matched within the draft's X/Y tolerances in every sample. Matching consumes detections, preventing one detection from satisfying multiple anchors.
- At runtime, a detected unit must fall inside exactly one anchor tolerance window. If two windows overlap around that candidate, the adapter rejects it instead of selecting the nearest anchor.

## Output contract

Only a successful verification returns a copy with `verifiedOnDevice=true`. Failure returns no profile and a stable reason code. This verifier does not choose grid coordinates, infer game build identity, or prove that portrait templates are correct; those remain separate responsibilities.

## Remaining integration

The current CaptureService does not yet collect these samples or expose a calibration UI. The verifier is deliberately a pure, deterministic boundary so the future UI can gather selections without bypassing the runtime trust gate. No calibration is bundled or enabled by default.


## Live evidence boundary

The current CaptureService invokes board CV for diagnostics but does not load a verified device board-layout profile or pass `FrameBoardEvidence` into the agent frame encoder. Even when a unit identity is successfully mapped in an isolated adapter test, `GameObservation.boardEvidenceComplete` remains false. A partial list of recognized units is not proof that empty cells were scanned or that occluded/missed units are absent. Purchase verification therefore remains INCONCLUSIVE until a real device calibration and frame-level coverage report prove the full 7×4 board and all 9 bench slots were scanned.


## 37-cell coverage contract (implementation groundwork)

A new `BoardScanCoverageVerifier` defines the fail-closed acceptance contract for 28 board cells plus 9 bench slots. Every cell must be explicitly classified OCCUPIED or EMPTY for the same fresh frame, calibration ID and game build, with unique indices and confidence at or above threshold. Missing cells, duplicate indices, UNKNOWN/OCCLUDED states, low confidence, stale frame provenance, and build/calibration mismatch are rejected. This verifier is currently unit-tested infrastructure only; CaptureService does not yet produce these per-cell classifications. It must not be interpreted as live board coverage or purchase authorization.
