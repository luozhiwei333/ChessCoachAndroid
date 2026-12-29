# Automation architecture audit — JCC CN S19 Android

Audit date: 2026-12-29  
Branch: `ppocrv6-android-experiment`

## Decision summary

Keep MediaProjection as the production continuous-capture owner and AccessibilityService as the separately user-enabled gesture bridge. The next critical milestone remains lifecycle-safe integration of capture, verified observations, network, cloud decision, action execution and post-action verification into one single-step runtime.

Do not describe the app as an autonomous player until the complete chain is integrated and accepted on the real JCC CN S19 Android client.

## Current code facts

### Capture and perception

- `CaptureService.kt` owns MediaProjection, VirtualDisplay, ImageReader, OCR and overlay lifecycle.
- Agent frames are published only when recognition is enabled, the target game is confirmed foreground, and the frame encoder accepts the game-screen observation. Pause clears the latest published frame through `AgentFramePublicationGate`.
- HUD/image observations are published through `AgentFrameEncoder` with exact frame ID and wall-clock capture timestamp.
- **Shop evidence is now conditionally connected to the agent observation path.** `CaptureService.analyzeShopFrame` loads the locally saved `shop_region_calibration`, filters candidate rows against its five measured slot positions before temporal stability scoring, checks current game package version, validates all five slots, and rejects visually unrendered slot regions. Only an accepted validation with all five rendered slots becomes `FrameShopEvidence`.
- `CalibratedShopObservationAdapter` then requires exact frame ID, calibration ID, game-build identity, five unique slot indices, valid champion IDs and costs before adding shop entries to `GameObservation.shop`. Missing/mismatched calibration or uncertain OCR yields an empty shop list. The saved profile on a particular phone still needs real-device log confirmation against the installed game build; source code alone does not prove its live validity.
- This is a calibrated OCR row, not a complete independent card detector. The shop panel boundary and per-card image/name crop pipeline are not independently localized. Popup, refresh, animation and partial occlusion acceptance remain real-device work.
- `BoardVisionAnalyzer` remains diagnostic in the capture path. The capture loop does not currently create and pass verified `FrameBoardEvidence` into agent frames. Board/bench classification and identity for the user's wide mobile layout remain incomplete; portrait/equipment templates are not packaged as a verified JCC CN S19 set.
- Purchase verification was tightened in 0.4.22: it now requires exact gold deduction plus a frame-bound increase in the purchased champion's owned count, and explicit `boardEvidenceComplete=true` on both before/after observations. Missing, partial, low-confidence, stale or incomplete-coverage evidence is INCONCLUSIVE and stops the cycle. **The live capture adapter does not set `boardEvidenceComplete`**, so live purchase confirmation remains intentionally unavailable until calibrated full board+bench coverage is implemented.
- Augment OCR/catalog parsing remains diagnostic unless a patch-pinned CN catalog is admitted.

### Agent contracts and runtime

- `SingleStepAgentCoordinator` performs at most one cloud-planned action per call. It captures a before frame, validates the response/request identity and allowlist, checks network and automation consent again before execution, applies `ActionPreconditionGate`, executes one action, captures a new frame, and calls `ActionResultVerifier`. An unknown or inconclusive result is not retried automatically.
- `CaptureServiceAgentObservationSource` can wait for a fresh frame in `LatestAgentFrameStore`.
- `HttpsCloudDecisionProvider` implements the HTTPS client contract with finite timeouts and no redirects. It requires a short-lived session token.
- The coordinator, frame source, cloud provider and executor are **not yet wired together** under an Android lifecycle owner. There is no production cloud endpoint or Android session-token provider configured.
- `AgentRuntimeStateMachine` is a pure lifecycle gate, not a running runtime. As of 0.4.21 it explicitly requires a live `AccessibilityService` connection in addition to recognition, projection, target-game foreground, validated network and fresh-frame prerequisites. Losing any prerequisite during an active cycle latches STOPPED until explicit reset. This state machine is not yet fed by the live Android service.
- `AgentNetworkMonitor` has route-transition handling and unit tests, but is not yet owned and closed by a live agent runtime.
- `CalibratedShopGestureExecutor` is a narrow preparatory adapter for `BUY_SHOP_SLOT`. It requires a verified five-slot profile, matching game build/aspect ratio, a fresh frame, explicit automation enablement and target-game foreground, then dispatches one normalized tap. It is not connected to the coordinator. Android completing a gesture does not prove the game accepted the purchase.
- Other actions (refresh, XP, sell, move, equip and augment) must remain blocked until each action has reliable live preconditions, a concrete executor and a visual-specific post-action verifier.

### Cloud gateway

- `server/app.py` is a tested prototype implementing `POST /v1/agent/decide` with structured model output and server-side provider credentials.
- The gateway has no production deployment, per-user session system, quota/abuse controls or confirmed mainland no-VPN reachability. The Android client has no configured production endpoint or token issuer.
- Do not embed model API credentials in the APK, invent a gateway URL, or require the user to create paid infrastructure without explicit agreement.

## Hard blockers before meaningful autonomous play

1. **Real-device perception acceptance:** verify the saved shop calibration against the installed game build, and validate shop slot identities/costs over multiple real frames. Board/bench identity, positioning and item evidence remain incomplete.
2. **Game-specific rules:** admit only source-backed JCC CN S19 rules. PC TFT rules and estimated cross-game shop probabilities are not production evidence.
3. **Runtime wiring:** create one lifecycle-owned runtime binding capture source, network monitor, cloud provider, explicit user consent and executor. Pause, service disconnect, app stop and game foreground loss must cancel pending work and clear stale frames.
4. **Cloud availability:** provide a reachable HTTPS gateway and short-lived session-token path without requiring a VPN or embedding provider credentials. No production deployment currently exists.
5. **Action-specific execution:** enable only actions with complete preconditions and a visual-specific verifier. Current shop executor supports only one purchase gesture and is not wired into the coordinator.
6. **Post-action verification:** strengthen purchase verification beyond gold delta alone; never retry a tap whose result is unknown. Capture a new frame and resynchronize first.
7. **Real-device acceptance:** test the full chain on the actual vivo Android device and official JCC CN S19 client before enabling automatic play.

## Safe implementation order

1. Finish explicit automation opt-in and stop controls; bind service connection, projection, foreground and network facts to the lifecycle gate.
2. Implement and test a lifecycle-owned runtime with single-cycle execution and cancellation.
3. Verify the user's saved five-slot shop profile using exact-frame diagnostics; keep board evidence disabled until real mobile calibration and valid templates exist.
4. Wire only the purchase executor behind the full consent, network, foreground, frame-freshness and calibration gates.
5. Improve purchase effect verification, then add XP/refresh only after their independent evidence and verifiers are complete.
6. Admit S19 CN strategy data only after source, patch, locale and region validation.
7. Run real-device tests covering network loss, service disconnect, capture revocation, foreground changes, stale frames, gesture timeout and inconclusive results.

## Acceptance statement

Current state: continuous capture/OCR, conditional calibrated shop evidence, conservative action contracts, a single-step coordinator, an HTTPS gateway prototype and a narrow shop gesture adapter exist. Purchase verification now requires full board+bench coverage, but the live capture adapter does not yet provide it. **The production runtime is not integrated, board evidence is not live, the cloud gateway is not deployed, and automatic gameplay is not demonstrated.**

- 2026-12-29 follow-up: `BoardScanCoverageVerifier` now codifies the 37-cell (28 board + 9 bench) explicit classification requirement and has negative-case tests. It is not connected to the live capture path; no per-cell ROI scanner currently emits EMPTY/OCCUPIED/UNKNOWN/OCCLUDED results. Live board coverage and purchase confirmation therefore remain unavailable.
