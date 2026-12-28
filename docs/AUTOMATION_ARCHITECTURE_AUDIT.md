# Automation architecture audit — JCC CN S19 Android

Audit date: 2026-12-29  
Branch: `ppocrv6-android-experiment`

## Decision summary

Keep the existing Android MediaProjection capture service as the sole screen-capture owner. Keep AccessibilityService as a separately user-enabled gesture bridge. The remaining critical work is not adding another capture library: it is wiring the existing capture, observation, network, decision, action and verification components into one lifecycle-safe, single-step runtime.

Do not describe the app as an autonomous player until the entire chain has been verified on the real JCC CN S19 Android client.

## Current code facts

### Capture and perception

- `CaptureService.kt` owns MediaProjection, VirtualDisplay, ImageReader, OCR and overlay lifecycle.
- It publishes a `CapturedAgentFrame` through `LatestAgentFrameStore` only when the current foreground package is the JCC CN target package and the HUD parser believes the frame is a game screen.
- The currently published agent observation is still image + HUD only. The capture log explicitly reports `shop=0 board=0`.
- `BoardVisionAnalyzer` runs in the capture path, but its result is currently diagnostic/logging only. The analyzed units are not promoted into `FrameBoardEvidence`.
- Shop five-row hypotheses and `ShopChampionParser.parseStableCandidateRow` remain diagnostic-only. There is no verified shop calibration loaded by the service and no `FrameShopEvidence` passed into the agent frame.
- The visual asset manifest is intentionally empty until S19 CN portrait/equipment assets have valid provenance and redistribution permission.
- The board and shop calibration adapters are deliberately fail-closed. No real device calibration profile or verified game-build binding is installed.

### Agent contracts

- `SingleStepAgentCoordinator` exists and executes at most one cloud-planned action per call. It checks automation state, network availability, foreground game state via its injected observation, action allowlist, frame-bound preconditions, and post-action verification.
- `CaptureServiceAgentObservationSource` can obtain a fresh frame from `LatestAgentFrameStore`.
- `HttpsCloudDecisionProvider` implements the client-side HTTPS contract for the project's own gateway. It requires a short-lived session token and does not embed provider credentials in the APK.
- The coordinator, observation source, cloud provider and concrete Android executor are not yet wired together in `CaptureService` or another lifecycle-owned runtime.
- There is no concrete `AgentActionExecutor` adapter from `PlannedGameAction` to `ChessCoachAccessibilityService.tap/swipe` yet.
- No Android service currently owns and closes an `AgentNetworkMonitor` alongside the coordinator.

### Accessibility gesture bridge

- `AndroidManifest.xml` declares `ChessCoachAccessibilityService` with the required binding permission and XML configuration.
- The service exposes normalized tap/swipe dispatch, checks that the target package is foreground, checks the explicit automation-enabled atomic flag, limits gesture duration, and allows only one gesture at a time.
- A successful callback means Android completed the gesture only. It does not prove that the game accepted a purchase, drag, augment or equip action.
- The bridge does not make decisions and is not currently connected to `SingleStepAgentCoordinator`.
- The app must expose a clear user-facing opt-in and immediate stop control before any gesture can be dispatched. Automation remains disabled by default.

## Hard blockers before meaningful autonomous play

1. **Real observations:** publish only validated shop/board/augment observations with exact-frame provenance. Until then, the current HUD/image-only frame cannot support most useful actions.
2. **Build identity and calibration:** determine the installed JCC CN game build from a trustworthy source and load only matching, device-verified shop/board calibration.
3. **Runtime wiring:** create one lifecycle-owned agent runtime that binds the existing capture source, network monitor, cloud provider and action executor. Start it only after the user explicitly enables recognition and automation.
4. **Concrete executor:** map each action type to a narrowly validated gesture; reject unsupported actions. Check game foreground and automation/network state immediately before dispatch.
5. **Post-action verification:** obtain a genuinely post-gesture fresh frame and verify the expected state transition. Never retry an action whose result is unknown; re-observe first.
6. **Mainland connectivity:** do not hardcode an overseas provider endpoint or assume it works without VPN. The gateway deployment and reachability path for the user's usual mainland/no-VPN network remain unresolved.
7. **Real-device acceptance:** verify the complete chain on the actual Android device and JCC CN S19 client before enabling automatic play.

## Safe implementation order

1. Finish the user-facing automation master switch and stop semantics; make pause/service destruction cancel pending work and clear stale frames.
2. Add a single runtime owner with deterministic start/stop/close behavior and a strict one-cycle-at-a-time mutex.
3. Implement a concrete executor only for actions whose preconditions and result verifiers are already complete. Keep move, sell, equip and augment actions disabled until their visual evidence and verifiers are implemented.
4. Promote shop/board evidence only after real device calibration and multi-frame validation. Synthetic fixtures are for tests, never production trust.
5. Add integration tests for service lifecycle, network loss before/during a cycle, stale frames, cancellation, wrong foreground package, action timeout and inconclusive verification.
6. Run real-device acceptance on harmless/low-risk interactions before expanding the action allowlist.

## Mature code reuse notes

- `steve1316/android-cv-automation-library` is GPL-3.0. Its accessibility gesture and lifecycle patterns can inform the implementation, but do not add its capture service because ChessCoach already owns MediaProjection.
- `TeamFightTacticsBots/Alune` is AGPL-3.0 and targets TFT Set 17 / ADB automation, not JCC CN S19 Android. Reuse only general state-machine ideas; do not import game assets or strategy.
- `zhansan379/jcc_s18` is MIT and provides useful PC/S18 OCR and green-health-bar CV patterns. Its fixed PC geometry and old game data are not mobile S19 truth. Attribution is retained for code that has been ported.
- Never copy game art or creator video into the APK merely because it is publicly visible. See `PUBLIC_GAMEPLAY_DATASET.md` and `VISUAL_TEMPLATE_PIPELINE.md`.

## Acceptance statement

Current state: capture, OCR diagnostics, conservative perception adapters, cloud request contracts, a single-step coordinator and an Accessibility gesture bridge exist as separate pieces. **The production runtime is not integrated; actionable shop/board observations are not yet available; automatic gameplay is not demonstrated.**
