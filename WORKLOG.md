# Project Work Log & Handoff

> Canonical continuity record for future development sessions. Read this file before changing code.
> Update it in the same work session as every meaningful implementation, test, build, or release.
> Keep entries factual: distinguish implemented, CI-verified, APK-produced, and real-device-verified.

## Project identity

- Repository: `luozhiwei333/ChessCoachAndroid`
- Active branch: `ppocrv6-android-experiment`
- Product: Android assistant for **金铲铲之战国服 S19** (JCC CN; not PC TFT / 云顶之弈).
- Goal: progress toward reliable full-game automated play, with explicit safety gates and a human-supervised test cycle.
- User's device: Android; official JCC CN client. User normally plays in mainland China without VPN; VPN can introduce network instability.
- User has agreed to install test APKs, perform real-device tests, and return diagnostic logs for iterative debugging.
- Do not ask the user to re-upload already available materials without a compelling reason. Do not repeat old-version uninstall advice.

## Operating rules for every future session

1. Read this file and inspect the current branch HEAD before making changes. Never rely on a previous chat summary as the sole source of truth.
2. Inspect the actual current source and tests before assuming paths, APIs, or architecture.
3. Work on the active branch unless the user explicitly changes it.
4. After each coherent code change: run or inspect the relevant CI workflow, record commit SHA/run ID/status, and investigate failures. Never call a queued/running build successful.
5. Only call an APK a deliverable after the workflow is completed successfully and its APK artifact is confirmed. Provide a verified artifact/download route; never invent one.
6. Keep separate status labels: **implemented**, **unit-tested**, **CI passed**, **APK artifact confirmed**, **real-device verified**.
7. Do not claim background work between user messages. Continue when the user returns.
8. Safety is fail-closed: no stale-frame actions, no actions on uncertain state, no replay of an action after timeout without observing a fresh frame, and stop actions on network loss.
9. Accessibility gesture completion means only Android completed the gesture; it is not proof that the game action succeeded. Require fresh-frame state verification.
10. Mainland network compatibility must be addressed honestly. Do not assume an overseas OpenAI endpoint is reliably reachable without VPN. Keep cloud provider transport abstract/configurable and do not hardcode credentials.
11. Do not fabricate JCC CN S19 champion portraits, device calibration, board identity, or live game observations. Empty verified asset manifests mean no approved templates exist yet.
12. Respect third-party licenses and image/game-asset redistribution restrictions.

## User experience requirements

- Commercial-quality app icon, visual system, main/settings screens, and in-game overlay.
- Separate controls for recognition start/pause and overlay show/hide.
- Minimize overlay into a draggable circular bubble; tapping restores it.
- Overlay transparency control.
- Do not interfere in lobby/loading/non-game screens.
- Focus on user's own board. Ask for opponent scouting only when it materially changes a decision and specify exactly what to inspect.
- Full automation is the long-term goal, but begin real-device testing with diagnostics and tightly gated single-step actions.

## Architecture and verified facts at last audit

### Android runtime
- Existing MediaProjection + AccessibilityService implementation is present; do not create a duplicate screenshot service.
- `CaptureService` owns capture lifecycle and publishes frames only when the game package is foreground and screen appears to be in-game.
- Latest frame freshness target: 1.5 seconds; source timeout: 6 seconds.
- Pausing recognition clears latest frame and resets temporal trackers.
- Projection stop/revocation clears capture state.
- `ChessCoachAccessibilityService`:
  - tracks a singleton instance on `onServiceConnected`;
  - checks foreground package against target game before dispatch;
  - uses `dispatchGesture` with normalized coordinates;
  - disables automation and clears in-flight state on interrupt/destroy;
  - reports Android gesture completion only, not game success.
- `CaptureService.onDestroy` releases capture, closes recognizer, cancels service scope, releases OCR engine, removes overlays, and quits capture thread.
- The exact app service binding/lifecycle integration still needs review and tests.

### Agent integration
- `SingleStepAgentCoordinator` and agent contracts exist.
- A concrete `AgentActionExecutor` adapter connecting coordinator actions to the AccessibilityService has **not** been implemented/verified.
- The observation source / cloud decision provider / executor full lifecycle binding is incomplete.
- Existing `ActionPreconditionGate` currently allows only tightly constrained BUY_SHOP_SLOT and CHOOSE_AUGMENT cases plus NO_OP; MOVE_UNIT and several other actions deliberately reject due to incomplete evidence.
- Action result verification must use a fresh frame; a gesture callback alone is not success.
- Existing network monitor uses Android `ConnectivityManager` and `NetworkCallback`, requiring INTERNET + VALIDATED and releasing callback on close. Verify actual current source before modifying.

### Visual data and S19
- S19 catalog files exist for 94 champions and 49 traits, marked third-party unverified and tied to JCC CN S19 19.2d zh_CN metadata.
- Trait catalog validates identity, links, IDs, member costs and thresholds. Synergy evaluator is deterministic but not yet fed reliable live board data.
- Board adapter/calibration contracts and verifier tests exist. Real device calibration is not yet loaded/generated in CaptureService.
- Portrait template manifest `app/src/main/assets/s19_visual_assets_zh_cn.json` intentionally has an empty asset list; no game image assets have passed rights and client-identity verification.
- Diagnostic board/shop OCR does not yet equal trusted agent observations; board/shop data has not been fully integrated into the trusted decision path.

### Dataset / open-source audit
- Public gameplay metadata catalog exists at `data/public_gameplay_sources/s19_cn_video_catalog.json`; currently metadata-only entries, not frame-verified or licensed for download/training/redistribution.
- Do not infer that a public video has been watched or that metadata grants rights to extract/redistribute frames.
- Open-source audit notes are in repository docs; re-check license before reuse. In particular, avoid importing unlicensed game images and incompatible PC TFT assets.

## Previous implementation milestones

- S19 champion/trait catalogs, strict loader, synergy evaluator, and tests.
- Board observation adapter and calibration contracts/verifier with multi-frame, frame fingerprint, build, aspect-ratio, and anchor uniqueness checks.
- Visual asset catalog supports champion portrait templates with champion ID/star-level metadata and validates manifest identity, hashes, image bounds, and redistribution permission.
- CaptureService lazy-loads the visual manifest and logs missing/invalid template status; empty manifest is intentionally safe.
- Metadata-only public gameplay video catalog, validator, tests, and dataset rights documentation.
- Workflow concurrency control for Android APK builds.
- Latest prior confirmed successful Android APK Build before the diagnostics change: run `52348645057`, commit `b6b851e3230819f83f134d367138ceaf73e3f793`, conclusion success. This proves that workflow succeeded for that SHA; check artifacts separately before asserting a downloadable APK exists.

## Current work session — 2026-12-29

### Changes made
- Added `app/src/main/java/com/chesscoach/automation/agent/AgentDiagnosticBuffer.kt`.
  - Structured allowlisted categories/outcomes.
  - Bounded in-memory buffer (default 500, max 5000) with eviction counter.
  - JSON Lines export.
  - Excludes screenshots, OCR text, account/device identifiers, raw frame IDs, and free-form model output.
  - No automatic upload; caller controls persistence/export.
- Added `app/src/test/java/com/chesscoach/automation/agent/AgentDiagnosticBufferTest.kt`.
  - Covers bounded buffer/evictions, export fields, rejection of free-form reason text, invalid capacity, and clear semantics.
- Diagnostic implementation commit: `0a82ef33cd0cc3a0e7b8f549c2cf809b30f70ba7`.
- Test commit and current branch HEAD: `a5663cb13ae9548ed383f8a714485b0f5e1e3fd5`.
- Workflow run `52349381830` for HEAD `a5663cb13ae9548ed383f8a714485b0f5e1e3fd5` was observed **in_progress** at last check. Steps through visual asset tests, cloud gateway tests, and PP-OCRv6 model verification had succeeded; **Build Debug APK** was still running; artifact upload had not yet run. Recheck before reporting status.

### Important code review findings
- The diagnostics buffer is currently a standalone component. It is **not yet wired** into CaptureService, coordinator, network monitor, or accessibility execution.
- Current JSON quoting is safe for current enum/reason-code values, but if any future free-form string field is added, use a real JSON serializer rather than concatenation.
- Current tests were added but their CI result is not yet known; do not claim tests passed until run completion is confirmed.

## Prioritized next work

### P0 — Verify current build
1. Poll workflow run `52349381830` until completed.
2. Inspect all job steps and artifact list.
3. If failed, fetch logs and fix; if success, confirm APK artifact name/download URL and record it.
4. If successful artifact exists, provide the user the verified APK route and a short safe test checklist.

### P1 — Make diagnostics useful in real testing
1. Inspect existing `coach.log` and export/share UI implementation before changing.
2. Integrate structured diagnostics with capture lifecycle, recognition pause/resume, network changes, coordinator decisions, execution rejection/completion, and fresh-frame verification.
3. Persist bounded logs locally (rotation/size cap); expose explicit user-triggered export/share. Never auto-upload.
4. Include build/version, app/game version if safely available, frame freshness, confidence, reason codes, and durations; do not log account identifiers or unnecessary content.
5. Add tests for persistence, rotation, redaction, and export correctness.

### P2 — Service lifecycle and action execution
1. Inspect full current implementations of CaptureService, ChessCoachAccessibilityService, AgentNetworkMonitor, SingleStepAgentCoordinator, observation source, and decision provider.
2. Design a testable runtime owner/state machine with idempotent start/stop and explicit states (disabled, waiting for game, capturing, decision pending, executing, verifying, stopped/error).
3. Ensure user recognition toggle, overlay visibility, service destruction, projection revocation, foreground package loss, and network loss stop the pipeline and clear stale frames.
4. Add a concrete executor adapter only after inspecting exact contracts. Use a strict action allowlist; recheck current frame, foreground package, user enablement, and network immediately before dispatch.
5. Require a fresh observation and action-specific verifier after dispatch. On timeout, state is unknown; do not replay action blindly.

### P3 — Trusted game observations
1. Keep board/shop observations diagnostic-only until same-frame identity/confidence/calibration checks pass.
2. Do not invent or silently trust device calibration or portrait templates.
3. Build test hooks/diagnostic evidence path to make future user-provided device test results actionable.
4. Use public gameplay material only under explicit rights and correct JCC CN S19 verification.

## Session update template

For each future work session, append:
- Date/session:
- Starting branch HEAD:
- Files changed:
- Commit SHA(s):
- CI run ID/status/conclusion:
- APK artifact confirmed? (yes/no + exact name)
- Tests run and results:
- Real-device evidence (if any):
- Open blockers:
- Exact next action:

## User test protocol (when a verified APK is available)

- Confirm app version/build number and Android version.
- First test app launch, permissions, overlay show/hide/minimize/restore, recognition pause/resume, and clean stop.
- Then test capture/diagnostic-only in lobby and in a real match; confirm no actions occur while paused or outside the match.
- Only enable single-step actions after the build explicitly indicates they are enabled and their preconditions pass.
- Export diagnostics using the in-app explicit action and share the file. The log must be scrubbed of private identifiers before any external sharing.


## Session update — 2026-12-29 (work-log automation)

### Changes made
- Added `scripts/check_worklog_freshness.sh`.
  - Finds the latest commit that changed `WORKLOG.md`.
  - Fails with an actionable GitHub Actions error if any repository path other than `WORKLOG.md` changed afterward.
  - Reports the latest work-log checkpoint SHA when current.
- Updated `.github/workflows/android.yml`.
  - Checkout now uses `fetch-depth: 0` so the freshness script can inspect full history.
  - Added `Check project work log freshness` before the Android build/test steps.
  - The check is part of the existing Android APK workflow; it runs on pushes to the configured branches and workflow_dispatch.
- Script commit: `4dc0f08df8bce62d5cce9ae4147a20296ad4b6fd`.
- Workflow commit: `267d527e1aca5a02af4206b48ca736246ee50a9d`.
- This WORKLOG update is the required checkpoint for those commits. Its resulting commit SHA becomes the new expected branch HEAD.
- CI for the final WORKLOG checkpoint commit must be inspected before claiming the automated check passed.

### Behavior and limitation
- A code/config/docs commit made after the latest WORKLOG commit intentionally fails the freshness step until a subsequent WORKLOG update is committed.
- If code and WORKLOG are committed together, or WORKLOG is committed after the code changes, the check passes.
- This is a guardrail, not a substitute for reviewing the content: the check verifies that the log was updated after repository changes, not that every statement in the log is semantically complete.
- GitHub Actions runs triggered by an intermediate code-only commit may fail before the follow-up WORKLOG commit; the later WORKLOG commit triggers a fresh run and should pass. The branch workflow concurrency setting may cancel the earlier run.

### Next actions
1. Verify the branch HEAD and final workflow run after this checkpoint commit.
2. Confirm the freshness step passes in GitHub Actions.
3. Continue with the P0 build/artifact verification and P1 diagnostics integration listed above.


## Session update — 2026-12-29 (diagnostic journal integration)

### Baseline build verification
- Verified branch HEAD before this work: `89df0a0841c2dfc043b273675695d1bf0e82b4c6`.
- Android workflow run `52350250580` completed successfully for that SHA.
- The new `Check project work log freshness` step passed.
- Visual asset fetcher tests, cloud gateway tests, PP-OCRv6 model verification, `testDebugUnitTest`, and `assembleDebug` all completed successfully.
- Confirmed non-expired artifact `ChessCoach-debug`, artifact ID `18073611116`, size 52,547,200 bytes. This artifact belongs to the baseline SHA above, not the later diagnostic integration commits.
- Earlier diagnostics test run `52349381830` was cancelled during APK build and produced no artifact; do not treat it as a successful build.

### Changes made after the verified baseline
- Added `AgentDiagnosticJournal.kt` (commit `d05b131901ae3a8e1b44ef30854cc4e85f68638b`).
  - App-private local JSONL persistence.  - Per-file byte cap, two rotating backups by default, explicit export and clear.
  - Export includes schema header and retained events oldest-first.
  - No network upload.
- Added `AgentDiagnosticJournalTest.kt` (commit `c22bb609e04b8b3e24e82f196a4a7cb29719677b`).
  - Covers rotation/order, structured allowlisted export, and clearing current/backup files.
- Wired `CaptureService` (commit `d0c90bee9ea0f413561f61f848191f9b8cc3b1d7`).
  - Records service lifecycle, recognition enable/pause, projection revocation, frame publication, and frame rejection.
  - Diagnostic-write failures are swallowed and cannot interrupt capture.
  - Existing raw `coach.log` remains separate and unchanged.
- Updated `MainActivity` (commit `3219fd603a981908b673e1c46d157edc8de719c2`).
  - Adds a recommended explicit "copy redacted diagnostic report" action.
  - Keeps raw OCR-containing log copy as a separately labelled legacy action.
  - Clear-log action clears both raw and redacted logs.
- Current branch HEAD after code commits: `3219fd603a981908b673e1c46d157edc8de719c2`.
- These code changes have not yet been CI-verified. The required next WORKLOG checkpoint commit will trigger the next Android workflow; inspect its result before calling the integration tested or APK-produced.

### Scope and remaining diagnostic gaps
- Implemented/persisted: capture-service lifecycle and basic observation publish/reject events; explicit local redacted export.
- Not yet integrated: `AgentNetworkMonitor`, `SingleStepAgentCoordinator`, concrete action executor, action precondition/verifier events, app/game version metadata, and a true device/game version probe.
- Coordinator/runtime wiring remains incomplete; no claim of automated play or complete agent telemetry.
- Next: verify this build and tests; then extend safe events to network and coordinator decision/execution/verifier paths, with tests. Preserve the raw log as a separate, clearly labelled diagnostic source because it can contain OCR text.


### Coordinator diagnostic instrumentation — 2026-12-29
- Updated `SingleStepAgentCoordinator.kt` (commit `7825ad364db5bfd9d06f2eb5bf29ea1e3d1c4ffe`).
  - Added an optional, failure-isolated structured diagnostic callback (default no-op, preserving existing call sites).
  - Emits allowlisted decision-accepted, executor outcome, action-verification, and safety-stop events.
  - Stop reason codes are reduced to the stable prefix before any exception/detail suffix; model rationale and free-form error text are not logged.
  - A diagnostic callback exception cannot change an automation decision or action result.
- Updated `SingleStepAgentCoordinatorTest.kt` (commit `fc7a0861f8b11f34bb02a1f5c4906a18099ab2c1`).
  - Successful single-step test asserts the ordered event sequence: decision accepted, executor completed, action confirmed.
- Current code commits since the last verified baseline:
  - `d05b131901ae3a8e1b44ef30854cc4e85f68638b` journal implementation
  - `c22bb609e04b8b3e24e82f196a4a7cb29719677b` journal tests
  - `d0c90bee9ea0f413561f61f848191f9b8cc3b1d7` CaptureService events
  - `3219fd603a981908b673e1c46d157edc8de719c2` explicit redacted export UI
  - `7825ad364db5bfd9d06f2eb5bf29ea1e3d1c4ffe` coordinator event callback
  - `fc7a0861f8b11f34bb02a1f5c4906a18099ab2c1` coordinator event-sequence test
- The journal is now persisted and exported locally from the main screen. CaptureService lifecycle/recognition/frame publish-reject events are wired. Coordinator telemetry is exposed through an injectable callback but is not yet connected to a concrete Android runtime owner because the coordinator itself is not currently instantiated by the app service pipeline.
- CI for these commits is not yet verified. This WORKLOG checkpoint should trigger the authoritative build. Inspect the final run and artifact before any release/test-install claim.


### Diagnostic export integrity hardening — 2026-12-29
- Updated `AgentDiagnosticJournal.kt` (commit `8ef3035b8327e73516f75938093c47025c04f73e`).
  - Export now retains the newest complete JSONL records within a character budget, never truncating a JSON object mid-line.
  - Header is always preserved; event order remains chronological among retained records.
- Updated `MainActivity.kt` (commit `18cdc3b97e862026db02aced59485306fc6c7dff`) to use the journal's bounded whole-line export rather than cutting the last N characters.
- Updated `AgentDiagnosticJournalTest.kt` (commit `7a9cf60e711463196ea8a3c37afff4d59fb71269`) to assert output size and valid JSONL line boundaries.
- Current code HEAD before this WORKLOG checkpoint: `7a9cf60e711463196ea8a3c37afff4d59fb71269`.
- This WORKLOG commit is the final checkpoint for the current diagnostic implementation. The next workflow run must validate all changes together; do not treat intermediate cancelled runs as failures in source code or as successful tests.


## Session update — 2026-12-29 (network diagnostic transition hook)

### Starting-state verification
- Confirmed active branch HEAD before this change: `aa285d07b8e3a148b16ed1a137303c76123f8d12`.
- Confirmed this HEAD matches the latest WORKLOG checkpoint.
- Android workflow run `52351309556` targets that exact HEAD and remains `in_progress`.
- Its `Check project work log freshness` step passed. At the last inspection, the job was still in Gradle setup; all tests/build/upload steps remained pending and no artifact existed.
- The older run `52350800338` ended `cancelled`; it is not a source failure and produced no artifact. Attempting to retrieve its job log returned BlobNotFound, so no further failure diagnosis is possible from that run.

### Implemented — network availability observer
- Updated `app/src/main/java/com/chesscoach/AgentNetworkMonitor.kt` (commit `6b85d68c3837d369269769a96220a16bcb39343d`).
  - Added an optional `onAvailabilityChanged(Boolean)` callback with a no-op default, preserving existing construction call sites.
  - Reports the initial validated-route state and subsequent validated/unvalidated transitions.
  - Deduplicates repeated status notifications.
  - Isolates observer exceptions so diagnostic consumers cannot alter network state or automation behavior.
  - Emits unavailable on close; monitor still requires INTERNET + VALIDATED and does not claim that a specific cloud provider is reachable.
- Added Android-free `AgentNetworkStatusPublisher.kt` (commit `db7e5dc98c9ad595f24cdd47e4cd6637d883d69f`) to deduplicate transitions and isolate observer failures.
- Added `AgentNetworkStatusPublisherTest.kt` (commit `2f01a4b77d045329d3ba85c63a3b05238b3aed98`) covering initial/duplicate/changed states and callback exception isolation.
- These tests are implemented but have not yet been run locally or verified by CI.

### Current state and next actions
- The network monitor now exposes a safe hook; it is not yet instantiated by the app runtime or wired to the diagnostic journal. Do not claim end-to-end network telemetry.
- Current code commits since the previous checkpoint: `6b85d68c3837d369269769a96220a16bcb39343d`, `db7e5dc98c9ad595f24cdd47e4cd6637d883d69f`, `2f01a4b77d045329d3ba85c63a3b05238b3aed98`.
- Next WORKLOG commit is the required checkpoint and will trigger a new Android workflow. Inspect freshness, unit tests, APK build, and artifact before claiming verification.
- After CI, continue by designing a small testable agent-runtime state machine and auditing exact Android service lifecycle ownership before wiring the coordinator. Keep action execution disabled until fresh-frame and foreground/network/user-enable gates are proven.
- No new APK artifact or real-device verification has been confirmed for these changes.

- Follow-up compile-safety review: changed the transition test observer from a Boolean-returning method reference to an explicit lambda compatible with the publisher's Unit callback contract (commit `64a92c8d1f8ef3afb5c02e2e96b076e28bce997a`). CI remains the authority for compilation and test results.


## End-of-day handoff — 2026-12-29

### Final repository checkpoint
- Branch: `ppocrv6-android-experiment`.
- Starting and final code checkpoint before this handoff entry: `2f9b5b4fa27168b48c4c1f514465e73b58eda57e`.
- The checkpoint above includes the AgentNetworkMonitor callback, Android-free status publisher, publisher tests, and explicit Unit-compatible test lambda correction.
- All implementation commits and this handoff are committed to the remote branch; no known uncommitted working-tree state is represented by this GitHub-only workflow. The remote branch HEAD must be rechecked at next startup.

### Work completed today
1. Added safe network availability callback to `AgentNetworkMonitor`, retaining INTERNET + VALIDATED semantics and no-op compatibility for existing call sites.
2. Added `AgentNetworkStatusPublisher` to deduplicate transitions and isolate observer exceptions.
3. Added `AgentNetworkStatusPublisherTest` for initial state, duplicate suppression, state transitions, and callback exception isolation.
4. Corrected the test callback lambda to satisfy the Unit-returning observer contract.
5. Updated this WORKLOG at the code checkpoint and at end-of-day.

### CI and APK closeout — factual status at final inspection
- Latest code HEAD `2f9b5b4fa27168b48c4c1f514465e73b58eda57e` triggered workflow run `52351933807`.
- At final inspection, run `52351933807` was `in_progress`. The work-log freshness check, JDK/Gradle setup, visual asset fetcher tests, cloud agent gateway tests, and PP-OCRv6 model verification had all completed successfully.
- `Build Debug APK` was still `in_progress`; `Upload APK` was pending.
- No artifact was listed at final inspection. Therefore this code checkpoint is **not yet CI-complete**, the Android `testDebugUnitTest` and `assembleDebug` outcomes are not yet verified, and no APK artifact is confirmed.
- Intermediate workflow runs for code-only commits were cancelled by subsequent pushes/concurrency. These cancellations are not test failures and are not successful validations.
- Previously confirmed baseline run `52350250580` and artifact `ChessCoach-debug` / ID `18073611116` belong to older baseline SHA `89df0a0841c2dfc043b273675695d1bf0e82b4c6`, not today's network-diagnostics code. Do not distribute or describe it as the latest build.
- The WORKLOG closeout commit will trigger a fresh workflow run. That run is the authoritative CI check for the final end-of-day repository HEAD; poll it at next startup, and do not claim success before all build/test steps and artifact upload complete.

### Remaining tasks
- [ ] Poll the final WORKLOG checkpoint's Android workflow; inspect all step conclusions and artifact metadata.
- [ ] If CI fails, fetch exact logs and repair before adding more runtime code.
- [ ] Wire network status callback to the local redacted diagnostic journal through the actual app runtime owner; currently the monitor hook is not instantiated/wired end-to-end.
- [ ] Design and test an Agent Runtime state machine with idempotent lifecycle, user recognition enablement, projection permission, foreground-game gate, validated network, fresh-frame gate, decision pending, executing, verifying, and fail-closed stop states.
- [ ] Connect `SingleStepAgentCoordinator` to a real observation source and cloud decision provider only after lifecycle gates are testable.
- [ ] Implement a concrete AccessibilityService action executor with strict allowlist and action-specific fresh-frame verification; Android gesture completion is not game success.
- [ ] Complete trusted live board/shop observations, device calibration, and legally verified JCC CN S19 portrait assets before enabling broader actions.
- [ ] Add safe app/game build metadata to diagnostics where it can be obtained without collecting account identifiers or private screen content.
- [ ] Perform real-device diagnostic-only validation before any single-step action test. No real-device verification was performed in this session.

### Current risks / blockers
- The agent coordinator is still not instantiated in the app's service pipeline; the app does not yet have a complete autonomous decision/action loop.
- The new network callback is an API seam only; no end-to-end network diagnostic event is emitted yet.
- Trusted board identity and game-state observations remain incomplete; do not infer game state from unverified OCR or empty visual templates.
- The current CI build had not finished at closeout. A green freshness step and successful pre-build tests do not prove Android unit tests or APK assembly succeeded.
- Mainland China network reachability to any configured cloud provider remains a separate transport concern; Android VALIDATED connectivity does not prove provider reachability.
- No latest APK artifact or real-device evidence is confirmed.

### First action next session
1. Read this entire WORKLOG and verify branch HEAD equals the new closeout commit.
2. Poll the workflow run triggered by that closeout commit; inspect freshness, all tests, `assembleDebug`, and `ChessCoach-debug` artifact. If it is still queued/running, do not start more commits that would cancel it; wait and poll. If it fails, retrieve logs and fix.
3. Only after final CI is settled, resume runtime-state-machine design from the actual current source and tests.


## Session update — 2026-12-29 (runtime state-machine foundation)

### Startup verification
- Read the complete current `WORKLOG.md` from branch `ppocrv6-android-experiment`.
- The final closeout commit `19e890f2f73441f0a521271b1e19bc78e13c046b` was verified as the head SHA of workflow run `52352108310`.
- Workflow `52352108310` completed with conclusion `success`. Its freshness check, visual asset fetcher tests, cloud gateway tests, PP-OCRv6 model verification, Debug APK build, and artifact upload all succeeded.
- Confirmed non-expired artifact `ChessCoach-debug`, ID `18073204135`, size 52,555,160 bytes, SHA-256 `b0e8e8e190dcf11700e8d06b5152fdf5ac2bf13945b3932c35a9fced8d4a54d1`. Artifact metadata identifies head SHA `19e890f2f73441f0a521271b1e19bc78e13c046b`.
- Older run `52351933807` was cancelled during APK build and has no artifact; it is not the final verification.

### Source audit
- Inspected the actual `CaptureService`, `AgentNetworkMonitor`, `AgentNetworkStatusPublisher`, `SingleStepAgentCoordinator`, agent contracts, and `ChessCoachAccessibilityService` at the verified closeout SHA.
- Confirmed `CaptureService` already clears `LatestAgentFrameStore` on recognition pause and capture release, and only publishes encoded frames while the target game is foreground.
- Confirmed the network monitor callback is still not instantiated/wired by the application service.
- Confirmed the coordinator still has no concrete observation-source/action-executor wiring in the Android service pipeline. Accessibility gestures are explicitly user-gated and Android gesture completion is not game-action verification.

### Implemented — pure runtime state-machine foundation
- Added `app/src/main/java/com/chesscoach/automation/agent/AgentRuntimeStateMachine.kt` (commit `8bb2c8cc173539ecfe902a68ba09bc509da8cb3a`).
- Added `app/src/test/java/com/chesscoach/automation/agent/AgentRuntimeStateMachineTest.kt` (commit `3ad065d1251df27db99ada259a76e5200f7f1378`).
- States: DISABLED, WAITING_FOR_GAME, CAPTURING, DECISION_PENDING, EXECUTING, VERIFYING, STOPPED.
- Readiness requires recognition enabled, projection permission, target game foreground, validated network, and a fresh frame.
- Prerequisite loss during an active decision/action/verification cycle latches STOPPED. Reconnection alone does not resume; explicit reset is required after the owner rechecks gates.
- Unconfirmed action verification latches STOPPED. State machine is synchronized and Android-free.
- Tests cover readiness, the single-step lifecycle, network loss, stale-frame rejection at the execution boundary, unconfirmed action, recognition pause, invalid transition ordering, and reason-code normalization.

### Current verification status
- The two source/test commits are pushed to the active branch.
- The final WORKLOG checkpoint commit below is expected to trigger the authoritative Android workflow. Until that run completes, the new state-machine tests and Android build are **not CI-verified**.
- The state machine is a deterministic foundation only; it is not yet instantiated or connected to CaptureService, AgentNetworkMonitor, Coordinator, or AccessibilityService.
- No new APK artifact for the state-machine commits is confirmed yet. The previously confirmed artifact belongs to the preceding closeout SHA and must not be represented as containing these new commits.
- No real-device verification was performed.

### Next actions
1. Poll the workflow for this WORKLOG checkpoint and inspect every step plus the new `ChessCoach-debug` artifact.
2. If CI fails, retrieve exact logs, fix the issue, and checkpoint again before proceeding.
3. After CI settles, integrate the network status callback into the app-owned diagnostic journal with lifecycle-safe close and tests.
4. Then design the Android runtime owner around the state machine. Keep decision and action execution disabled until projection, foreground, network, fresh-frame, user-enable, and post-action verification gates are connected and tested.



## Session update — 2026-12-29 (network monitor lifecycle integration)

### Starting verification
- Resumed from the recorded runtime-state-machine checkpoint.
- Android workflow run `52442637366` for HEAD `2db386089d8f27750abc1ca403dff2e19c6ea364` completed with conclusion `success`.
- All listed job steps succeeded, including work-log freshness, visual asset fetcher tests, cloud agent gateway tests, PP-OCRv6 model verification, Debug APK build, and artifact upload.
- Confirmed non-expired artifact `ChessCoach-debug`, ID `18111937562`, size 52,565,472 bytes, SHA-256 `77e4d3914d55f273c74b304fee19a32bef29eb25731191896709e36de453d5c2`, attached to the exact HEAD above.
- The workflow job did not list a distinct `testDebugUnitTest` step; do not claim the newly added Android unit tests were executed based only on this workflow result.

### Implemented — CaptureService network diagnostics lifecycle
- Updated `app/src/main/java/com/chesscoach/CaptureService.kt` (commit `2eefa468c747d4c875b45aa295d9050036d0da97`).
- `CaptureService.onCreate` now owns one `AgentNetworkMonitor` instance. It receives the monitor's initial validated-route status and subsequent transitions.
- Network callbacks enqueue journal writes on the existing IO-backed service scope instead of performing file IO on the platform callback thread.
- Structured journal events use allowlisted `NETWORK` category and stable reason codes:
  - `validated_route_available`
  - `validated_route_unavailable`
  - `network_monitor_start_failed`
  - `network_monitor_close_failed`
- `CaptureService.onDestroy` closes and clears the monitor before cancelling the service scope.
- Diagnostic failures remain isolated from capture behavior.
- This status means Android has an INTERNET + VALIDATED route only; it does not establish reachability of any configured cloud gateway or model provider.
- This integration is implemented but not yet CI-verified or real-device-verified.

### Current checkpoint and next actions
- The code commit above is followed by this WORKLOG checkpoint; inspect the workflow triggered by the final WORKLOG commit.
- Verify the new Android source compiles and check all available unit-test/build steps and APK artifact metadata.
- Next, add focused lifecycle/transition tests where feasible and address the state-machine freshness weakness: the Boolean `freshFrameAvailable` must be driven by current `LatestAgentFrameStore` freshness/consumption checks, never treated as a persistent truth.
- Keep the agent coordinator and action execution disconnected until a real runtime owner can prove recognition, projection, foreground, validated network, fresh frame, user-enable, and post-action verification gates.

### Calibrated shop gesture adapter — 2026-12-29- Added `app/src/main/java/com/chesscoach/CalibratedShopGestureExecutor.kt`.
- Commits:
  - `9e90dc8bc143a48cbb55d12ac79373fa1bdb6289` — initial narrow shop-slot gesture adapter.
  - `dccd7ef8dd8ef637d12aa4642869ecc96808c4c4` — require the active game build to match the device-verified calibration.
- The adapter implements the existing `AgentActionExecutor` contract but supports only `BUY_SHOP_SLOT`; all other actions are rejected.
- It requires an explicit five-slot calibration marked device-verified, checks the frame provenance and 1.5-second freshness, checks frame aspect ratio and active game build, and rechecks user automation enablement plus target-game foreground before dispatching a single normalized tap through the existing AccessibilityService.
- Android gesture completion is reported only as `EXECUTED`; the coordinator's fresh-frame `ActionResultVerifier` remains responsible for confirming the actual game effect. No blind retry is introduced.
- Important limitation: this adapter is not instantiated or wired into an app runtime owner. No verified real-device shop calibration or active game-build probe is currently available, so it cannot safely dispatch a purchase in the current app configuration. It is an injectable integration component, not an enabled automation feature.
- Validation status: source added; CI result pending. No real-device verification.
- Next: add focused adapter tests where feasible, then wire a runtime owner only after a trustworthy device/build calibration source and the user-controlled automation lifecycle are available. Verify the workflow and artifact before calling this build deliverable.
- Follow-up hardening commit: `0521098e9895c7d7de78c62ee939d8a17ea8489b`. The executor now snapshots the active game-build probe once and bounds the Android gesture callback wait to 2.5 seconds. A callback timeout is reported as `UNKNOWN` with an explicit no-retry reason because the gesture may have reached the game; it is not mislabeled as a definite rejection.


## CI failure and repair — 2026-12-29

- Verified branch HEAD before repair: `277c00ff7775d1a36adc6b6fef0171b60832a922`.
- Android workflow run `52453585071` for that exact SHA failed at `Build Debug APK`; earlier workflow steps (freshness, visual asset tests, cloud gateway tests, PP-OCRv6 model verification) succeeded. APK upload was skipped; no artifact exists for this SHA.
- Exact Kotlin compiler errors in `CalibratedShopGestureExecutor.kt`: coroutine callback inferred `Nothing?` instead of `GestureDispatchResult`, followed by unresolved result properties. Root cause: generic result type was not explicit at the nested timeout/cancellable-continuation boundary.
- Repair pushed as `e08f86f512de371230447629a44657304d38e0c7`: explicitly typed both `withTimeoutOrNull<GestureDispatchResult>` and `suspendCancellableCoroutine<GestureDispatchResult>`. This preserves timeout -> UNKNOWN/no-retry behavior.
- Validation for repair SHA is pending. Poll its workflow and inspect the complete Gradle result and APK artifact before further code changes. Do not describe any previous APK as containing this repair.


## Successful Android build after coroutine typing repair — 2026-12-29

- Verified branch HEAD `20f77292474327f9cf05bc13ca4e27a1c544efe9`.
- Workflow run `52454113217` completed with conclusion `success` for that exact HEAD.
- All listed workflow steps succeeded: work-log freshness, JDK/Gradle setup, visual asset fetcher tests, cloud agent gateway tests, PP-OCRv6 model download/integrity verification, `Build Debug APK`, and `Upload APK`.
- Confirmed non-expired artifact `ChessCoach-debug`, artifact ID `18116626848`, size `52,563,908` bytes, SHA-256 `2ea7e1c9e0428d50875b788106df50bbd74ad15d593cdf9aecd105b7fd61b8f6`. Artifact is attached to exact HEAD above and expires 2027-03-29.
- This establishes CI build success and artifact availability only. It does not establish successful installation, real-device capture, cloud-provider reachability, verified device calibration, or full-match automation. Confirm whether the Gradle command ran `testDebugUnitTest` by inspecting its log before making unit-test claims.
- Next priority: define the smallest safe user-visible MVP. Wire current fresh-frame source and single-step coordinator behind explicit recognition/automation gates only where real runtime dependencies are available; keep purchase gestures disabled without real device calibration/build probe. Prefer an observable read-only recognition/diagnostic path first, then one tightly scoped verified action.

- Follow-up log inspection confirmed the Gradle command was exactly `gradle testDebugUnitTest assembleDebug`; ` :app:testDebugUnitTest` and `:app:assembleDebug` both completed, and the overall Gradle build reported `BUILD SUCCESSFUL`. The CI unit-test task therefore did run successfully for this SHA.


## Session update — 2026-12-29 (real-device diagnostic triage)

### User-provided diagnostic evidence
- Reviewed the user's exported JSONL report. It shows CaptureService startup, validated Android network availability transitions, recognition enable/pause/resume, and repeated observation rejections.
- The report contains both `target_not_foreground` and `frame_encoding_failed`. These are independent gates; the old telemetry did not reveal the exact underlying rejection.
- Source audit found that `AgentFrameEncoder.encode` returns null not only for JPEG/size/timestamp failures, but also whenever `HudObservation.isLikelyGameScreen` is false. The previous single `frame_encoding_failed` reason therefore conflated HUD screen classification with actual frame encoding rejection.
- Foreground gating depends on the AccessibilityService active-window package. A disconnected service or unavailable active window previously collapsed into the same `target_not_foreground` reason as a confirmed other foreground app.

### Implemented diagnostic improvement
- Commit `b514bcd91e08f079f00e2c545c753a39009a74d4`: added privacy-safe `foregroundStatusCode()` to `ChessCoachAccessibilityService`. It returns only allowlisted status codes and never exposes/logs the actual package name.
- Commit `b4c252560f2dc125b1678d59645dcaba9c18dde4`: updated `CaptureService` to distinguish:
  - `hud_not_likely_game_screen`
  - `agent_frame_encoder_rejected`
  - `accessibility_service_disconnected`
  - `foreground_window_unavailable`
  - `other_app_foreground`
  - successful `frame_published`
- This is diagnostic refinement, not a claim that capture or foreground detection is now fixed. The new reason codes must be observed on-device to identify the dominant failure.
- No screenshots, OCR text, app package names, account identifiers, or raw frame IDs are added to the exported diagnostic report.

### CI and next steps
- Starting code HEAD: `40562413ba2daa1ef4f29e9fd53d6ecc024db7a9`.
- Baseline workflow run `52458162131` completed successfully for that exact SHA; artifact `ChessCoach-debug`, ID `18119091138`, SHA-256 `f3cd8459f6f53be61062e6fbe64a071c3b5e05d6b8adcdf4ab1ec6ff27380961`. This artifact predates the diagnostic refinement commits and must not be described as containing them.
- The current WORKLOG checkpoint will trigger the authoritative workflow for the new source changes. Inspect the final run, Gradle test/build results, and artifact before distributing a new APK.
- If the new log reports `hud_not_likely_game_screen`, inspect HUD parser stage/screen heuristics and OCR evidence next. If it reports `accessibility_service_disconnected` or `foreground_window_unavailable`, fix accessibility service enablement/window detection. If it reports `other_app_foreground`, verify the user was actually in the game at that moment.
- Do not weaken the foreground safety gate or enable gestures based solely on MediaProjection frames. No automatic action is enabled by this change.


## Session update — 2026-12-29 (runtime crash / memory-pressure mitigation)

### User report
- User reports the app suddenly crashes after running for some time. Screen recording is unavailable while the app is active; do not require a recording.
- The supplied JSONL is an agent event journal, not Android logcat/crash stacktrace, so it cannot identify the exception or crash line.

### Source audit
- CaptureService processes 1280px-bounded frames and can allocate a 2x bitmap (4x pixel area) for PP-OCRv6 retry and ML Kit fallback.
- Each frame also allocates a full pixel IntArray for board CV analysis. The OCR and image pipeline therefore has significant transient heap pressure on mobile devices.
- This is a plausible failure path, not a confirmed root cause. Native OCR/OpenCV failures, service lifecycle faults, and device-specific process kills remain possible.

### Implemented mitigation
- Added a managed-heap headroom guard before 2x bitmap allocation. When estimated available heap is below 64 MiB, the enlarged bitmap is skipped and OCR falls back to the source bitmap.
- If the 2x bitmap allocation itself throws OutOfMemoryError, the upscale is skipped rather than continuing with a large allocation.
- Added a terminal OutOfMemoryError handler around the per-frame OCR pipeline: recognition is disabled, the setting is persisted as paused, a privacy-safe `memory_pressure_oom` diagnostic is recorded, and the overlay reports that recognition was paused.
- Existing finally cleanup still recycles source/enlarged bitmaps and releases the OCR busy gate.
- This is a defensive mitigation, not proof that memory pressure caused the reported crash. It does not catch native process aborts or Android low-memory process kills.

### Verification required
- Source commits: `b43b27a495a96fa7ead60ff5b8b4ecea346715d0`, `4691078ddf0f6b4c8e27bf10182cdd796dd21301`, `7a64ad6dba8669a1cfdb106e704b6191b6c56c3e`.
- This verification was completed by workflow run `52459719728` against source HEAD `fbdd55481fc44726d4c26e269b6851c9d7cbefa4`; see the project-cycle checkpoint below. The later checkpoint commits change WORKLOG.md only and do not change the tested Android source.
- On-device follow-up should collect Android crash stacktrace/logcat if the process still exits. The app's event journal alone cannot capture fatal native crashes or LMK kills.

## Project-cycle checkpoint — 2026-12-29 (HEAD / CI / user acceptance audit)

### Repository state
- Active branch verified from GitHub branch API: `ppocrv6-android-experiment`.
- Source HEAD audited before this WORKLOG update: `fbdd55481fc44726d4c26e269b6851c9d7cbefa4`.
- That source HEAD's commit message is `Document runtime crash investigation and memory guard`; its only changed file is `WORKLOG.md`.
- The immediately preceding source commits are all represented above: foreground/frame rejection diagnostics (`b514bcd...`, `b4c2525...`), OCR memory guard (`b43b27a...`), OOM pause handling (`4691078...`), and nullable retry bitmap correction (`7a64ad6...`). No additional unlogged source commit was found in the branch history inspected.
- No uncommitted local working tree can be inspected through the GitHub connector; this checkpoint verifies the remote branch only.

### Latest CI and artifact
- Workflow run `52459719728` (run #569) completed with conclusion **success** for the exact HEAD `fbdd55481fc44726d4c26e269b6851c9d7cbefa4`.
- All workflow steps succeeded: work-log freshness, JDK/Gradle setup, Python visual-asset-fetcher unit tests, cloud-agent-gateway Python tests, PP-OCRv6 model download/integrity verification, and `gradle testDebugUnitTest assembleDebug`.
- The Gradle command explicitly ran both `:app:testDebugUnitTest` and `:app:assembleDebug`; both passed as part of the successful step.
- Confirmed artifact: `ChessCoach-debug`, artifact ID `18119136310`, size `52,564,292` bytes, SHA-256 `b2254928634c82de6b7cb47a514b861194711815be16c6fda5505da37d5ea4e9`, expires `2027-03-29T05:51:48Z`.
- Artifact is attached to exact HEAD above. CI success proves tests/build/artifact creation only; it does **not** prove installability on the user's device, correct JCC CN screen recognition, cloud model connectivity, calibrated gestures, or any successful in-game action.
- Workflow URL: https://github.com/luozhiwei333/ChessCoachAndroid/actions/runs/52459719728
- Artifact URL: https://github.com/luozhiwei333/ChessCoachAndroid/actions/runs/52459719728/artifacts/18119136310

### New user acceptance feedback and design decision
- User explicitly reports that the current test build still cannot recognize the game reliably and cannot automate actions. This is now the primary product acceptance failure, ahead of cosmetic polish and additional diagnostic-only features.
- User indicated the phone did not appear to be overheating before the crash. This lowers (but does not eliminate) thermal shutdown as a hypothesis; it does not establish the crash root cause.
- Reclassify current product state as **engineering foundation / diagnostic build**, not a usable automation MVP.
- Do not present APK build success as product progress or ask the user to repeatedly test builds that only add diagnostics. A new test APK should be requested only when it contains a meaningful end-to-end recognition or execution improvement, or a targeted crash-diagnostic instrument that is necessary to isolate a blocker.
- Maintain fail-closed action safety. Do not loosen foreground, frame freshness, calibration, precondition, or post-action verification gates just to make gestures fire.

### Product gaps confirmed at this checkpoint
- Capture/foreground chain has produced real-device rejections: prior user JSONL included repeated `target_not_foreground` and `frame_encoding_failed`. The latest code splits these into more precise reason codes, but the new reason distribution has not yet been observed on the user's device; therefore capture reliability remains unverified.
- OCR and local board/HUD analysis code exists, but trusted live board/shop observations are not yet demonstrated. S19 catalog metadata (94 champions / 49 traits) is not equivalent to recognizing live champion portraits, stars, items, board positions, shop slots, gold, level, or round.
- Cloud decision transport is an abstraction; no production decision endpoint/session configuration is connected. Android's validated network state is not proof that a mainland-reachable model endpoint is available.
- Single-step coordinator and action contracts exist, but the complete runtime owner/observation/cloud-provider/action-executor wiring remains incomplete.
- Shop gesture adapter is gated by device calibration and active game build identity; no verified calibration for the user's device/game build is available. Gesture callback alone is not action success.
- No real-device verified successful recognition, cloud decision, or game action is recorded. No full-match automation claim is supported.
- Runtime crash root cause remains unconfirmed. Memory guard and OOM pause behavior are defensive mitigations only; native OCR/OpenCV aborts and Android process kills remain possible.

### Revised next-work order (carry forward exactly)
1. **P0 — Establish a reliable real-time game-frame/foreground path.** Inspect current CaptureService, AccessibilityService lifecycle and HUD screen classifier together. Add focused unit/instrumentation seams for each rejection reason. Ensure a fresh frame is actually published while the JCC CN client is foreground; do not weaken safety gates.
2. **P0 — Prove recognition on real JCC CN frames.** Build a deterministic visual observation pipeline for a small, high-value set of fields first (round/stage, gold, level/XP, shop slot text/identity where confidence allows, own-board unit positions/identity). Separate raw OCR candidates from validated game-state facts; expose confidence and explicit unknowns. Do not let uncertain values enter action planning.
3. **P1 — Connect one cloud decision path that can be reached from mainland China.** Add explicit endpoint health/latency and request/response schema validation; do not assume Android INTERNET+VALIDATED means provider reachable. No credentials in source/logs.
4. **P1 — Wire exactly one end-to-end, reversible/low-risk single-step action only after live observation is trustworthy.** Require fresh-frame preconditions, verified device/game calibration, explicit allowlist, and fresh-frame post-action state confirmation. Keep purchase/drag actions disabled when calibration or evidence is absent.
5. **P1 — Add crash forensics.** Persist a bounded privacy-safe uncaught-exception report and, on supported Android versions, inspect `ApplicationExitInfo` on next launch for native crash/LMK evidence. Do not claim this identifies every native failure.
6. **P2 — Only after the above: expand board recognition, strategy depth, multi-action orchestration, UI polish, and full-game automation.**

### Next session first action
- Re-read this checkpoint and verify branch HEAD before editing.
- Start with source-level audit of the exact foreground/frame publication path and the real-time observation data flow; map each stage to an existing test or add a narrow test before changing behavior.
- Treat the user's latest acceptance feedback as the release gate: no claim of usable MVP until real JCC CN recognition is observed and at least one safe action is confirmed by a fresh post-action frame.


### Handoff note after checkpoint commit
- The project-cycle checkpoint itself was committed to the same branch as a WORKLOG-only change. Re-read the branch ref on the next session before editing; the source code remains the exact CI-tested tree described above.
- The confirmed CI run and APK artifact refer to source HEAD `fbdd55481fc44726d4c26e269b6851c9d7cbefa4`, not to a different source build. No source changes were made by the checkpoint update.


## Project-cycle checkpoint — 2026-12-29 (recording dataset and handoff correction)

### Remote repository / HEAD audit
- Active branch rechecked: `ppocrv6-android-experiment`.
- HEAD before this checkpoint: `1f7afbd0b841c1d9ef3ab279e072d46ef6707f06` (`Clarify verified source checkpoint and CI handoff`).
- Its diff against parent `db24867c7d6b5c2783e30f3e9cae7ce084ddbb99` changes only `WORKLOG.md`; no Android source changes were found after the previously audited source tree `fbdd55481fc44726d4c26e269b6851c9d7cbefa4`.
- GitHub branch API confirms the remote branch HEAD. The GitHub connector cannot inspect an unpushed local working tree, so local uncommitted changes remain outside this audit.

### CI verification at current pre-checkpoint HEAD
- Workflow run `52460014041` (run #571, Android APK Build) completed **success** for exact HEAD `1f7afbd0b841c1d9ef3ab279e072d46ef6707f06`.
- Job `162286399984` completed successfully. Work-log freshness check, JDK/Gradle setup, visual asset fetcher tests, cloud agent gateway tests, PP-OCRv6 model download/integrity verification, Debug APK build, and APK upload all succeeded.
- Confirmed artifact: `ChessCoach-debug`, artifact ID `18120135246`, size `52,564,294` bytes, SHA-256 `86d35f367f4e209965876709856ee6c714a7b735fe146d802198a47fa0c292c4`, expires `2027-03-29T05:54:08Z`.
- This run verifies the exact documentation-only HEAD and produces an APK from unchanged Android source. It is not a new recognition/automation implementation and does not change the product acceptance status. It does not establish real-device recognition, cloud reachability, calibration, or successful game actions.
- Workflow: https://github.com/luozhiwei333/ChessCoachAndroid/actions/runs/52460014041
- Artifact: https://github.com/luozhiwei333/ChessCoachAndroid/actions/runs/52460014041/artifacts/18120135246

### Real JCC CN match recording — extracted visual test material
- User supplied one complete screen recording of a real `com.tencent.jkchess` match; the source video is hosted as a GitHub Release asset:
  - Release: https://github.com/luozhiwei333/ChessCoachAndroid/releases/tag/video-test-2026-12-29
  - Asset: `Screenrecording_20261229_140022_com.tencent.jkchess.mp4`
  - Reported asset size: 1,861.43 MB.
  - SHA-256: `a8b1bbccc009645feb87d8008ad8e34e2e36fd4c72cf3b48a28a71bb48b3479b`.
- GitHub Actions run `52476263830` successfully downloaded the Release asset, extracted a frame every 6 seconds, generated 21 JPEG contact sheets, and uploaded artifact `jcc-match-contact-sheets` (artifact ID `18125962901`, 10,859,596 bytes; artifact expiry `2027-01-05T07:54:41Z`).
- The artifact was downloaded and unpacked in the analysis runtime during the prior session. Contact sheets `contact-001.jpg` through `contact-021.jpg` were available; an overview montage was also created. The first and last sheets were visually inspected, and the full set was available for inspection. The last sampled sheet shows the end-game and a visible victory result at approximately 32:06. This is sampled visual evidence, not continuous playback or frame-by-frame action reconstruction.
- Important sampling limitation: 6-second interval sampling can miss purchases, rerolls, drags, item transfers, and short-lived UI states between sampled frames. Contact-sheet thumbnails are not sufficient for fine OCR or reliable identification of every champion/item. Extract high-resolution individual frames or denser local time windows from the already-hosted original only when needed; do not ask the user to upload the 1.95 GB recording again.
- **User clarification about match context:** this recording is a casual matchmaking game, not a ranked game. Its tempo is relatively slow and many players surrender. Any future review must account for early surrenders, opponent exits, lobby attrition, and matchmaking-level strength; do not evaluate its pacing using ranked-game assumptions or infer that slower leveling is inherently an error.
- **Dataset use decision:** preserve this recording/extracted frames as a real JCC CN visual QA and recognition test source. They are not yet a labeled/training dataset: champion/item/augment/round labels, frame-level ground truth, confidence annotations, and rights/redistribution review are not complete. Do not claim that the Android app has recognized these frames merely because the assistant inspected them.
- **No app recognition benchmark has yet been run against these extracted frames.** Next dataset task is to select representative high-resolution frames and create a small manually verified annotation set for screen state, round/stage, gold/level where legible, shop slots, own-board unit locations/identity, items, and augment choices. Keep unknown/ambiguous labels explicitly unknown.

### Review correction / presentation integrity
- A prior assistant response inserted generic web-search game imagery beside the match timeline. Those images were **not** extracted from the user's recording and must not be presented as evidence or as the user's game screen. User explicitly corrected this.
- Only frames actually extracted from the user's recording may be shown as recording evidence. If an illustrative image is useful, label it clearly as a generic illustration and keep it visually separate from evidence.
- The prior narrative population timeline and precise operational judgments were not adequately verified against readable source frames and are withdrawn. Do not reuse those claimed timestamps/population milestones as facts without rechecking original extracted frames.
- Future match analysis must distinguish: directly observed facts, OCR/model hypotheses with confidence, and unknowns. Do not fabricate champion names, item identities, augment text, population, or action timing from small thumbnails.

### Current product status and next priorities
- No Android source code was changed in this cycle. The recording and contact sheets provide a potential real-world QA corpus, not a completed recognition feature.
- Preserve the existing release gate: reliable recognition on actual JCC CN frames plus at least one permitted safe action confirmed by a fresh post-action frame before calling the app a usable automation MVP.
- First engineering priority remains the P0 foreground/frame publication path and trusted real-time observation pipeline in the previous checkpoint. In parallel, create a small high-quality annotated subset from the recording to reproduce and measure recognition errors.
- Keep match-mode context in strategy evaluation: casual matchmaking and ranked games must be treated as separate evaluation contexts; early surrenders and player attrition are part of this sample's observed environment, not proof of an optimal ranked strategy.
- No additional unrecorded Android implementation or real-device test result was verified in this audit.


## Engineering continuation — 2026-12-29 (foreground window retrieval)

### Source audit finding
- Audited `CaptureService.kt`, `ChessCoachAccessibilityService.kt`, `chesscoach_accessibility_service.xml`, `AgentFrameBridge.kt`, `HudObservationParser.kt`, `MainActivity.kt`, `AgentRuntimeStateMachine.kt`, and `SingleStepAgentCoordinator.kt`.
- The capture publisher deliberately requires both a HUD-positive frame and `foregroundStatusCode() == target_game_foreground`. The accessibility foreground resolver first checks `rootInActiveWindow`, then falls back to `AccessibilityService.windows` application windows.
- The accessibility service XML declared `canRetrieveWindowContent=true` but did not request `flagRetrieveInteractiveWindows`. The fallback to `windows` therefore lacked the explicit service flag required for reliable interactive-window enumeration. This is a concrete configuration gap relevant to foreground-window-unavailable / false-negative foreground detection; it is not yet proven to be the sole cause of the user's earlier device failures.
- `SingleStepAgentCoordinator`, `CaptureServiceAgentObservationSource`, and `AgentRuntimeStateMachine` exist as isolated abstractions. The inspected `MainActivity` and `CaptureService` do not construct or invoke the coordinator/runtime state machine. Consequently, there is still no demonstrated production end-to-end cloud-decision-to-gesture runtime. Treat this as a major integration gap, not as a working automation feature.
- `CaptureService` currently publishes only image + HUD fields; logs explicitly show `shop=0 board=0`. Board CV output is diagnostic-only; shop/board evidence adapters require calibration/evidence that is not yet produced by the live capture path.
- The user-facing MainActivity copy still says the coach only reads the screen and does not click the game. This is stale relative to the user's current full-automation goal and should be corrected only as part of a verified product capability change, not as a claim that automation already works.

### Implemented source change
- Commit `bf7b0b4a95e0af8e49c97223852fa95f2dc35aa5` adds `android:accessibilityFlags="flagRetrieveInteractiveWindows"` to `app/src/main/res/xml/chesscoach_accessibility_service.xml`.
- Purpose: explicitly enable the interactive application-window list used as the fallback when `rootInActiveWindow` is null. This preserves the strict package allowlist and fail-closed foreground gate; it does not weaken action safety.
- This is a targeted platform-configuration fix, not a verified device fix. Android service reconnection / re-enabling may be needed for the updated XML metadata to take effect after installing the next build.
- No other Android source behavior was changed in this continuation.

### Verification state
- The source change has been committed remotely. CI for this new source commit is pending at the time of this log entry.
- No emulator or physical-device test was run in this session. Do not claim foreground detection is fixed until the next device log shows `frame_published` while `com.tencent.jkchess` is foreground, and rejection reasons are no longer dominated by unavailable/incorrect foreground status.- Existing HUD and frame-bridge unit tests remain the baseline; no new test currently exercises Android AccessibilityService window enumeration because it requires platform/service integration.

### Next engineering actions
1. Check CI for `bf7b0b4a95e0af8e49c97223852fa95f2dc35aa5`; fix any failures before treating the change as buildable.
2. Inspect exact Android accessibility service flags and lifecycle behavior; verify on-device foreground status after install/re-enable, using only allowlisted reason codes.
3. Wire a single owner for the agent runtime and coordinator into the capture lifecycle, with explicit cancellation/reset on pause, projection loss, app backgrounding, network loss, and service destruction. Do not enable any gesture until all state, calibration, and post-action verification gates are connected.
4. Build a small high-resolution labeled frame set from the hosted match recording and benchmark HUD/board/shop recognition separately; keep uncertain fields unknown.
5. Update the stale MainActivity capability copy only when the corresponding behavior exists and is verified.


### CI handoff after foreground-window change
- The source commit `bf7b0b4a95e0af8e49c97223852fa95f2dc35aa5` did start workflow run `52478990989` (#573), but that run was cancelled by the subsequent WORKLOG-only handoff commit because the workflow uses branch-level `cancel-in-progress: true`.
- The earlier run #572 was for the prior documentation HEAD and its Gradle build step was also cancelled by the newer branch push. The latest HEAD therefore still requires a clean full CI run.
- This WORKLOG-only follow-up is intended to trigger a fresh CI run against the current branch HEAD containing both the XML source change and its documentation. Verify that run to completion before distributing an APK.


## Engineering acceleration — 2026-12-29 (foreground-first capture gating)

### Change
- Commit: `6339a9c1ad37b0f5bc6e61b512bb8a65b0b45d6a`.
- Updated `app/src/main/java/com/chesscoach/CaptureService.kt` to check the privacy-safe foreground status immediately after the captured bitmap is created and before allocating BoardCV pixel buffers or invoking PP-OCRv6 / ML Kit.
- If the official `com.tencent.jkchess` app is not confirmed foreground, the service clears the latest agent frame, records the existing allowlisted rejection code, emits a compact `OBSERVATION_SKIPPED` diagnostic, and exits the frame coroutine. The existing `finally` block still recycles bitmaps and clears `ocrBusy`.
- The original foreground check immediately before agent-frame publication remains in place as a second gate. This protects against focus changing while OCR is running.
- Expected benefit: avoid expensive OCR/CV work on launcher, lobby outside the target app, permission UI, and other foreground apps; reduce CPU/memory pressure while preserving fail-closed publication safety.
- This is an efficiency and safety-boundary improvement, not a fix proven on the user's device. If the accessibility foreground resolver reports unavailable while the game is actually foreground, OCR will now be skipped earlier; the new `flagRetrieveInteractiveWindows` change must therefore be verified first on device.

### CI / verification
- Previous run #575 was for HEAD `4094e7dd8a9d29660b5969a680ff9273ba9891f5`; it must not be used to claim the new source change passed.
- New source HEAD is `6339a9c1ad37b0f5bc6e61b512bb8a65b0b45d6a`. A clean CI run for this exact commit is required. No physical-device validation has been performed.
- No gesture, shop purchase, drag, or cloud-decision path was enabled or changed.

### Remaining blockers (unchanged)
- Runtime state machine / single-step coordinator / capture observation source remain unconnected to the Android service lifecycle.
- No production cloud endpoint/session configuration is present.
- Live capture still emits image + conservative HUD only; shop/board evidence remains empty without verified device calibration and recognition.
- No successful real-device JCC CN observation or post-action verification has been demonstrated.


## Engineering acceleration — 2026-12-29 (OCR confidence provenance)

### Change
- Parser commit: `dbb2151db504725d6a7ccec4d3e3a6225ccbe601`.
- Test commit: `d63dffa3d298f7edc52593c17424db180b8b3a2f`.
- Fixed `HudObservationParser.parseStage`: it previously accepted OCR lines above the 0.85 threshold but then assigned every accepted stage a hard-coded confidence of 0.92. This overstated weaker OCR results and broke confidence provenance.
- Stage observations now preserve the exact OCR engine confidence. Non-finite confidence values are rejected, and values must remain in the valid 0.85..1.0 range.
- Added unit tests for exact confidence preservation (0.87 remains 0.87) and NaN rejection.
- This is a safety/decision-quality correction: downstream gates now receive the actual OCR confidence rather than an inflated value.

### Verification
- Source and tests are committed. Await CI on the latest branch HEAD; no local Android build or device validation is claimed.
- This change does not enable automated gestures or establish that the cloud runtime is connected.


## Engineering acceleration — 2026-12-29 (reject invalid numeric OCR confidence)

- Parser commit: `151892959730889607278f7c6bb451430604ec73`.
- Test commit: `3ce779bdaf28f3e9557c9e4a004ed421a830ced7`.
- Extended the HUD confidence-provenance correction to labelled numeric fields (gold, HP, level, XP). The old check used only `confidence < 0.85`; IEEE NaN comparisons make that condition false, so a NaN confidence could slip through and be attached to a recognized value.
- Numeric HUD parsing now requires a finite confidence in `0.85..1.0`. Added tests proving NaN and positive infinity are rejected.
- This is a fail-closed input-validation correction; it does not claim improved OCR accuracy or real-device validation. Await a CI run for the final branch HEAD.


## Engineering continuation — 2026-12-29 (atomic pause/publication safety)

- Commit: `f5a9298e3667b9b363193a811feaa81effe50f0f`.
- Audit found a race in `CaptureService.processImage`: an OCR coroutine could start while recognition was enabled, the user could pause recognition (clearing `LatestAgentFrameStore`), and the already-running coroutine could then publish its completed frame after the pause. That could leave a fresh-looking observation available even though the user had explicitly paused capture.
- Added one publication lock shared by the final frame publication gate, `setRecognitionEnabled(false)`, and `releaseCapture`. Publication now rechecks recognition intent and official-game foreground status inside the lock. A frame from an OCR pass that overlaps pause/revocation/teardown cannot be published after the pause operation completes.
- Pausing recognition and releasing capture now also close the AccessibilityService automation gate. This is defense in depth; gesture automation remains opt-in and is not wired to the agent coordinator.
- The memory-pressure/OOM path now uses the same pause routine, ensuring it clears the latest frame and closes the gesture gate rather than only changing the boolean/preference.
- Scope is deliberately limited to lifecycle safety. No cloud decision, calibration, shop purchase, or automated gesture path was enabled.
- Verification: source change committed; CI for this exact commit is pending. No emulator or physical-device validation is claimed.
- Next: verify CI; add/execute a deterministic test for the pause/publication race if the publication gate is extracted into a pure testable component; then proceed with an explicit runtime owner only after cloud endpoint/session configuration and verified device calibration are available.


## Engineering checkpoint — 2026-12-29 (CI #585 and gesture lifecycle audit)

- Verified latest HEAD `11a48bf4d3a80c98be3e902576d68295c1f4abb1` with successful GitHub Actions run #585 (attempt 2): workflow freshness check, visual asset Python tests, cloud-agent gateway Python tests, PP-OCRv6 model download/checksum, Gradle `testDebugUnitTest`, and `assembleDebug` all passed.
- Uploaded artifact: `ChessCoach-debug`, 52,564,428 bytes, SHA-256 `b1bc257a7f97cbdf7723d362818408a7a61c17b1127d6898c537ddd121e4d022`. Artifact ID `18129340234`. This artifact corresponds exactly to HEAD above.
- Audited `ChessCoachAccessibilityService.dispatchNormalized` and `CalibratedShopGestureExecutor`. The service checks the automation gate before dispatch, and the shop executor checks automation + official-game foreground + frame freshness before requesting a tap. Android's completion callback only confirms gesture completion, not that the game accepted the purchase.
- Newly explicit safety limitation: once `dispatchGesture` has actually been submitted to Android, a subsequent pause closes future dispatches but does not currently provide a proven cancellation mechanism for that already-submitted gesture. Do not claim pause can retract an in-flight gesture. Before enabling automation, define and test the in-flight action policy and verify Android cancellation semantics on device; ambiguous action outcomes must remain no-retry.
- Runtime remains unconnected: `SingleStepAgentCoordinator`, `CaptureServiceAgentObservationSource`, and the Android capture/gesture adapters are not yet owned by a production service lifecycle. No production cloud endpoint/session configuration or device-verified shop/board calibration is present. Current capture output remains image + conservative HUD, with shop=0 and board=0.
- No automatic action was enabled by this audit. The APK is a CI-verified debug build only; no real-device test is claimed.
- Next engineering priorities: (1) add a deterministic, concurrency-safe publication-gate test covering pause vs late OCR completion; (2) define an explicit cancellation/unknown-outcome contract for in-flight gestures; (3) build a dry-run runtime owner that consumes fresh observations and cloud decisions without dispatching gestures; (4) complete endpoint deployment and device calibration before any live action.


## Engineering checkpoint — 2026-12-29 (frame publication gate)

- CI #586 completed successfully for parent HEAD `2f09b7f3cb6c1a806b9df73501465091042ee174`; uploaded `ChessCoach-debug` artifact ID `18128177913`, 52,564,426 bytes, artifact digest `sha256:5b1d6ef15565ed45493725df0b860e689c8ad452ce05c4a6be1a3e360f7225f5`.
- Extracted the pause/publication monitor into Android-independent `AgentFramePublicationGate<T>`. The gate serializes enable/disable state, foreground validation, publication, automation revocation, and frame clearing under one monitor. `CaptureService` now delegates those transitions to this component.
- Added JVM tests for late OCR completion after pause, foreground loss, and a latch-controlled concurrent publication-vs-pause ordering. The concurrency test uses latches rather than sleeps and verifies pause returns only after the in-flight publication has been cleared.
- These tests are authored but await CI execution; no passing result is claimed yet. The Android runtime remains dry-run/unwired for cloud decisions, and no gesture automation is enabled.
- Next: verify CI for this atomic source/test/worklog commit; then specify the in-flight gesture unknown-outcome contract and wire a decision-only runtime owner without gesture dispatch.


## Engineering checkpoint — 2026-12-29 (publication rejection-reason fidelity)

- Verified CI #587 for HEAD `a5c5911205bacbe3534dd38bc5ec537b38107574` completed successfully. Run: https://github.com/luozhiwei333/ChessCoachAndroid/actions/runs/52483736856
- Verified `ChessCoach-debug` artifact ID `18129556327`, 52,567,387 bytes, SHA-256 `8cfce36fb01e49dd2277ad14a3de4f12c4219409733a412683fde74638f0165a`; artifact is tied to the exact HEAD above.
- Follow-up source audit found a rejection-reason regression introduced during gate extraction: when the HUD did not resemble a game screen and frame encoding returned null, the gate always returned the generic `agent_frame_encoder_rejected`, masking the more specific `hud_not_likely_game_screen` reason.
- Updated `AgentFramePublicationGate.publish` to accept a lazy `nullFrameReason` callback evaluated under the publication lock. `CaptureService` now supplies the HUD-sensitive reason there, preserving the original diagnostic distinction while keeping pause and foreground rejection precedence.
- Added JVM tests for both null-frame reasons. Existing pause, foreground-loss, and concurrent pause/publication tests now use the expanded API.
- This patch is committed below the prior verified HEAD; CI for the new HEAD must pass before treating it as a verified build. No physical-device validation is claimed. Cloud decision runtime, shop/board recognition, calibration, and live gestures remain unconnected/disabled.


## 2026-12-29 — Android 游戏数据读取实验探针

- CI #588 succeeded for HEAD `d52ed7b828aa6c0513dc1f1e54bf89c7cc12c382`; artifact `ChessCoach-debug` exists (52,567,793 bytes; SHA-256 `d8b5b355ea55130977b103618813aa8a05e4dc3bb94a8481efcefa0ef3d696e1`).
- Added local-only accessibility probing: metadata-only by default, explicit opt-in for visible text, bounded to 240 nodes, basic privacy filtering, no screenshots/private files/process memory/network upload.
- Wired the existing accessibility service to capture only after user start and only when the active root is the target game package.
- Added start/stop controls and a JSON report share action with device/app/game versions, service/foreground status, and latest accessibility snapshot.
- This tests only what Android exposes; canvas-based game content may not appear. Real-device validation remains required. Avoid text mode on chat/friends/profile screens.
- Status: implementation committed; CI pending; no real-device result yet.


## 2026-12-29 — In-app permissions and floating probe controls
- Added Android package-visibility declaration for the official JCC CN package so PackageManager game-install/version checks can work on Android 11+.
- Added in-app entry points for overlay authorization, Accessibility Settings, optional user-selected SAF folder access, and the existing MediaProjection consent flow. Returning to the activity refreshes the displayed overlay/accessibility connection state.
- Added a separate metadata-only game accessibility probe toggle to the existing in-game floating assistant. The user can now start/pause structure capture without leaving the game; it remains independent of screen-recognition toggle.
- SAF authorization is limited to the folder explicitly selected by the user. No broad storage permission or private game-process memory access is claimed.
- Android still requires system confirmation for overlay, accessibility, and MediaProjection; the app cannot replace those OS consent surfaces with an in-app switch.
- Verification pending: CI build and unit tests for this exact commit; no device validation yet.


## Engineering continuation — 2026-12-29 (probe session telemetry and active polling)

- Reworked the accessibility probe report to preserve the actual capture session rather than treating export-time foreground/probe flags as evidence about the earlier in-game session.
- Schema v2 records probe start/stop/duration, accessibility event count, event-capture successes, periodic foreground-poll attempts/successes, maximum node count, last successful capture time/source, and the last bounded failure reason. The last valid snapshot is retained when the user pauses and later switches back to the coach app.
- Added an 800 ms active-window polling fallback while the probe is enabled. It first checks `rootInActiveWindow`, then checks visible application windows for the allowlisted official JCC package. Existing package allowlist and metadata-only default remain in force.
- Event-triggered and polled captures are distinguished in each snapshot. No screenshot, private app file, process memory, or network upload is introduced.
- Verification pending for this exact commit: run Android unit tests and assembleDebug; no physical-device validation is claimed. A zero-node/SurfaceView-only result will be treated as evidence that accessibility exposes little game UI, and the next step will prioritize the existing MediaProjection/OCR path rather than repeat the same probe.


## Engineering continuation — 2026-12-29 (probe polling lifecycle and build 0.4.1)

- Source commits: `a3ff8ebdf288ad70fa3f98878f414e8b1b3728a5`, `a64986f12967be2df709b6d0fd12e7d110cf13c3`, and final versioned source commit `311fbb84774f6a5cc9004099b390a2575df6dada`.
- Added an explicit polling lifecycle: periodic active-window polling is scheduled only while the user-started probe is enabled, and is cancelled on pause. This avoids polling continuously in the background and ensures a probe started from the floating panel begins its own polling loop.
- Bumped Android app version to 0.4.1 / versionCode 5 so it upgrades over the user's installed 0.4.0 / versionCode 4.
- CI run #593 (run ID 52491156068) checked out the exact source HEAD but failed at the repository's WORKLOG freshness guard before JDK/Gradle setup. The guard reported the three source paths because the version/polling lifecycle follow-up commits landed after the preceding log update. This is a documentation-order failure, not yet a compile/test result.
- This WORKLOG-only handoff records the final source HEAD and CI failure. A new CI run must execute the actual unit tests and APK build. No APK is available yet; no physical-device validation is claimed.
- Next: verify the fresh CI run to completion; if compilation or tests fail, fix and rerun before sharing an APK. Then run the 0.4.1 build on the user's vivo Android 16 device and inspect schema-v2 probe-session telemetry.


## Engineering continuation — 2026-12-29 (MediaProjection ingress diagnostics, build 0.4.2)

- Added bounded, local-only MediaProjection/ImageReader ingress counters: acquired frames, acquisition failures, frames discarded while recognition is paused, portrait frames, landscape-eligible frames, OCR scheduling/skips, bitmap conversion failures, last frame timestamp/age, and last frame dimensions.
- Metrics are emitted periodically (at most once every 15 seconds while frames arrive), on user pause, and during capture teardown. No screenshot pixels, OCR text, or account data are added to this telemetry.
- Added JVM tests for counter separation, last-frame freshness, dimensions, and empty-session behavior.
- Bumped app version to 0.4.2 / versionCode 6 so it upgrades the installed 0.4.1 build.
- CI/test/APK status: pending for this exact commit. No physical-device validation is claimed. The user can continue using 0.4.1 until a 0.4.2 artifact is verified.
- Next: run the complete CI pipeline; fix any failures; then use the metrics to distinguish projection/reader delivery failure from pause/orientation/OCR scheduling problems on the vivo Android 16 device.


## Project cycle checkpoint — 2026-12-29 (0.4.1 device probe result and 0.4.2 CI handoff)

### Repository / HEAD audit
- Audited remote branch `ppocrv6-android-experiment`: HEAD is `c53a1663dd231d2f23a335b93cfae546b0f9f7b3` (`Add MediaProjection capture ingress diagnostics`), parent `4d5d97f31e56381349527f170ffb3429eddf1462`. The branch has no later source commit beyond this HEAD at the time of this checkpoint.
- The 0.4.2 source changes and version bump were already present in the prior WORKLOG entry; this checkpoint closes the previously pending CI/APK status and records the real-device probe outcome that had not yet been written down.

### Real-device accessibility probe result (user-provided report)
- Device: vivo V2217A, Android 16; coach app 0.4.1 / versionCode 5; official JCC CN 1.15.36 / versionCode 1198.
- Probe session lasted 111,842 ms. AccessibilityService was connected. Foreground polling succeeded 139/139 times; accessibility events and event-triggered captures were both 0.
- Maximum visible node count was 2: a full-screen `android.widget.FrameLayout` containing `android.view.SurfaceView`. The snapshot was not truncated. Export occurred after leaving the game, so `targetGameForegroundAtExport=false` is expected and does not invalidate the in-game session.
- Conclusion / design decision: Android accessibility exposes only the game surface container on this device and does not expose usable shop, board, champion, gold, or augment content. Do not repeat the same accessibility-tree probe. Continue with user-authorized MediaProjection frames + CV/OCR; keep the accessibility service for foreground/package gating and explicitly exposed controls only.
- The report contains no evidence of private game data access; no such access is part of the design.

### 0.4.2 CI and artifact verification
- CI run #595: https://github.com/luozhiwei333/ChessCoachAndroid/actions/runs/52493836891
- The run completed with conclusion `success` for the exact HEAD above. Work-log freshness guard, Python visual-asset tests, cloud-agent gateway tests, PP-OCRv6 model download/checksum verification, Gradle `testDebugUnitTest assembleDebug`, and APK upload all succeeded.
- Clarification: the workflow's step is named “Build Debug APK”, but its command explicitly runs both `gradle testDebugUnitTest assembleDebug`; therefore the Android JVM unit-test task, including `CapturePipelineMetricsTest`, was part of this successful run.
- Uploaded artifact: `ChessCoach-debug`, artifact ID `18134075410`, size 52,579,882 bytes, SHA-256 `6a91dbb6f80e1430141136c9f9f612f2e1858c66ac62ba034fff569b7e6f6f40`. Artifact is unexpired at checkpoint time and expires 2027-03-29T09:44:02Z.
- Version: 0.4.2 / versionCode 6. It is eligible to upgrade 0.4.1; no uninstall is required. CI success proves build/tests, not physical-device behavior. No vivo MediaProjection run for 0.4.2 has yet been observed.

### Audit findings / known limitations
- The ingress counters count successfully acquired Image objects, but do not separately count ImageReader callbacks or the case where `acquireLatestImage()` returns null without throwing. A quiet/empty pipeline can therefore still be ambiguous between no callback and null acquisition. Consider adding `callbackCount` and `emptyAcquisitions` if the first 0.4.2 device report needs that distinction.
- OCR telemetry currently records scheduling/skips and bitmap conversion failures, not OCR completion/success/failure latency. Add those only if the first device metrics show the present counters are insufficient.
- The 0.4.2 metrics are local log counters only; they do not establish OCR correctness or recognition quality. No game screenshots or OCR text are added to this telemetry.
- Accessibility result confirms a SurfaceView-only UI tree, but does not prove MediaProjection frame delivery. Real-device projection validation remains the immediate gate.
- The existing strategy/runtime/gesture boundaries remain unchanged: cloud decision runtime is not demonstrated as connected to the live Android lifecycle; shop/board visual recognition is not yet calibrated on the user's device; no live automatic purchase/drag/gesture flow is enabled or verified. Do not present the APK as an autonomous full-game player.

### Next work, in order
1. User upgrades to 0.4.2 and runs the previously agreed short real-match test: authorize/start capture, enter a real match, enable recognition from the floating assistant, continue through the first augment selection, pause recognition, then export the diagnostic log from the coach app.
2. Inspect `CAPTURE_PIPELINE_METRICS` and existing OCR/agent diagnostics to determine whether frames arrive, are landscape-eligible, and reach OCR scheduling; use evidence to isolate projection, ImageReader, orientation, bitmap, or OCR issues.
3. If the report shows no callbacks or null acquisitions cannot be distinguished, add callback/empty-acquisition counters with tests and update WORKLOG in the same source commit.
4. After capture is proven on-device, benchmark high-resolution labeled frames from the already-hosted match recording and separately validate HUD, shop five-slot, board-unit, equipment, and augment recognition. Keep uncertain fields unknown.
5. Only after observation, state freshness, calibration, cloud session, action gates, and post-action verification are connected and tested should any automation capability be considered. No gesture enablement is authorized by this checkpoint.

### Handoff integrity
- This checkpoint is a WORKLOG-only commit based on the verified 0.4.2 source HEAD. It records the current test/artifact state and the next exact user-device test. It does not modify application behavior.

## Engineering continuation — 2026-12-29 (ImageReader callback/empty-acquisition observability, build 0.4.3)

- CI #596 completed successfully for documentation checkpoint HEAD `c446544c9918557601bd696074adbd6265d25716`: WORKLOG freshness, Python visual-asset tests, cloud-agent gateway tests, PP-OCRv6 model verification, Gradle `testDebugUnitTest assembleDebug`, and artifact upload all passed.
- CI #596 artifact: `ChessCoach-debug`, artifact ID `18132723354`, 52,579,882 bytes, digest `sha256:828c5f7a08d9ad9a12006394d8c436388dfae29955f0f64b95dc5ea04bb0bc0a`; expires 2027-03-29.
- Follow-up source audit confirmed a diagnostic blind spot: the listener did not count callback invocations, and a null return from `acquireLatestImage()` was indistinguishable from a callback that threw only by inference. This matters when diagnosing projection delivery on the vivo device.
- Added `imageCallbacks` and `emptyAcquisitions` counters. Exceptions remain counted separately as `acquireFailures`. Metrics logging now runs after every ImageReader callback, including callbacks with no Image, so a no-frame pipeline can still emit periodic counters and be distinguished from zero callbacks.
- Expanded `CapturePipelineMetricsTest` to verify callbacks, empty acquisitions, and thrown acquisition failures remain distinct, while retaining ingress/drop/freshness tests.
- Bumped app version to 0.4.3 / versionCode 7. This can upgrade 0.4.1 or 0.4.2 without uninstalling.
- Verification: CI #597 completed successfully for source HEAD `1cdb2a6e86c14df2356eb338edc4c252110a930c`. All workflow steps passed, including Python visual-asset tests, cloud-agent gateway tests, PP-OCRv6 model download/checksum validation, and Gradle `testDebugUnitTest assembleDebug` (therefore the new `CapturePipelineMetricsTest` ran as part of the Android JVM test task). APK upload also passed.
- CI #597: https://github.com/luozhiwei333/ChessCoachAndroid/actions/runs/52494730754
- Verified artifact: `ChessCoach-debug`, artifact ID `18133546849`, 52,580,030 bytes, SHA-256 `d9490c59251f42200769158ab965b15a9f4c68b84c90f329ffb9015d5ccb0c07`, expires 2027-03-29T09:49:34Z.- No physical-device validation is claimed. 0.4.3 is now the device-test candidate; 0.4.2 remains an older verified build.
- Next: user installs 0.4.3 as an in-place upgrade, performs the short authorized real-match capture test, pauses, exports diagnostics, and shares the report. Inspect `callbacks`, `emptyAcquisitions`, `received`, `landscapeEligible`, `ocrScheduled`, and OCR/agent journal events. Do not repeat the accessibility-tree probe.
- Known limitations remain: no OCR completion/quality counters yet; no real-device frame delivery proof; shop/board/equipment/augment recognition is not device-calibrated; cloud decision runtime is not connected to the live capture lifecycle; automatic gesture execution remains disabled/unverified.


## CI handoff closure — 2026-12-29 (0.4.3 build verified)

- Closed the pending CI status above after rechecking workflow run #597 against exact source HEAD `1cdb2a6e86c14df2356eb338edc4c252110a930c`.
- Workflow conclusion: `success`; every step completed successfully. The Android Gradle step explicitly runs `gradle testDebugUnitTest assembleDebug`, so Android JVM tests were executed, not merely compilation.
- Artifact details recorded above are from the GitHub Actions artifact API. The artifact is available from the run page; do not treat this as a device test.
- Current next action is a real-device MediaProjection test on the user's vivo V2217A. Keep the 0.4.3 build as a candidate only; do not claim successful frame delivery until its exported diagnostics prove it.

## OCR outcome telemetry — 2026-12-29 (follow-up to 0.4.3)

- Source audit found that capture counters could prove a frame reached OCR scheduling but could not show whether OCR actually started, completed, failed, or how long the pass took. Existing `PADDLE_META` / `MLKIT_META` lines expose engine-specific detail but are not summarized with the capture ingress counters.
- Added local counters `ocrStarted`, `ocrSucceeded`, `ocrFailed`, `ocrLastMs`, and average successful OCR duration `ocrAvgMs`. They contain no OCR text, screenshots, or user/account data.
- OCR duration covers the selected OCR + parsing/observation publication handling from OCR start until `handleOcrResult` returns. Exceptions, OOM, and cancellation before successful completion are counted as failed/aborted processing by the finalizer; a pre-OCR foreground rejection is not counted as an OCR attempt.
- Added JVM tests for separate success/failure counters and duration aggregation.
- The OCR telemetry is packaged as 0.4.4 / versionCode 8 so it can upgrade an installed 0.4.3 without uninstalling. The ImageReader callback/empty-acquisition counters from the verified 0.4.3 source are retained in the combined candidate. CI status pending at commit time.


## Source-tree integrity correction — 2026-12-29

- A follow-up audit of the WORKLOG-only checkpoint commit detected that its tree had been assembled from an older base tree. Although the 0.4.3 CI run passed for commit `1cdb2a6e86c14df2356eb338edc4c252110a930c`, the later documentation commit inadvertently restored the old `app/build.gradle.kts` version values (0.4.2 / versionCode 6) and removed the ImageReader callback/empty-acquisition instrumentation from `CaptureService.kt`.
- This was caught before presenting a new APK for installation. Do not use any artifact built from the intermediate HEADs `41a3fa3` or `18616d5` as the device-test candidate.
- Corrective source commit restores `CaptureService.kt` from verified 0.4.3 source commit `1cdb2a6`, layers OCR completion/failure/duration counters on top, retains the combined callback/empty-acquisition + OCR metrics model and tests, and sets the app version to 0.4.4 / versionCode 8.
- Corrective commit is based on current remote HEAD and its full file tree; CI must verify this exact commit before any install instruction. This note supersedes any claim that the 0.4.4 candidate was already build-ready.


## 0.4.5 — remove AccessibilityService as a local OCR prerequisite (2026-12-29)

- User's vivo V2217A 0.4.4 device log proves MediaProjection is healthy: 19,025 frames received, 0 acquire failures, 6,949 landscape-eligible frames, and PP-OCRv6 initialized successfully (412 ms).
- The same run scheduled OCR 51 times but started it 0 times. Source inspection located the blocker: `CaptureService.processImage()` returned before OCR whenever `ChessCoachAccessibilityService.foregroundStatusCode()` was not `target_game_foreground`; this incorrectly made optional AccessibilityService connection a hard prerequisite.
- Added `RecognitionForegroundPolicy`: user-started local OCR is allowed when foreground status is unknown/disconnected, while a positively identified different foreground app still blocks OCR.
- Kept the separate `AgentFramePublicationGate` fail-closed: cloud frame publication still requires verified target-game foreground. Thus allowing local OCR does not silently authorize cloud publication from an unknown app.
- Added JVM policy tests for target game, known other app, disconnected service, and unavailable foreground window.
- Bumped candidate to 0.4.5 / versionCode 9. CI and physical-device validation are pending. Do not ask the user to install until the exact HEAD passes CI.
- Known limitation: with AccessibilityService disconnected, local OCR may inspect landscape content while the user has left the game but has not paused recognition. The explicit manual recognition switch is the consent boundary; the UI should continue to tell users to pause when leaving the match. Cloud publication remains blocked without foreground verification.

## Engineering checkpoint — 2026-12-29 (persistent CI signing for 0.4.5)

- Starting source HEAD: `dd7ccc622bd8943b1c658efad5b56c9d7ea3b4de`.
- Updated `app/build.gradle.kts` to use a persistent CI debug signing configuration sourced only from environment variables. CI builds now fail configuration if the keystore path, store password, alias, or key password is missing; local non-CI debug builds retain the normal Android debug signing behavior.
- Updated `.github/workflows/android.yml` to require the three repository secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, and `ANDROID_KEY_ALIAS`; decode the keystore into the runner's temporary directory with restrictive file permissions; and pass signing values to Gradle through the runner environment. Secret values are not echoed.
- Added a post-build gate that verifies the APK certificate SHA-256 fingerprint against the expected dedicated test certificate and checks package `com.chesscoach`, versionName `0.4.5`, and versionCode `9` before artifact upload.
- Fixed test certificate fingerprint recorded for verification: `09:37:CE:02:88:D2:8F:5E:AF:A8:10:39:0B:25:48:C6:F7:8D:79:68:51:BA:8A:12:C7:9B:7D:26:98:5D:F1:A5`. No keystore bytes or passwords are stored in the repository.
- User confirmed that all three GitHub repository secrets have been added. The GitHub read connection cannot inspect secret values; the CI validation step is the authoritative check and will fail closed if a secret is absent or malformed.
- Source/config commits: Gradle `6650c3919f4db87dae42eb9dfcab734b6317663b`; workflow `91646eba566fe40256e19c28e7f594711507693c`.
- CI and APK status: pending. Do not ask the user to uninstall 0.4.4 or install a new APK until the build, artifact, certificate fingerprint, and app identity checks all pass.
- Next: confirm the final WORKLOG checkpoint commit and branch HEAD, then inspect the resulting Android workflow through completion. If secrets or signing verification fail, correct the configuration without exposing secret values.


## CI correction — 2026-12-29 (0.4.5 signing verification parser)

- Checked workflow run #604 (run ID 52501060269) for HEAD `95ad8427680469bd5ae07a0f5754367c6b5fb72a`: work-log freshness, Python tests, cloud gateway tests, PP-OCRv6 model checks, persistent keystore setup, Gradle unit tests, and APK assembly all passed.
- The final verification step failed because the awk parser split apksigner's output at the first colon. Actual output prefixes the digest with `V2 Signer: certificate SHA-256 digest:`, so the parser captured the label rather than the hexadecimal digest. The printed APK digest itself exactly matched the expected fixed certificate fingerprint `0937ce0288d28f5eafa810390b2548c6f78d796851ba8a12c79b7d26985df1a5`.
- Corrected the parser to strip the full prefix and retain the digest. This is a CI verification-script correction; app source and signing secrets are unchanged.
- Workflow correction commit: `f60b39ef2e8ae71593cbdc78f54b1bb2a0b5d782`.
- Follow-up WORKLOG checkpoint and CI run are required. No artifact was uploaded by run #604 because the verification gate failed. Do not install or uninstall anything until the next run passes and the artifact is independently checked.


## Engineering continuation — 2026-12-29 (0.4.6 overlay/lifecycle hardening)

- Starting audited branch HEAD: `7e83e2c636427eb9b2f2594243d3bc97e18ba544`; prior exact-head CI #606 completed successfully and produced the fixed-signing 0.4.5 artifact. This is the installed device-test baseline.
- User-reported 0.4.5 behavior: app exited after switching away from the game via a payment-app notification; reopening the assistant resulted in two floating windows, one stuck; legacy text prompts remained visible despite no useful action. No Android crash stack trace was supplied, so the crash root cause is **not established**.
- Implemented 0.4.6 / versionCode 10 changes:
  - `CaptureService` ignores a null-intent system service recreation when no valid MediaProjection authorization payload exists, stopping that unusable service instance rather than continuing with partial state.
  - A duplicate capture-start request is ignored while an existing projection and virtual display are active.
  - Overlay render requests are serialized through a main-thread pending guard to prevent overlapping view creation/update work.
  - Overlay cleanup preserves references whenever a view remains attached after a failed removal; detached views have references cleared. This reduces the risk of orphaned windows becoming impossible to manage.
  - Removed legacy in-game advice text and the in-overlay structure-probe control. The floating surface now presents only recognition running/paused state and the separate recognition/minimize controls.
  - Main screen wording now reflects automation-first development and explicitly states that cloud decisions, execution, and post-action verification are still under development; no automatic action capability is claimed.
  - Removed the obsolete overlay font-size setting from the visible settings screen; transparency remains.
- Commits:
  - `1d01d15f056c8b6d694ac73b4aa9e96657009a1b` — overlay render serialization, status-only overlay, legacy prompt/probe removal.
  - `bac627527e47b00955aec58ae30d15bfc77ba175` — automation-first main screen copy and obsolete text-size control removal.
  - `2a46f08ecfc6daa88999a2a2e76d625543f78dec` — version 0.4.6 / versionCode 10.
  - `42f4fafb2bda936b5ce4c0675bcf2d16ded1c56a` — duplicate projection-start guard and safer overlay reference cleanup.
  - `15705730c459fd277d18aa35987579b5f20b52a7` — remaining legacy coach branding removed.
- CI/APK status at this checkpoint: **pending** for the final WORKLOG checkpoint commit. No 0.4.6 artifact is confirmed yet. Do not ask the user to install until CI, unit tests, signing fingerprint, package identity, and artifact upload all pass.
- Real-device status: the 0.4.5 user report is recorded as observed evidence. The 0.4.6 lifecycle and overlay changes are not yet device-verified. Switching away to another app is a normal Android lifecycle scenario; a crash stack trace or Android crash log will still be needed if the issue persists.
- Remaining blockers: cloud decision provider and action executor are not yet wired into a verified live loop; no automatic game actions are enabled. The current diagnostic JSONL report records publication-gate rejection events but does not contain OCR counters; the earlier raw runtime log is still needed to prove local OCR outcome.
- Next: verify source diff and final CI run; inspect all build/test/signing steps and confirm the APK artifact. Then guide the user through a short lifecycle/overlay smoke test before any longer game session.


### 0.4.6 CI identity gate correction

- The first source commits triggered intermediate CI runs that correctly failed the work-log freshness guard before the final checkpoint was committed. These are not build/test failures; the guard intentionally requires the latest WORKLOG checkpoint to follow code changes.
- Source version was bumped to 0.4.6 / versionCode 10, so the APK identity assertion in `.github/workflows/android.yml` was updated from 0.4.5 (9) to 0.4.6 (10). Without this correction, a correctly built 0.4.6 APK would fail the old identity gate.
- Workflow correction commit: `b898d57d03bf0f30a92823665d63ae999a8ca6e5`.
- This WORKLOG commit is the final source/config checkpoint for the 0.4.6 build. The exact-head workflow run must still complete successfully before any artifact is distributed.


### 0.4.6 asynchronous teardown race guard

- Follow-up code review identified an additional lifecycle race worth guarding: `MediaProjection.Callback.onStop()` can be delivered asynchronously while service teardown is in progress. Without an explicit destroyed state, a late callback could update status or attempt to render the overlay after `onDestroy()` had begun.
- Added a volatile service-destroyed flag, set it before capture release. Late projection-stop callbacks, overlay rendering, and status updates now return without recreating UI after teardown begins.
- Commit: `d146ca7d7d1a8ea2695baf817a6e9c42b122419c`.
- This is a defensive lifecycle correction based on source-level race analysis; it is not proof of the user's reported crash root cause. Device verification remains required.
- The earlier 0.4.6 CI run for the pre-race-guard checkpoint was still running when this correction was pushed and may be cancelled by workflow concurrency. The final checkpoint build must be checked independently.


## 0.4.6 build verified and 0.4.7 shop-observation refinement — 2026-12-29

- 0.4.6 exact-head CI run #616 / run ID `52504536274` completed successfully. Unit tests, cloud-gateway tests, PP-OCRv6 model verification, Android build, persistent signing-certificate check, package identity check, and artifact upload all passed.
- 0.4.6 artifact: `ChessCoach-debug`, artifact ID `18137462035`, SHA-256 `c00b15534c8e827410c7cf1fbbf8e80d1a16c2a34fb79c6a329dc9642928d855`. This artifact is a lifecycle/overlay hardening build, not an auto-play build.
- Reused the already-uploaded 1.95GB user match recording via its existing contact-sheet artifact; no re-upload from the user was needed. Visual review of the shop-open sample around 15:00 shows the five-card shop row in the upper screen, with champion-name labels approximately around normalized y=0.38. The previous shop diagnostic candidate band ended at y=0.32 and could exclude this elevated shop layout.
- 0.4.7 change: widened only the **diagnostic candidate-search band** upper end from 0.32 to 0.50 and added a regression test for y=0.38 while continuing to reject a middle-screen row at y=0.52. This does not promote any row to verified shop evidence, does not authorize a purchase, and does not assume the old recording proves current device calibration.
- Bumped app version to 0.4.7 / versionCode 11 and updated CI APK identity assertion. Source commits are followed by this WORKLOG checkpoint; final CI must run against the exact resulting HEAD.
- Confirmed integration blockers from source audit:
  - `SingleStepAgentCoordinator` is not instantiated or called by `CaptureService`.
  - `ChessCoachAccessibilityService.setAutomationEnabled(true)` has no call site; gesture dispatch therefore remains closed.
  - Current `AgentFrameEncoder` publishes image + conservative HUD only; shop and board arrays are empty because calibrated shop/board evidence is not passed from capture.
  - `server/app.py` is a prototype only; docs explicitly state no production HTTPS endpoint or credentials are configured. The Android HTTPS provider has no runtime base URL/token wiring.
- Next engineering milestone: integrate real shop-region calibration and frame-bound shop OCR from captured frames, then connect a configured cloud gateway and one-step coordinator behind an explicit user automation-consent control. Do not enable game gestures merely because OCR/recognition is on.


## 0.4.8 device-measured shop calibration and observation wiring — 2026-12-29

- Reused the existing uploaded match recording/contact sheets; the user does not need to upload the 1.95GB recording again.
- Visual review found a shop-open frame with five shop cards displayed across the upper screen. The prior diagnostic candidate band stopped at normalized y=0.32, while the visible shop-name row was approximately y=0.38. 0.4.7 widened only the diagnostic band to 0.50 and added a regression test; that intermediate commit was superseded before an exact-head build.
- 0.4.8 adds a real on-device calibration workflow:
  - While recognition is enabled and the official game is positively confirmed in the foreground, the service keeps a throttled, small in-memory screenshot preview. It does not update this preview from other apps.
  - Main screen adds a shop calibration entry. The user marks the five shop champion-name centers on the latest captured game frame, left to right.
  - A pure factory validates five points, spacing regularity, horizontal alignment, screen orientation, and game version. The profile is persisted locally with a strict JSON codec.
  - On subsequent OCR frames, the service finds S19 CN champion-name candidates, tracks a five-card row across frames, validates it against the user's device/game-build calibration, and passes frame-bound five-slot evidence into `AgentFrameEncoder`.
  - Calibration is invalidated by a game version or aspect-ratio mismatch. No coordinates are guessed from a generic device layout.
  - Tests cover profile round-trip/trust, invalid geometry, and mapping five marked centers back to exactly five slots.
- Version is 0.4.8 / versionCode 12; CI APK identity assertion is updated accordingly.
- Important limits: the shop evidence remains contingent on OCR correctly recognizing all five champion names and the row remaining stable. This change does not yet identify board/bench units, does not provide a cloud endpoint, does not instantiate `SingleStepAgentCoordinator`, and does not enable Accessibility gestures. No purchase or other game action is authorized by this milestone.
- Build status: pending final exact-HEAD CI. Do not distribute or install until all JVM tests, Android build, persistent signing verification, package identity check, and artifact upload pass.
- Next: verify the 0.4.8 exact-head build; then, on device, calibrate the open shop from a fresh screenshot and inspect logs for `SHOP_CALIBRATION_RESULT accepted=true` and `AGENT_FRAME_READY ... shop=5`. Only after this is confirmed should the cloud coordinator integration be enabled.


## 0.4.9 calibration usability and shop-only game-state evidence — 2026-12-29

- 0.4.8 exact-head CI run #636 / run ID `52506060742` completed successfully. All Python tests, cloud gateway tests, PP-OCRv6 model checks, JVM/Android unit tests, APK assembly, fixed signing certificate verification, package identity verification, and artifact upload passed.
- 0.4.8 artifact: `ChessCoach-debug`, artifact ID `18138276747`, size 52,596,990 bytes, archive digest `92c11e1bc5a5a69c2290b27e2720b42afb93f2b585d93be3b261f39b207aa99f`. Downloaded and confirmed ZIP contains `app-debug.apk` (85,791,362 bytes); extracted APK SHA-256 `52c10dcae9e4cb1f93943ac728b23204d3e700d2e047f9970ed97fcce6cdbf53`.
- Follow-up 0.4.9 improvements:
  - Calibration preview now expires after 15 seconds, preventing stale screenshots from being treated as current.
  - Calibration activity is landscape and full-screen, keeping the screenshot large enough for accurate touch marking; top/bottom instruction controls overlay the image without shrinking it into a portrait card.
  - A verified, frame-bound five-slot shop observation can independently establish `IN_GAME` for the cloud frame even if stage/HUD OCR text is missing. The shop evidence still requires a user-marked device calibration, stable five-name OCR row, matching game build/aspect ratio, and the independent target-game foreground publication gate.
  - Added a regression test proving calibrated shop evidence creates exactly five structured shop slots and can confirm the game screen without HUD stage text.
- Bumped version to 0.4.9 / versionCode 13; updated APK identity gate.
- 0.4.9 build status: pending exact-head CI. Do not distribute 0.4.8 or 0.4.9 as an auto-play build. 0.4.8 is only the verified calibration milestone; 0.4.9 adds the usability and screen-state evidence correction.
- Still not implemented: live cloud endpoint/session-token configuration, live `SingleStepAgentCoordinator` wiring, explicit separate automation-consent control, and action execution/verification loop. The accessibility gesture flag intentionally remains disabled until those pieces are wired and gated.
- Next: validate 0.4.9 CI. Once available, ask the user to install it over 0.4.5 (persistent certificate is the same), capture a real shop-open frame, mark the five shop name centers, then inspect whether the service logs `SHOP_CALIBRATION_RESULT accepted=true` and `AGENT_FRAME_READY ... shop=5`. Only then proceed to cloud coordinator integration.


### 0.4.9 exact-head CI and APK verification

- Exact branch HEAD `004892c65c8df20410a046c736f5b116c54e6387` passed CI run #643 / ID `52506853272`.
- All steps passed: work-log freshness, Python asset tests, cloud gateway tests, PP-OCRv6 model verification, persistent signing setup, `testDebugUnitTest assembleDebug`, APK certificate fingerprint check, package identity check, and artifact upload.
- Verified identity: package `com.chesscoach`, version `0.4.9`, versionCode `13`; persistent signing certificate matches the pinned SHA-256 fingerprint.
- Artifact: `ChessCoach-debug`, ID `18137578241`, archive size 52,596,945 bytes, archive digest `5f9164e951bb04996eb8f4df0cb45d7786fbbb66f936de14ec0e4c83a7ff2ac8`. Downloaded archive and confirmed it contains `app-debug.apk` (85,791,362 bytes); extracted APK SHA-256 `e802c75b62ec718429c42c595678d03f2adfaf0ad42111da0740d5feb91a5a34`.
- CI validates the APK build/signature/identity; the new landscape calibration flow and shop OCR promotion still require real-device validation. The app is not yet an end-to-end auto-play product.
- User installation guidance: 0.4.9 uses the same persistent signing certificate as 0.4.5, so it can be installed as an in-place update; do not uninstall the current app.


## 0.4.10 — Android installer version-order compatibility (2026-12-29)

- User reported Android Package Installer rejects the verified 0.4.9 / versionCode 13 APK as an older version than the installed 0.4.5 app. The exact installed package metadata has not yet been independently read from the device, so the discrepancy's root cause remains unconfirmed.
- To preserve the user's existing app data and avoid an uninstall, incremented the app to versionName 0.4.10 / versionCode 14. This is an installer-order compatibility bump only; it does not claim new gameplay automation capability.
- Updated the CI APK identity assertion to require package `com.chesscoach`, versionName `0.4.10`, and versionCode `14`. Persistent test signing remains unchanged.
- Source/config commits: Gradle `ce4bd0f9bfd5c94611b1d0b226befc0643e8d79d`; workflow `0f24749c48d98b344df92d9f2ac2f568b64e1a57`.
- Do not ask the user to uninstall 0.4.5. Do not distribute the new APK until exact-HEAD CI, unit tests, signing fingerprint, package identity, and artifact upload all pass.


## 0.4.11 — in-game shop calibration overlay and tolerant name-row alignment (2026-12-29)

- User's 0.4.10 device test confirmed the calibration Activity opened, but the five selected champion-name centers were rejected repeatedly as not being on one horizontal line. The user also requested that calibration be accessible from the in-game floating assistant without switching away from the game.
- Geometry correction in `ShopRegionCalibrationFactory`:
  - Replaced the strict 0.035 normalized-Y spread gate with a conservative 0.09 maximum spread.
  - Uses the median of five Y coordinates as the row baseline so one imprecise tap cannot pull the center.
  - Computes the vertical slot tolerance from the measured spread plus a small margin, capped at 0.09; horizontal spacing/order validation remains in place.
  - Added regression tests for natural champion-name baseline variation and rejection of marks spanning different rows.
- Added `ShopCalibrationOverlay`, a full-screen `TYPE_APPLICATION_OVERLAY` surface showing the latest fresh game frame. It accepts five left-to-right name-center taps, reset/save/cancel controls, and persists the same device/build-bound calibration profile.
- Added a `商店校准` button to the in-game floating assistant. It requires recognition to be enabled and a fresh retained game frame. The calibration surface is an application overlay over the game rather than an Activity launch; the game Activity remains underneath. The main-screen launch button was removed and replaced with guidance to use the floating control.
- The overlay must be validated on the actual vivo device: confirm it opens above the game without switching foreground apps, that touch coordinates align with the displayed frozen frame, that save persists, and that dismiss/hide/service teardown remove the overlay cleanly. This is not yet device-verified.
- Version bumped to 0.4.11 / versionCode 15; CI APK identity assertion updated. Build, JVM tests, signing, package identity and artifact upload are pending exact-head CI. Do not ask the user to install until the exact-head workflow succeeds.
- No cloud decision loop or automatic game actions are claimed by this change.


## 0.4.11 follow-up — calibrate purchase target centers, not champion-name baselines (2026-12-29)

- User clarified that normal shop purchase taps target the middle of each card; the prior forced name-center instruction was an unnatural workaround for the overly narrow vertical band.
- Updated in-game calibration instructions to mark each card's normal purchase-center area from left to right.
- Expanded the OCR candidate vertical half-band around each marked card center to 0.10–0.14 normalized screen height. The median marked Y remains the baseline; excessive cross-row spread remains rejected. This allows OCR text inside the card to be offset from the user's purchase tap target.
- User also reported transient black rendering in the last two shop slots. This is not yet root-caused. Do not label these slots empty or trust OCR from dark frames. Follow-up engineering should record per-slot frame luminance/contrast and frame freshness, compare repeated consecutive frames, and only accept a slot after stable non-black evidence. This follow-up is not claimed fixed by the present calibration changes.
- The current 0.4.11 CI run for the earlier commit must be superseded by the latest exact-head run after these follow-up commits; install only the artifact from a successful exact-head run.


- Additional source audit found a decisive ROI containment bug in `ShopRegionCalibrationFactory`: the factory expanded the outer ROI above/below the selected slot band, then rejected the profile because it compared the slot band as if it had to be outside that ROI. The predicate was inverted and could reject otherwise valid calibrations. Corrected it to require the outer ROI to contain the complete slot band. The existing positive calibration regression test now exercises this path.


## 0.4.12 — consolidated in-game calibration, slot-rendering guard, and capture regression coverage (2026-12-29)

- Consolidates the user's 0.4.10 field feedback and follow-up requests into one candidate test build. The previous 0.4.11 CI attempt was cancelled by branch concurrency after later source commits; do not distribute that artifact or treat it as validated.
- Calibration UX:
  - The in-game floating assistant opens a full-screen application overlay over the game; the underlying game Activity is not launched or replaced.
  - Calibration taps now represent each card's normal purchase-center area, not a forced champion-name baseline. The factory uses the median Y, tolerates normal per-card vertical variation, and preserves left-to-right spacing/order checks.
  - The image-fit transform is shared by drawing and touch hit-testing. Letterbox taps are rejected rather than silently shifted into the screenshot. Added pure unit tests for center mapping, edges, letterboxing and invalid dimensions.
  - Calibration now requires the official game to be positively foregrounded and a captured frame no older than 5 seconds. The older Activity path is retained only as a fallback and uses the same freshness/visual checks.
  - Saving calibration is blocked when any of the five marked card regions in the frozen screenshot is nearly entirely black; the user is told which slot(s) need a fresh, fully rendered frame.
  - Pausing recognition, hiding the assistant, and service teardown dismiss the calibration overlay to prevent a stale full-screen surface being left behind.
- Shop black-frame protection:
  - Added `ShopSlotVisualQuality`, which samples each calibrated slot's center region from the exact OCR source bitmap. It flags only near-pure black/unrendered regions (conservative threshold) rather than ordinary dark card artwork.
  - Five-slot shop evidence is not published unless all five calibrated slot regions contain visible pixels. Per-slot mean luminance, near-black ratio, sample count, and failure reason are written to diagnostics as `SHOP_SLOT_FRAME_QUALITY`.
  - A dark/unrendered slot is never converted into an empty-slot claim or trusted champion identity. A later fully rendered, stable frame can be evaluated normally.
  - Added tests for last-two-slot blackout, whole-frame blackout, rendered dark artwork, and invalid frame dimensions.
- Freshness policy extracted and tested at the 5-second boundary, including expired/future/invalid timestamps.
- Existing regression coverage remains in place for champion OCR matching, five-row geometry, temporal stability, foreground publication gating, pause/late-publication races, agent-frame encoding and cloud gateway contracts.
- Version bumped to 0.4.12 / versionCode 16; CI APK identity assertion updated. Final exact-HEAD CI must pass the complete Python, cloud, PP-OCRv6 asset, JVM test, Android assemble, persistent signing fingerprint, package identity, and artifact upload steps.
- Device-only validation to batch into one session after CI: app launch/permission state; one floating window and minimize/restore; in-game calibration overlay opens without switching apps; tap normal card centers and save; black last-two-slot frame blocks save/evidence; wait for a fully rendered frame and retry; pause/hide/reopen cleanup; switch to another app and return without crash/duplicate overlay; export one diagnostic report.
- This remains a capture/calibration and diagnostic hardening build. It does not claim a working cloud strategy loop or full automatic gameplay actions.


### 0.4.12 batch-test follow-up — isolate calibration UI from live OCR and harden teardown

- While the full-screen calibration overlay is visible, capture processing now suppresses local OCR, board/shop analysis, cloud-frame publication, and preview replacement. This prevents calibration instructions or the frozen preview from being mistaken for live game content, and prevents the overlay screenshot from contaminating the next calibration preview.
- The suppression flag is set before the overlay is attached (closing the open-time race), cleared on dismissal, and reset on pause/service teardown. The service destruction path now explicitly dismisses the calibration overlay before releasing capture resources.
- The in-game entry additionally requires the official game to be positively foregrounded and the preview to be no older than 5 seconds. The overlay itself rechecks that freshness when obtaining its screenshot.
- Added pure regression coverage for the shared aspect-fit touch transform, letterbox rejection, 5-second monotonic freshness boundaries, per-slot black-frame detection, normal dark artwork, and natural card-center tap variation.
- Batch manual smoke tests still required on the user's vivo device because Android WindowManager, MediaProjection, game rendering, and app-switch lifecycle cannot be proven by JVM tests alone. No claim of device verification is made.


- Final source audit caught a helper-file placement mismatch before distribution: the freshness policy is now colocated with the preview owner in ShopCalibrationActivity.kt, and its boundary test remains in the test source set. The accidental standalone helper addition on the repository's default main branch was reverted; the project work remains isolated to ppocrv6-android-experiment.


- Diagnostic refinement: per-slot pixel quality is now measured whenever a matching calibration profile and aspect ratio are available, even if OCR fails to assemble a stable five-name row. This lets one JSONL report distinguish a genuinely black final-two-card region from an OCR row-stability failure. It remains a diagnostic/rendering gate only; no dark slot is inferred to be an empty shop slot.


## 0.4.13 — persist calibration and per-slot quality outcomes in JSONL (2026-12-29)

- User completed the 0.4.12 calibration flow and provided JSONL diagnostics. The report showed capture/foreground state transitions but did not contain a structured calibration-save event or per-slot black-frame result; the existing `SHOP_SLOT_FRAME_QUALITY` details were written only to the ordinary runtime log, not the exported JSONL journal.
- Added a structured `CAPTURE/SUCCEEDED shop_calibration_saved` event only after the profile has been written to SharedPreferences, and a `CAPTURE/STARTED shop_calibration_opened` event when the in-game overlay is attached.
- Added transition-based structured shop quality diagnostics: `OBSERVATION/SUCCEEDED shop_slots_rendered` or `OBSERVATION/REJECTED shop_slots_<indices>_unrendered`. Events are emitted when the observed quality state changes, avoiding one journal event per OCR frame while preserving which calibrated slots are black/unrendered.
- The full luminance/sample details remain in the ordinary runtime log; the JSONL now records the privacy-minimal outcome and affected slot indices. No screenshots or OCR text are added to diagnostics.
- Bumped app version to 0.4.13 / versionCode 17 and updated the CI package identity assertion. This is a diagnostics-only improvement, not an auto-play milestone. Exact-head CI and APK artifact verification are required before device installation.


## 0.4.14 — shop-analysis rejection telemetry and calibrated gesture-target adapter (2026-12-29)

- Follow-up work runs in parallel with cloud/runtime architecture review. Added transition-based JSONL outcomes explaining why a calibrated shop observation is not promoted: calibration missing, unrendered slot, five-card row not stable, game build missing, validation unavailable/rejected, or accepted. This closes the gap where `frame_published` could appear with `shop=0` but the JSONL could not explain why.
- Reset shop-analysis and slot-quality diagnostic transition state after a new calibration is saved, so the next observation always reports its current result.
- Added `ShopGestureCalibrationAdapter` to derive the five normalized purchase-center targets exclusively from a verified saved `ShopRegionCalibration`. Unverified/malformed profiles fail closed. This is preparatory plumbing only; it does not enable gestures or wire the runtime.
- Added unit tests for profile conversion, target ordering/center Y preservation, and rejection of unverified or malformed profiles.
- Bumped app version to 0.4.14 / versionCode 18 and updated CI package identity verification. This remains a diagnostics/perception/executor-preparation build, not an automatic-play build.



## 0.4.15 — suppress false network-unavailable transitions during route handover (2026-12-29)

- Field JSONL showed repeated `validated_route_available → validated_route_unavailable → validated_route_available` transitions. Source audit traced the false transition to `AgentNetworkMonitor.onAvailable`, which published `false` before Android delivered the new route's capabilities.
- Removed that speculative false publication and wired the Android-free route tracker into the production monitor. The monitor retains the last known state until `onCapabilitiesChanged` confirms whether the active route is validated; stale callbacks from a previous route remain ignored.
- Added Android-free `AgentNetworkRouteTracker` transition tests for validated handover, unvalidated replacement, stale old-route callbacks, and duplicate loss/unavailable notifications.
- Bumped to 0.4.15 / versionCode 19 and updated CI package identity assertion. This is a network-state reliability fix; it does not claim cloud model availability or live automated gameplay.

- Final review follow-up: Android `Network` handles are compared using value equality (not object identity) in the route tracker, matching platform handle semantics. Source checkpoint before this log update: `36a71c32045523d4cd990adf8c86f9728114f1b2`.

- Follow-up edge-case fix: route-loss matching now uses value equality for Android `Network` handles, not Kotlin referential identity. Added a regression test using equal-but-distinct route objects. This prevents a valid `onLost` callback from being ignored when the platform callback supplies an equivalent handle instance.



## 0.4.16 — accessibility service health visibility (2026-12-29)

- Added a low-frequency (2.5s) connection health check while CaptureService is alive. Connection transitions are recorded once in the privacy-safe agent journal; when the service disconnects, automation consent is cleared immediately and the foreground notification reports that automatic actions are paused.
- Main screen now distinguishes three conditions: system accessibility toggle disabled, system toggle enabled but service not currently bound, and service connected. This avoids reporting a stale "enabled" state as a live connection.
- Added pure status mapping tests. Android cannot force-enable an accessibility service after the user/system disables it; recovery remains through Android's own accessibility settings and platform rebind behavior.
- Bumped app to 0.4.16 / versionCode 20. This improves detection and safe degradation; it does not promise to prevent OEM battery-management or user/system revocation.


## 0.4.17 — experimental AccessibilityService screenshot capture (2026-12-29)

- Declared the Android accessibility screenshot capability and added a separately callable still-image capture API. Android 11+ uses display capture; Android 14+ prefers the target game's accessibility window when available to avoid the assistant overlay contaminating the captured game image.
- Screenshot callbacks are serialized (one in flight), gated to the target game being foreground, converted from the hardware buffer to an ARGB_8888 software bitmap, and the hardware buffer is always closed. Unsupported OS, disconnected service, busy state, foreground mismatch, and platform error codes fail closed.
- This is an isolated experiment only: it is NOT wired into the live OCR/capture pipeline and does NOT remove or replace MediaProjection. Real-device tests must compare frame content, orientation, black-frame rate, latency and OCR compatibility before any source switch.
- Added pure strategy tests for API-level selection and fallback behavior. Bumped to 0.4.17 / versionCode 21 and updated CI package identity verification.

- Final implementation review: the API-level/window-selection helper is used by the runtime capture method itself (not only by tests), and the default-display constant uses the framework `Display.DEFAULT_DISPLAY`. The screenshot API remains an opt-in experimental entry point and is not called by the production capture loop.

- Added a user-triggered one-shot screenshot test button that arms a flag in app settings; the accessibility service takes exactly one target-game screenshot on the next game accessibility event, without MediaProjection. It stores only dimensions and coarse dark-pixel metrics (not the screenshot or OCR text), then clears the armed flag. This provides a practical phone-side validation path without altering the active capture pipeline.
- Re-arm refinement: the one-shot guard is released after each callback, so the user can run another manual sample later in the same accessibility-service session; it still cannot take repeated frames from a single arm operation.


## 0.4.18 — fix AccessibilityService screenshot callback interface implementation (2026-12-29)

- The 0.4.17 exact-head CI run exposed a Kotlin compile error at the screenshot callback declaration: Android defines `AccessibilityService.TakeScreenshotCallback` as an interface, not a constructible class.
- Corrected the implementation to use the fully-qualified interface in the object expression (without constructor parentheses). The screenshot strategy, permission model, one-shot test behavior, and production MediaProjection path are unchanged.
- Bumped app to 0.4.18 / versionCode 22 and updated CI package identity verification. Do not distribute until the exact-head workflow passes unit tests, APK build, persistent signing verification, and artifact upload.

- 0.4.18 source checkpoint commit: `ea45fb736d23c66369eaf0ead8d652a24c0ec824`. The follow-up contents-API checkpoint below ensures the normal push-triggered CI runs against the complete corrected tree.


## 0.4.19 — calibrated mobile upper-shop candidate filtering (2026-12-29)

- Moved device calibration decoding ahead of temporal shop-row selection. When a verified calibration exists, screen-wide five-name hypotheses must geometrically match the five measured slot centers and vertical shop band before entering the stability tracker.
- This prevents a stable lower-board OCR row from outranking the actual upper mobile shop row. Champion identity/confidence and game-build validation remain separate fail-closed checks.
- Added unit tests for a correctly positioned upper mobile shop row, a competing lower-board row, and horizontally displaced slot geometry.
- Bumped app to 0.4.19 / versionCode 23 and updated CI package identity verification. 0.4.18 remains installable as the previous verified build; do not distribute 0.4.19 until exact-head CI passes.

- 0.4.19 source checkpoint commit: `515c255ad6625e80ba020ab1707ee4e2d4e7baf5`. This follow-up work-log commit triggers exact-head CI for the complete calibrated mobile-shop filter change.


## 0.4.20 — repair mobile shop geometry regression test scope (2026-12-29)

- The first 0.4.20 CI run compiled production Android Kotlin sources, then failed JVM test compilation because the `ShopRegionCalibrationTest` class closing brace was missing after the three new upper-shop regression tests.
- Restored the final class brace. No production filtering behavior was changed in this syntax-only repair.
- Bumped app to 0.4.20 / versionCode 24 and updated CI package identity verification. The exact-head CI must pass unit tests, APK build, persistent signing verification and artifact upload before distribution.


## 0.4.21 — include live AccessibilityService connection in runtime readiness (2026-12-29)

- Added an explicit `accessibilityConnected` runtime prerequisite. A system-level enabled toggle is not proof that the AccessibilityService is currently bound; gesture execution must remain unavailable until the live connection is confirmed.
- Losing the accessibility connection during a decision/execution/verification cycle now latches the runtime STOPPED with `accessibility_disconnected`; reconnecting alone does not resume actions. The owner must explicitly re-check prerequisites and reset.
- Extended deterministic state-machine tests for initial readiness and mid-cycle disconnect/reconnect behavior.
- Bumped app to 0.4.21 / versionCode 25 and updated CI package identity verification. This hardens the runtime gate only; it does not connect or enable automatic gameplay.


## 0.4.21 — runtime accessibility prerequisite (2026-12-29)

- CI passed for exact HEAD `252451940116ad1852a4806280f037c09727e029`: unit tests, cloud gateway tests, PP-OCR model verification, Android APK build, persistent signing-certificate and package-identity checks, and artifact upload.
- Artifact: `ChessCoach-debug`, SHA-256 `54af2891c1491fe4f50f943533b13f241adb9cc887c9ef1d9fe3c8fe0960039b`.
- Added a live AccessibilityService connection prerequisite to the pure runtime state machine. Active-cycle disconnect now latches STOPPED until explicit reset; unit tests cover readiness and disconnect/reconnect behavior.
- This change does not wire the state machine to CaptureService and does not enable automatic gameplay.

## 0.4.21 architecture and data-source audit refresh (2026-12-29)

- Refreshed the architecture and shop-vision status documents to reflect current source code: calibrated five-slot shop evidence is conditionally passed into agent observations; board evidence remains diagnostic-only; the cloud coordinator/executor are not yet wired; the gateway has no production deployment.
- Re-reviewed the official JCC CN 19.2d announcement and third-party probability disclosures. No standard economy rules were admitted because the available probability page explicitly references PC TFT S19 rules.


## 0.4.22 — require independent owned-unit evidence to confirm shop purchases (2026-12-29)

- Tightened `BUY_SHOP_SLOT` post-action verification. A matching gold decrease alone is no longer treated as proof that the game accepted the purchase.
- Confirmation now requires both the exact observed shop cost deduction and a frame-bound, high-confidence increase in the owned count of the purchased champion across board/bench observations.
- Missing, partial, low-confidence, stale, or mismatched owned-unit evidence returns `INCONCLUSIVE`; the coordinator must stop and resynchronize rather than retry an uncertain gesture.
- Added regression tests for the positive two-signal case, gold-only inconclusive result, missing owned-unit evidence, low-confidence evidence, mismatched provenance, and unchanged-gold rejection.
- Bumped app to 0.4.22 / versionCode 26 and updated CI package identity assertion. This is a safety/verification improvement; it does not claim board evidence is already live or enable automatic gameplay.


- 0.4.22 CI follow-up: the first exact-head run compiled production code but exposed two coordinator tests whose synthetic frames still contained empty board observations. Updated those fixtures to model the newly required frame-bound owned-champion increase. The implementation rule is unchanged; rerun exact-head CI before considering the build distributable.


- Verification hardening follow-up: added an explicit `boardEvidenceComplete` bit to the observation contract. It defaults to false and is serialized to the gateway. A list of detected portraits alone cannot prove that an absent unit was not simply missed; purchase confirmation now requires full calibrated board+bench coverage for both frames. The current capture adapter deliberately does not set this flag because complete mobile board/bench coverage is not implemented yet. Tests cover incomplete-coverage rejection and the first-purchase empty-to-owned transition when coverage is explicitly complete.


## 0.4.22 — complete-board purchase verification follow-up (2026-12-29)

- Exact-head commit: `e226bac0b602816706fc4c63e62e1e94767a5685`; CI run `52552364407` completed successfully (job `build` succeeded).
- Artifact: `ChessCoach-debug`, SHA-256 `35acb694baed2649d1173f169fae4f09078b2362cb73b307614f0018e8a6867a`.
- Purchase verification now requires explicit full board+bench coverage on both before/after observations, in addition to exact gold deduction and a frame-bound owned-champion count increase. A plausible portrait list without the coverage flag is insufficient.
- The current CaptureService path still runs board CV as diagnostic-only and does not create calibrated `FrameBoardEvidence` or set `boardEvidenceComplete`. Therefore live purchase confirmation is intentionally unavailable; no automatic purchase should be enabled until mobile board/bench coverage is implemented and validated.
- Updated architecture and shop-vision audit documents to remove the obsolete statement that gold-delta-only verification is still in use.


## Board evidence safety invariant follow-up (2026-12-29)

- Audited `BoardVisionAnalyzer`, `BoardUnitObservationAdapter`, `FrameBoardEvidence` and the live `CaptureService` path.
- Confirmed the capture loop currently emits board CV diagnostics only; it does not load a verified board layout profile or pass `FrameBoardEvidence` to `AgentFrameEncoder`.
- Added a regression assertion that even a valid frame-bound partial board identity observation does not set `GameObservation.boardEvidenceComplete`. This preserves the 0.4.22 purchase-verification gate: partial detections cannot authorize a purchase confirmation.
- No guessed mobile board coordinates, fake full-coverage flag, or unverified board calibration was introduced.
- Next prerequisite remains a real device calibration flow and a frame-level scan-coverage report that can distinguish occupied cells, empty cells and missed/occluded regions across the 7×4 board and 9-slot bench.


## 37-cell scan coverage contract (2026-12-29)

- Added `BoardScanCoverageVerifier` and regression tests for explicit per-frame classification of all 28 board cells and 9 bench slots.
- Coverage accepts only exact frame/calibration/game-build provenance, all expected unique indices, and confidence at or above the configured threshold. OCCLUDED, UNKNOWN, missing, duplicate, stale-frame, partial, or low-confidence cells fail closed.
- This is a validation contract only. It is not wired to CaptureService and does not fabricate scan results or enable purchases. A calibrated per-cell ROI scanner and real on-frame EMPTY/OCCUPIED classifier are still required.

## Project-cycle checkpoint — 2026-12-29 (video corpus, board coverage, exact-HEAD verification)

### Repository / branch state
- Canonical active development branch: `ppocrv6-android-experiment`.
- HEAD at audit start: `db5598de4c3fcc3e1e508fdfd18e18c0db860141` — `Document explicit board scan coverage contract and live integration gap`.
- GitHub branch tree, commit history and exact-HEAD CI were checked. The CI WORKLOG freshness check passed. A local working-tree status is not available through the GitHub API session; no uncommitted changes are claimed.
- Separate historical/experimental branch heads: `video-frame-extract-20261229` at `d6bfc7a76f9b9299d1485ab1e9d78f461efe3221`, `ai-engine-foundation` at `cd4d931acfe5b4738d213d4e7dd3a93c33b96300`, `v8-integrated-test` at `22865bd36ac5954f161e882323a8f0f2a0352bae`, and `main` at `bf4f32ea4ec723e0c500f7a14ca9077dd66b560d`. These are not the active development HEAD.
- No later code commit was found on the active branch at audit time. The latest two active-branch commits add the fail-closed 37-cell coverage verifier (`cfb1f2a8...`) and document its live integration gap (`db5598de...`).

### User-uploaded 1.95 GB gameplay video — recovered and processed
- Stored as a GitHub Release asset, not a normal repository-tree file:
  - Release tag: `video-test-2026-12-29`
  - Asset: `Screenrecording_20261229_140022_com.tencent.jkchess.mp4`
  - Exact size: 1,951,853,732 bytes
  - URL: `https://github.com/luozhiwei333/ChessCoachAndroid/releases/download/video-test-2026-12-29/Screenrecording_20261229_140022_com.tencent.jkchess.mp4`
  - SHA-256 check passed in extraction workflow: `a8b1bbccc009645feb87d8008ad8e34e2e36fd4c72cf3b48a28a71bb48b3479b`.
- Separate experimental branch `video-frame-extract-20261229` contains `.github/workflows/video-frame-extract.yml` (commit `d6bfc7a76f9b9299d1485ab1e9d78f461efe3221`). Actions run `52476263830` completed successfully; download, hash verification, FFmpeg sampling, contact-sheet generation and upload all succeeded.
- Sampling configuration: one frame every 6 seconds, scaled to 480 px wide. Produced 21 contact sheets: 20 full sheets × 16 frames plus 2 frames in the last sheet = 322 sampled frames. Timestamp labels span 00:00 through 32:06.
- Artifact: `jcc-match-contact-sheets`, ID `18125962901`, GitHub-reported size 10,859,596 bytes, SHA-256 `aa27b44453eb6c3c454e5b232f1452143e7e139098499be13d82a71705cb02aa`. GitHub expiry recorded as 2027-01-05 07:54:41Z; preserve/download before expiry if needed.
- Contact sheets 001, 010 and 021 were visually inspected. They show opening/selection screens, the mobile shop row at the top, central board, lower bench, multiple board/theme scenes, and a final victory screen near 32:06. The recording is useful for mobile layout/perception analysis. These samples do not establish exact S19 patch/build, authoritative game rules, creator-artwork reuse rights, or frame-accurate action timing.
- Six-second sampling is coarse navigation only; it cannot label exact purchase taps, drags, refreshes, unit moves or cause/effect transitions. Next: select meaningful intervals and extract dense short windows around shop/board/bench changes, preserving source timestamps and frame provenance.
- The extraction runner deletes the downloaded MP4 and intermediate frame directory before upload; only contact sheets remain in the Actions artifact. The Release asset remains the source of truth.
- The public gameplay metadata catalog is a separate metadata-only discovery pipeline. Its restrictions on third-party creator videos remain unchanged; this user-uploaded recording is not one of those public candidate entries.

### Exact-HEAD CI — active development branch
- Run `52554455821` for exact HEAD `db5598de4c3fcc3e1e508fdfd18e18c0db860141` completed successfully; job `build` / ID `162605087515` succeeded.
- Successful steps: WORKLOG freshness check; visual asset fetcher Python tests (32); cloud gateway tests (9); PP-OCRv6 model download/verification; Gradle `testDebugUnitTest assembleDebug`; signing-certificate fingerprint and package identity checks; artifact upload.
- Artifact: `ChessCoach-debug`, ID `18158107558`, size 52,631,635 bytes, ZIP SHA-256 `872cf5dd497fc9978c54a1a8104c02d74eb27db81b945f10aaa6c3ca69a24864`.
- Earlier runs for `cfb1f2a8...` (`52554382209`) and `f131f499...` (`52554081675`) were cancelled by newer pushes, not test failures. The final exact-HEAD run passed.
- This is a debug build of the existing app version. The 37-cell change is only a pure validation contract; do not present this APK as a usable auto-play build or ask the user to install/test it.

### Current engineering truth and decisions
- The 37-cell contract requires explicit OCCUPIED/EMPTY classification for all 28 board cells (7×4) and 9 bench slots, exact common frame ID, matching calibration ID/game build, unique complete indices and confidence ≥0.90. OCCLUDED/UNKNOWN/missing/duplicate/mismatched/low-confidence results reject coverage.
- This verifier is not a scanner. CaptureService still does not produce per-cell classifications or calibrated FrameBoardEvidence; board CV remains diagnostic-only. The live complete-board gate remains false, so purchase confirmation remains unavailable/INCONCLUSIVE.
- Shop evidence remains conditional on verified five-slot calibration, matching game build/geometry, rendered slot pixels, stable row and identity/price validation. Device-specific calibration still needs the eventual consolidated real-device report.
- Accessibility readiness, state machine, cloud coordinator/provider and gesture executor are not yet wired into one lifecycle-owned end-to-end runtime. No production gateway deployment, Android endpoint or session-token issuer is established.
- S19 CN 19.2d remains the target. PC TFT economy/probability tables are not admitted as JCC CN production rules.

### Open blockers / next work
1. Implement real mobile calibration for all 37 cells, tied to game build, aspect ratio, device verification and calibration ID.
2. Implement per-cell visual quality/classification distinguishing OCCUPIED, EMPTY, OCCLUDED and UNKNOWN; use multi-frame stability and never infer EMPTY from a missed detection.
3. Wire verified board evidence through CaptureService → FrameBoardEvidence → AgentFrameEncoder → GameObservation; only then can strict purchase verification become conclusive.
4. Build a lifecycle-owned runtime orchestrator connecting capture, fresh-frame store, network monitor, readiness state machine, cloud decision provider, action executor, post-action observation and fail-closed verification. Cancel pending work and clear stale frames when consent, foreground, projection, accessibility, network or freshness is lost.
5. Analyze the uploaded video using dense timestamped crops around meaningful decisions; six-second samples are not action labels.
6. Resolve secure cloud deployment/session tokens, Mainland China reachability, quotas, latency and cost before live cloud use. Never embed provider API keys in APK or invent an endpoint.
7. Keep user device testing paused until perception/runtime integration, exact-HEAD CI, signing and a consolidated one-session test plan are ready.

### Audit outcome
- Checked active branch HEAD/tree/history, WORKLOG, exact-HEAD CI and artifact, all branch heads, uploaded video Release asset, extraction workflow and contact-sheet artifact.
- Previously unrecorded outcome: the 1.95 GB user video was already in a GitHub Release and a separate successful workflow produced the 322-frame/21-contact-sheet artifact. This checkpoint records provenance, hashes, limitations and next steps so a new conversation can resume without asking for another upload.

## Dense use of the uploaded gameplay video — 2026-12-29

- Follow-up action taken rather than stopping at the original 6-second contact sheets: upgraded the separate video extraction workflow to decode 1 frame/second at 640 px width and emit a timestamp CSV.
- Dense run `52556527926` succeeded: 1,933 frames spanning 00:00–32:12, 121 contact sheets, plus `frame-index.csv`. Artifact `18160810197` (`jcc-dense-1fps-timeline`), 99,563,215 bytes, SHA-256 `a36bba64ba0172ea3f7df6162a4aa6170f64515044d26996aa306d898893afc2`, expires 2027-01-12 15:53:30Z.
- Inspected dense sheets and native 640x360 crops. Confirmed top shop / central board / bottom bench layout, multiple board themes, scene transitions, and readable placement-grid overlays. Candidate grid timestamps: 11:09–11:10, 11:27, 18:26–18:27, 29:40. These are candidate calibration samples only; production cell centers are not yet measured or verified.
- Corrected coarse visual notes: the 18:00 frame is an opponent purple arena without the placement grid; the actual clear grid examples in that region are around 18:26–18:27. The clear late-game grid sample is around 29:40 (not 29:36).
- Important code implication confirmed against current source: `BoardUnitVision.detect` explicitly returns `Area.UNKNOWN` for the wide mobile aspect-ratio family; only the calibrated PC-like ratio gets BOARD/BENCH. This is a deliberate fail-safe, not a bug to bypass. The user's video can now support a mobile-specific calibration and validation set.
- Full analysis record: `docs/USER_GAMEPLAY_VIDEO_ANALYSIS.md`. It documents source hashes, run/artifact provenance, observed UI states, timestamped candidate frames, implications for calibration and remaining annotation requirements.
- Next: extract native-resolution short windows around candidate grid frames; measure all 28 board cell centers and 9 bench anchors across multiple frames; classify own-board vs opponent-board and preparation vs combat; build hard-negative samples for shop/augment/trait/player-list overlays. Do not treat one-second samples as exact touch/action labels.

## Video ROI refinement and native-resolution extraction — 2026-12-29
- Confirmed the dense derivative's 640×360 canvas contains a stable active game viewport at rows 0–287 and black letterbox rows 288–359 on representative frames around 11:09, 18:26 and 29:40. Video-derived coordinates must be normalized inside the 640×288 active viewport, not the full 640×360 frame.
- Added `.github/workflows/video-hires-windows.yml` on `video-frame-extract-20261229` to probe original video metadata and extract native-resolution frames at 2 fps around 11:07–11:13, 11:24–11:30, 18:23–18:30 and 29:38–29:44. Run `52558421012` was still in progress at checkpoint time; do not claim original dimensions or successful native-window artifact until checked.
- Candidate placement-grid timestamps have now been visually confirmed in the 1-fps timeline: 11:09–11:10, 11:27, 18:26–18:27 and 29:40. These are candidate geometry samples only.

## Session update — 2026-12-30 (video pipeline and CI audit)

- Re-read the active-branch WORKLOG and inspected the actual BoardUnitVision, BoardScanCoverageVerifier, CaptureService, Android workflow and Gradle app version.
- Active branch build under review: fd7b2ac1e9798236f8c451586fa6df17c6e202c0.
- Exact-HEAD Android workflow run 52559109220 completed successfully. WORKLOG freshness check, Python visual-asset tests, cloud gateway tests, PP-OCRv6 model verification, Gradle testDebugUnitTest assembleDebug, signing/package identity verification and artifact upload all passed.
- Confirmed artifact ChessCoach-debug, ID 18158929836, 52,631,635 bytes, SHA-256 5228c1aa85503e766e1678abdf315ab9e2d68633eaf14c18dc51e3aa18ffca43, expires 2027-03-29. This is a CI-produced debug APK for app version 0.4.22 / versionCode 26; it is not a completed full-auto-play deliverable and no real-device verification is claimed.
- CI audit found the package assertion correctly checked versionCode 26/versionName 0.4.22, but the subsequent human-readable echo still said 0.4.21 (25). Corrected the echo in .github/workflows/android.yml; fix commit: 9a9be9f02d07aafdcb463b5c1b18cdf20429b192. This is a logging-only correction; the prior successful run's package assertion was already correct. A new exact-HEAD CI run must verify the correction.
- Native-resolution video extraction run 52558421012: source download and SHA-256 verification passed; FFmpeg extraction step was still in progress at this checkpoint and no artifact had been uploaded. Do not claim source dimensions or frame crops until the run completes and artifact is inspected.
- Reconfirmed the actual mobile detector still intentionally assigns Area.UNKNOWN for wide mobile captures; the 37-cell verifier is only a downstream contract. CaptureService has not yet been shown to emit calibrated per-cell EMPTY/OCCUPIED evidence. No guessed coordinates or scanner integration were added.
- Next: verify the corrected CI run; inspect native-resolution artifact and source metadata when run 52558421012 completes; annotate own-board/preparation/grid visibility and measure cell/bench anchors from multiple original-resolution frames; then design a calibrated ROI scan that distinguishes EMPTY from UNKNOWN/OCCLUDED and is tested before any trusted-path wiring.

## Session update — 2026-12-30 (strict 37-anchor calibration)

- Found a trust-boundary defect while auditing calibration against the uploaded mobile-game video: BoardCalibrationVerifier, BoardLayoutCalibrationCodec and BoardLayoutCalibration.isValidFor allowed a profile with only 1–2 board anchors and 0–1 bench anchors to be marked device-verified. Existing tests encoded this partial-profile behavior.
- Tightened the calibration contract: exactly 28 unique board anchors, exactly 9 bench anchors, and the complete bench index set 0..8 are required for codec acceptance, runtime validity and promotion to verified. The verifier still requires at least 3 distinct frame IDs/content fingerprints, matching game build/aspect ratio, and stable reproduction of every anchor.
- Implementation commits: 0f038a923f053fb8e693d4d25252be54ba60613a (runtime calibration gate), ed5009beb8b133fb8ac9760234a7bdfc9f3de16b (codec), 95e15fba6dadcc7e1cc9dba5d00666d050e2cf7c (promotion verifier).
- Test commits: 01cd01572e000cb98f99b10f5fa29c85d9b14cfe (verifier fixtures and partial-profile rejection), d287782e3efc15b3eefd5cb049b5ca3eb92cfac0 (codec round-trip and partial-profile rejection). Tests now build 28 board and 9 bench fixtures and assert that either partial set is rejected.
- This is a source/test change, not yet unit-tested or CI-verified in this checkpoint. The active branch CI run for the previous work-log commit 12d9550903cb5c5b9b9dfb3e5fe145e0c7bf73dc was still in progress; subsequent pushes may cancel that intermediate run. The final WORKLOG checkpoint must trigger the authoritative exact-HEAD CI.
- The previous successful APK run 52559109220 remains valid for its own HEAD fd7b2ac1e9798236f8c451586fa6df17c6e202c0 only. The version-log correction commit 9a9be9f02d07aafdcb463b5c1b18cdf20429b192 and this calibration change are not covered by that successful run.
- Video-native extraction run 52558421012 was still in progress at last poll: source download and SHA-256 passed, FFmpeg metadata/extraction had not completed, and no artifact existed yet. Do not derive device coordinates from the 640px timeline or treat these test fixture coordinates as production calibration.
- Next: inspect this commit set for API/contract consistency, wait for the native-resolution extraction artifact and inspect actual original-resolution frames, then use measured video geometry to design/validate the mobile ROI scanner. Full 37-anchor calibration now has a strict acceptance boundary, but no real mobile profile has been created and no per-cell scanner is integrated into CaptureService.

### Calibration adapter regression-fixture follow-up

- Updated BoardUnitObservationAdapterTest fixtures after tightening the production profile contract. The adapter success test now supplies 28 board anchors and all 9 bench anchors; the overlapping-window test creates an overlap between two existing anchors instead of appending an invalid 29th board anchor.
- Test fixture commit: 611a3b8bc75a87cb09102d43028f0040eb2d7cae.
- The exact-HEAD Android CI for the preceding WORKLOG checkpoint (run 52563553569, SHA 7b34b67090e2d6e704648b14ac38e51e87424008) had reached Gradle testDebugUnitTest/assembleDebug when last inspected; it is an intermediate run and may be cancelled by this final checkpoint push. Final CI must cover the adapter fixture update too.

- Follow-up review of the stricter adapter fixture found two synthetic-anchor collisions/out-of-range values in the new test-only geometry. Corrected the 9 bench fixture centers to remain within normalized [0,1] bounds and moved one generated board detection center off a duplicate. These are test fixtures only, not device/video-derived coordinates.
- Fixture correction commits: 98c29bd289d07a8366915f9688253af37d601c96 and 7a77bc70ac804203163d1f064569cd98b37b318a. The final CI checkpoint must include both.

## Session update — 2026-12-30 (native-resolution video inspection and calibration test repair)

- Rechecked active branch and latest exact-HEAD CI. Run 52563961659 for HEAD 171452cce4d52a241d8bdb86316a22690a12296c failed at :app:testDebugUnitTest after APK compilation/assembleDebug succeeded. 282 tests ran; 2 failed: AgentFrameBridgeTest.calibratedBoardEvidenceIsBoundToExactFrameAndBuild and BoardUnitObservationAdapterTest.mapsOnlyReliableIdentityToCalibratedBoardOrBenchSlot. This was caused by old one-anchor/zero-bench fixtures violating the new strict 28+9 calibration contract, plus overlapping synthetic bench tolerance windows in the adapter fixture. No production code failure was shown by that log.
- Replaced the AgentFrameBridge test's partial calibration with a full 28-board/9-bench fixture. Reworked the adapter fixture to provide unique in-bounds anchors and non-overlapping bench windows; then corrected a duplicate synthetic board detection point found during review. Commits: d9db6f0384255c8a2f4af44851b0263660ed8c9d, d7d1fe7e26edbe255eb5646f34e07cc1db1454d7, bd999d830d0db12772839cd1df584768efdb4801.
- Hardened BoardCalibrationVerifier to reject out-of-range/non-finite board target and detection coordinates before promotion; added tests for both cases. Commits: 8587b3e0abadee2c44f8e679eb74bdca540a3bf4 and 99dd75c2240ba83fe7f7fc1801b336bbcd7f8106. These changes are awaiting final exact-HEAD CI.
- Native-resolution extraction run 52558421012 completed successfully. Downloaded and inspected artifact 18164487414: 50 JPEG frames (15,880,562 bytes), ZIP SHA-256 8769df76f4a409942950391451275853adaa4444b1a67375d5a1627e447cdf5c, expiry 2027-01-12 16:49:49Z. It includes frame-index.json and source-video-metadata.json. Source video is 720×1600 portrait stream; FFmpeg autorotation yields the actual 1600×720 landscape game viewport.
- Direct visual inspection: 11:09.0 (11m07-11m13/frame-05.jpg) shows preparation 5/5 with cyan 7×4 hex overlay and bench; 11:27.5 (11m24-11m30/frame-08.jpg) shows 6/6 preparation without overlay; 18:26.5 (18m23-18m30/frame-08.jpg) shows 7/7 with all four rows of overlay; 29:41.5 (29m38-29m44/frame-08.jpg) shows 9/9 late game without overlay and dense units. This proves grid overlay is transient and must not be a required production detection cue.
- Added docs/USER_GAMEPLAY_VIDEO_HIRES_ANALYSIS.md (commit 7de3826a516e4aa4f454a44d6207dbad4e9664c7) with provenance, source dimensions, exact frame timestamps, scene labels, and geometry notes. It records a manually estimated 7×4 center pattern from the 18:26.5 frame solely as a visual hypothesis; explicitly forbids using it as production calibration or touch coordinates. Bench nine-center measurement is not yet reliable.
- Current state remains fail-closed: wide mobile frames are still Area.UNKNOWN; CaptureService does not emit complete 37-cell evidence; no production coordinate profile or scanner has been generated. Next: obtain passing CI for all calibration tests, then build a standalone mobile ROI/grid analyzer and label additional source frames across the four windows. The 37-cell scanner must distinguish OCCUPIED, EMPTY, UNKNOWN and OCCLUDED and preserve same-frame/build/calibration provenance before connecting it to FrameBoardEvidence.

### Follow-up CI test diagnostics and fixture correction

- Exact-HEAD run 52663025822 reached Gradle unit tests; 283 tests executed, 2 failed. APK assembly completed before the unit-test failure. Failing tests: BoardCalibrationVerifierTest.rejectsOutOfRangeBoardAndDetectionAnchors (the test itself attempted to construct NormalizedPoint outside [0,1], which correctly throws at the value constructor) and BoardUnitObservationAdapterTest.rejectsUnreliableIdentityAndUnmappedCandidate (the synthetic off-grid candidate accidentally fell within the newly adjusted anchor tolerance).
- Replaced the impossible verifier test with a direct test of NormalizedPoint's existing range guard; retained verifier-side defensive bounds validation. Moved the synthetic anchor farther from the off-grid candidate so the negative fixture actually tests an unmapped point. Commits: 2bc6365d73efa3f0f5ae090899281bdce9bc17be and 9e7567a3fea2e4f311feef1edea62a9d175b79c4.
- These are test-only corrections; no claim of passing tests until a new exact-HEAD run completes. Current calibration code remains a foundation only: the CaptureService board CV path is diagnostic-only, and no complete 37-cell evidence is published to the agent.

## Session update — 2026-12-30 (calibration tests green; expanded video labels)

- Final exact-HEAD CI run 52663597852 for commit f05444f2dcecebba28b32b3f57213397c1345619 completed successfully. WORKLOG freshness check, visual-asset Python tests, cloud gateway tests, PP-OCRv6 model verification, Gradle testDebugUnitTest, assembleDebug, package/signing identity check and APK artifact upload all passed.
- Debug APK artifact ChessCoach-debug ID 18204526843, size 52,631,624 bytes, ZIP SHA-256 b30324d84f65a68da1d8b81914d49c292d60658266337dd2be111115b95cacc0, expiry 2027-03-30 02:32:11Z. Package com.chesscoach version 0.4.22 / versionCode 26. This is a CI validation artifact only; it does not mean full-auto-play is complete and is not a request for user testing.
- Expanded the native-resolution video analysis with an HSV cyan-mask triage over the 50 frames (ROI x=400..1249, y=250..649; H=78..112, S>=55, V>=100; >7% candidate threshold). Twelve candidate frames were identified and manually checked: 11:09, 11:27, 18:26–18:29, 29:40, 29:40.5 and 29:43.5. The grid overlay toggles on/off within 0.5 seconds. 29:40.5 shows the lower shop/modal panel occluding the lower board/bench despite visible grid lines. This triage is not a trained detector or ground truth.
- Updated docs/USER_GAMEPLAY_VIDEO_HIRES_ANALYSIS.md with all candidate timestamps, mask ratios, hard negatives and the overlay-occlusion finding (commit faf0227a05155ce6ed15cdc2ff6d2d7bb559cc4f).
- Important design boundary found before live integration: BoardAnchor currently conflates a per-cell detectionCenter used by the unit adapter with a 37-point per-frame calibration verifier. Real frames are sparse (not 37 occupied units) and health-bar vertical offsets vary. Before any trusted-path wiring, separate static board/bench geometry landmarks from per-frame unit detections and occupancy states. The 37-cell coverage verifier must remain a per-frame OCCUPIED/EMPTY/UNKNOWN/OCCLUDED contract, not a requirement for 37 occupied units.
- Current active HEAD after this WORKLOG update will be recorded by GitHub; final exact-HEAD CI must cover the documentation/log-only checkpoint. The board CV hook remains diagnostic-only in CaptureService; no mobile BoardScanEvidence is published and no device calibration has been claimed.
- Next engineering task: redesign the board calibration representation around static 7×4 cell geometry plus nine bench-slot centers and separate unit-healthbar detection regions/offset handling; use the 12 grid-overlay candidates plus overlay-absent/occluded frames as regression data. Then build and test a per-cell scanner that can prove EMPTY vs OCCUPIED and emit UNKNOWN/OCCLUDED conservatively.

## Session update — 2026-12-30 (full-video theme/phase sweep)

- Downloaded dense Artifact 18160810197 (95 MB ZIP) and reviewed the 121 contact sheets covering the full 1,933-second match at one-second sampling. This surfaced additional visual regimes not represented in the first four native-resolution windows: green/forest arena around 07:28–07:43 (dense-029), purple arena 08:32–08:47 (dense-033), pink-to-icy-blue transition and modal around 10:08–10:23 (dense-039), special circular carousel/selection layout 21:04–21:19 (dense-080), icy-blue dense combat 27:28–27:43 (dense-104), pink 9/9 own-board-looking/shop modal 28:32–28:47 (dense-108), and icy-blue-to-pink transition 29:20–29:35 (dense-111). These are coarse contact-sheet labels, not own/opponent ground truth.
- Updated docs/USER_GAMEPLAY_VIDEO_HIRES_ANALYSIS.md with the full-video theme/phase sweep and the required screen-state gate: own board vs opponent/scouting, normal preparation, combat, shop/modal, carousel/special selection, transition/loading and unknown. Do not feed opponent or special-layout frames into trusted own-board analysis before classification is validated. Doc commit: 6e4245097f3a0f3b113a7422db7ad568791291ee.
- Expanded .github/workflows/video-hires-windows.yml on branch video-frame-extract-20261229 to extract six additional 16-second native-resolution windows at 07:28, 08:32, 10:08, 21:04, 27:28 and 29:20, retaining the four original calibration windows. Workflow commit c3b625e3360916938621418bca8fc89a7353c942; run 52664281571 was queued/in progress at checkpoint, no artifact available yet.
- Previous exact-HEAD Android CI run 52663969419 passed for commit 5aa1bbf4251f9b0033522d71bd1c45f06e92d6d6, including WORKLOG freshness, visual-asset tests, cloud gateway tests, PP-OCRv6 verification, Gradle unit tests/build, signing/package identity and APK upload. APK artifact 18204526843 is valid for that HEAD only. The later documentation/worklog commits still require their own final exact-HEAD CI check.
- The expanded source frames will be used as theme-invariant UI and phase-classification samples, not to infer exact user actions from one-second contact sheets. Preserve source timestamps and keep coarse labels distinct from verified annotations.

## Session update — 2026-12-30 (expanded 242-frame native video set)

- Expanded native-resolution workflow run 52664281571 succeeded. Artifact jcc-native-theme-and-phase-windows ID 18205172072, 69,003,247 bytes, ZIP SHA-256 66cc00cc52d77dafee74e46803df59f94f12956e1769b8fbfafa914744134fe9, expires 2027-01-13 02:38:15Z. It contains 242 JPEG frames, all 1600×720 after rotation, across 10 windows (six new 16-second windows at 07:28, 08:32, 10:08, 21:04, 27:28 and 29:20 plus the four calibration windows), with metadata and source timestamp index.
- Directly inspected new high-resolution samples: green/forest combat at 07:28; purple combat at 08:32; pink-to-dark-to-icy-blue transition at 10:08; circular carousel/selection scene at 21:06; icy-blue combat at 27:28 and 29:20. These prove theme/layout diversity but do not yet establish own-vs-opponent ground truth. The carousel is a distinct layout and must not enter normal 7×4 board scanning.
- Ran the cyan HSV triage on all 242 frames. It produced a confirmed theme-dependent false-positive failure: 29/32 frames in the 10:08 icy-blue window, 32/32 in the 27:28 icy-blue window and 23/32 in the 29:20 icy-blue window exceeded the >7% cyan threshold despite no placement grid overlay. Do not use cyan pixel density as a cross-theme grid detector. Prefer hexagonal topology/edge geometry plus validation of the 7×4 arrangement.
- Updated docs/USER_GAMEPLAY_VIDEO_HIRES_ANALYSIS.md with artifact provenance, spot-checks and quantified mask failure (commit 48244c0ec844270651410e1d45055f0bc3a96eb2).
- Exact-HEAD Android CI run 52664449658 passed for commit d4f20ae8f2d29a49567719377b01e67304c89545: WORKLOG freshness, visual-asset tests, cloud gateway tests, PP-OCRv6 verification, Gradle testDebugUnitTest/assembleDebug, package/signing identity and APK upload. Artifact ChessCoach-debug ID 18204748841, 52,631,624 bytes, ZIP SHA-256 13c9539a9d88a99dfc50fa592352d73dec13d29739b45d274bf6eeef2e784ce5, expires 2027-03-30 02:38:25Z. Version 0.4.22 / versionCode 26. This CI predates the latest doc/worklog update; a final exact-HEAD check is required.
- Before live integration, redesign the current calibration representation: static 28 cell centers and 9 bench-slot centers/regions must be distinct from sparse per-frame unit health-bar detections and occupancy. Current BoardAnchor semantics conflate these, and a frame must never be required to show 37 units. Screen-state classification must route own board, opponent/scouting, carousel, combat, shop/modal, transition and unknown before board CV.

## Session update — 2026-12-30 (temporal grid-overlay probe)

- Exact-HEAD Android CI run 52664843869 passed for commit c7a53ac188d077ea3d5204b39210dfe49f2cfa13. All workflow stages passed: WORKLOG freshness, visual asset Python tests, cloud gateway tests, PP-OCRv6 model verification, Gradle unit tests/build, APK signing/package identity and artifact upload.
- Debug APK artifact ChessCoach-debug ID 18206075192, size 52,631,624 bytes, ZIP SHA-256 04c76e0108d337feafad3a57357fb784465112ff128ec5f0deee08fe6220deb8, expires 2027-03-30 02:41:20Z. Package com.chesscoach version 0.4.22 / versionCode 26. This is a build-validation artifact, not a full-auto-play milestone or request for user testing.
- Inspected temporal pairs from the 242-frame native set: 11:27.0→11:27.5, 18:29.0→18:29.5, 29:40.5→29:41.5 (overlay visible then absent), plus negative control 11:27.5→11:28.0 (absent in both). Absolute frame differences visibly reveal the coherent 7×4 hex lattice in positive transitions. A preliminary OpenCV Canny probe on a manually estimated grid template gave expected-edge/control-ring ratios ~1.064–1.086 for positives and 0.953 for the negative control. This is exploratory only; modest margin, hand-estimated geometry, and motion artifacts mean no production threshold is established.
- Added a temporal-difference probe section to docs/USER_GAMEPLAY_VIDEO_HIRES_ANALYSIS.md (commit bbeaff1c29c863ab9a6ead45f0d1448ea813fce9). Potential approach: detect the onset of a coherent 7×4 hex lattice in consecutive-frame differences, use it to bootstrap/refine static geometry, cache after overlay disappears, and fail closed on weak topology/transition/occlusion. Cross-theme positive overlay pairs are still missing; blue-theme samples currently prove color-mask false positives only.
- Latest source-of-truth still confirms CaptureService board CV is diagnostic-only; no BoardScanCoverageVerifier output is connected to FrameBoardEvidence or GameObservation.boardEvidenceComplete. The calibration representation must be refactored before integration to separate static geometry from sparse unit detections.

### Follow-up temporal-difference geometry fit

- Used the 242-frame native artifact to compare positive grid-on/grid-off transitions against negative pairs. A coarse grid search over the 7×4 pointy-top hex template produced a first-pass geometry hypothesis for the 1600×720 viewport: even-row first center ~ (510,335) px, column spacing ~95 px, row spacing ~88 px, odd rows shifted left by half a column, hex radius ~54 px. Normalized row center formulas and limitations are recorded in docs/USER_GAMEPLAY_VIDEO_HIRES_ANALYSIS.md (commit 85351880761da35cc5024234157c95ec00f4acb5).
- Canny edge density on predicted hex boundaries minus nearby control points: positive transitions 11:27 +0.037, 18:29 +0.043, 29:40 +0.031; negative pairs 11:28 −0.002, 10:10 icy-blue −0.007, 27:28 icy-blue +0.003, 29:20 icy-blue 0.000, 07:28 green +0.001, 08:32 purple +0.005. Promising separation but still a small hand-selected sample and pink-theme positive only. Do not promote the geometry into runtime calibration; bench centers and healthbar offsets are still missing.
- This supports an event-driven calibration hypothesis: detect the *appearance* of the repeated 7×4 lattice in consecutive-frame differences, estimate/cache static geometry, and fail closed if no topology score. It is not yet a production detector; the test must be expanded with more positive examples and a different device/resolution.
- Exact-HEAD CI run 52664843869 passed for c7a53ac188d077ea3d5204b39210dfe49f2cfa13. APK artifact 18206075192 (0.4.22 / versionCode 26) is a CI validation artifact only. Documentation commits after that HEAD still need a final CI check.

## Session update — 2026-12-30 (separate static grid geometry model)

- Added BoardGridGeometryCalibration as a new static geometry model containing 28 board-cell centers and 9 bench-slot centers. It explicitly represents visual geometry landmarks, not unit detections or occupancy. Added BoardGridGeometryVerifier: it requires 3+ independent frames with the placement grid overlay visible, matching game build/aspect ratio, and stable reproduction of all 37 geometric landmarks; no units need to occupy those cells. Added BoardGridGeometryCodec with schema validation and an opt-in verified flag (decode defaults to untrusted).
- Added BoardGridGeometryVerifierTest and BoardGridGeometryCodecTest covering full geometry, partial geometry, overlay absence, frame/build/aspect mismatch, duplicate frame/content, unstable landmarks, codec trust flag and runtime gate.
- Marked the old BoardLayoutCalibration/BoardUnitObservationAdapter health-bar-center mapping as a legacy experimental type in its KDoc. It conflates health-bar detections with static cell geometry and must not publish complete live board evidence. The new static model is separate; a calibrated unit-detection-region/health-bar-offset mapper is still required.
- Implementation commits: ac39e45b9cd7a4b81d1c077f29a5d21e1623d789 (geometry model/verifier), e61f755ef051a695daac7340278ca3478a9d342b and b279aed8500eff82de44816f647c90db92526ecd (codec and control-flow fix), 47b9df1dacf0abc2fa71ec3456bcaa625997af7b and ab8a8bb9d301df074addd26e51371b7c0e8b5d57 (tests), 1c53baf773621f92ad9ac6930f144348d43ca7bc (legacy adapter warning).
- At that checkpoint, test geometry fixtures were synthetic and no nine-slot bench measurement had yet been recorded. The subsequent section below documents the later video-derived bench-row estimate. No scanner or CaptureService integration was added.
- Prior exact-HEAD CI 52664843869 passed for c7a53ac188d077ea3d5204b39210dfe49f2cfa13. The new static geometry code/tests require a fresh exact-HEAD CI after this WORKLOG update before being considered validated.
- Next: verify this new model in CI, then build a video-backed grid detector/geometry fit and a separate per-frame occupancy scanner. The scanner must emit explicit OCCUPIED/EMPTY/UNKNOWN/OCCLUDED for all 37 cells and preserve same-frame provenance; do not infer EMPTY from missing unit detections.

## Session update — 2026-12-30 (static geometry model CI green; bench row measured)

- Exact-HEAD Android CI run 52665966510 passed for commit 78455c847b86d639f5d7a47479724ebefbdd5962. WORKLOG freshness, visual-asset tests, cloud gateway tests, PP-OCRv6 verification, Gradle unit tests/build, package/signing identity and APK artifact upload all passed. New BoardGridGeometryCalibration/Verifier/Codec and their tests compile and pass.
- Debug APK artifact ChessCoach-debug ID 18204619246, size 52,631,580 bytes, ZIP SHA-256 1778dba756436476db9b9e11a0610d58169187b03207f1d233259b14c29dd498, expires 2027-03-30 02:49:48Z. Version 0.4.22 / versionCode 26. This is CI validation only; no device test and no full-auto-play claim.
- Revisited original-resolution bench crops. At 18:26.5 all nine slot rectangles are visible; contour centers fit x≈394.8+100.48×slotIndex px, y≈645.8 px (1600×720). Cross-checks at 11:09 show eight slots aligned to indices 1–8; 29:43.5 shows six clear slots at indices 2,4–8. Added this measured hypothesis and caveats to docs/USER_GAMEPLAY_VIDEO_HIRES_ANALYSIS.md (commit 337fcfa88780b025f4ebd29aa549c5094651cd22). Not yet a verified profile; unit health-bar positions remain a separate problem.
- Current branch HEAD after the doc update requires one more exact-HEAD CI check. The new static geometry model is still not wired into CaptureService; no live scan evidence is produced. The old health-bar-center adapter is explicitly marked experimental.
- Next: implement a theme-robust 7×4 hex topology detector using the temporal overlay-onset evidence, measure/refine geometry over multiple frames, and separately derive per-cell unit detection regions/health-bar offsets. Then connect scanner output to the existing same-frame 37-cell coverage verifier only after explicit EMPTY/OCCUPIED/UNKNOWN/OCCLUDED classification is proven.

### Native-video audit of health-bar detection and bench geometry

- Bench-slot contours on 18:26.5 produced all nine slot centers; fitted x≈394.8+100.48×index px, y≈645.8 px. Cross-checked against visible slots at 11:09 and 29:43.5. Documentation commit 337fcfa88780b025f4ebd29aa549c5094651cd22.
- Ported the current BoardUnitVision mint-green segmentation thresholds to a local Python audit on original-resolution frames. Candidate counts were 3 at 11:09 (UI 5/5), 2 at 18:26.5 (UI 7/7), and 2 at 29:43.5 (UI 9/9). This is not an Android runtime benchmark and not a precise false-negative rate because unit ownership/placement labels are incomplete, but it demonstrates the green-bar detector alone cannot provide complete board coverage.
- Some health-bar candidates align horizontally with static cell/bench centers but have vertical offsets around 0.09–0.13 normalized in examples; other candidates vary. A per-unit detection-region/row-offset or sprite-ground-point mapper is required. Fixed per-cell healthbar centers are not a valid substitute for static geometry.
- Updated docs/USER_GAMEPLAY_VIDEO_HIRES_ANALYSIS.md with the green-bar audit and mapper implication (commit eecd477b47c0b69c14ec1192ebacd5b270bb80fa6). The geometry model and tests passed exact-HEAD CI run 52665966510 on commit 78455c847b86d639f5d7a47479724ebefbdd5962; artifact 18204619246 is a build-validation APK only. Latest docs/worklog commits still require final CI.
- Next: use the measured static geometry as a prior, then build a per-frame mapper that combines horizontal cell alignment with health-bar vertical offset ranges or sprite footpoint detection. If a candidate could belong to multiple rows/bench slots, leave it UNKNOWN. Keep complete 37-cell scan verification separate.

### Exact-HEAD validation after video and static-geometry updates

- Exact-HEAD Android CI run 52666525072 passed for commit 92d1bc703998bb68dca29b87c9207efa9f0820ae. WORKLOG freshness, visual asset tests, cloud gateway tests, PP-OCRv6 model verification, Gradle unit tests/build, APK signing/package identity and upload all succeeded.
- Artifact ChessCoach-debug ID 18206306894, 52,631,580 bytes, ZIP SHA-256 a781c8efc7aab671d82cdebd5ed5cf281386ca927890fd84d9e49a1f81c4de5d, expires 2027-03-30 02:54:04Z. Version 0.4.22 / versionCode 26. Validation artifact only; no real-device test requested.
- Active development branch HEAD at this checkpoint: 92d1bc703998bb68dca29b87c9207efa9f0820ae. Video-processing branch HEAD: c3b625e3360916938621418bca8fc89a7353c942. GitHub API checks were used; local working-tree cleanliness is not asserted.


## Session update — 2026-12-30 (separate health-bar-to-ground-point mapping)

- Rechecked the latest exact-HEAD CI run 52666855442: completed successfully. This closes the prior WORKLOG-checkpoint validation.
- Added `UnitGroundPointMapper.kt`: a pure, fail-closed mapping primitive that explicitly separates a detected health-bar center from the static cell center by applying independently calibrated board/bench vertical offsets. It requires matching verified calibration IDs, game build and aspect ratio; validates confidence and normalized coordinates; rejects out-of-tolerance and ambiguous matches.
- Added `UnitGroundPointMapperTest.kt` with synthetic fixtures for board mapping, missing/unverified/mismatched calibration, low confidence, out-of-tolerance candidates and invalid coordinates.
- Commits: implementation `e7859622de636ca5ee4b4e5a4807325240af6146`; tests `0d411a533cade2c38d852fdfa864e2708a50eda8`.
- Important limitation: this is a tested design primitive only, not a video-fitted or device-verified offset profile. No profile is currently authorized for runtime use, and this mapper is not wired into CaptureService or the live agent evidence path. Synthetic tests cannot establish real-game accuracy.
- Exact-HEAD CI for the final WORKLOG checkpoint is pending; do not mark this change CI-verified until its run completes successfully.
- Next: run exact-HEAD CI, inspect the mapper test result, then investigate whether the video-derived candidate offsets can support a bounded calibration protocol without treating sparse health-bar detections as proof of EMPTY cells. Continue toward cross-theme temporal hex topology detection and same-frame 37-cell scan integration.


## Session update — 2026-12-30 (parallel validation and mapper test repair)

- Rechecked Android workflow run 52681214781 for the prior WORKLOG checkpoint. The freshness check, Python visual-asset tests, cloud gateway tests, PP-OCRv6 model verification, and APK assembly all completed, but `testDebugUnitTest` failed: 294 tests ran and `UnitGroundPointMapperTest.refusesInvalidCandidateAndCalibrationIdentityMismatch` failed at the NaN-coordinate fixture.
- Root cause: `NormalizedPoint` rejects NaN in its constructor, so the test threw before exercising the mapper's defensive candidate validation. This was a test-fixture error, not a production mapper failure.
- Fixed the test to use a valid normalized point with a NaN confidence, which reaches the mapper's intended invalid-candidate rejection branch. Test fix commit: 5bda444b4e1e34dbf9cbf89e56ce9d7383e17224.
- The failed run produced no verified APK artifact. The fix requires a fresh exact-HEAD CI run; no pass is claimed yet.
- Parallel workstreams remain: (1) CI/test repair and runtime integration audit; (2) video-backed cross-theme screen/hex-topology analysis; (3) same-frame 37-cell scanner design. No unverified geometry or health-bar offset is authorized for runtime actions.


## Session update — 2026-12-30 (runtime integration audit)

- Audited the active-branch `CaptureService.kt` and the agent coordinator contracts after the mapper test repair.
- `CaptureService` invokes `BoardUnitVision.detect`, temporal tracking, and `BoardVisionAnalyzer.analyze` only for diagnostic logging (`BOARD_CV_META`). This output is not converted into 37 per-cell `OCCUPIED`/`EMPTY`/`UNKNOWN`/`OCCLUDED` evidence.
- `BoardScanCoverageVerifier` and its tests exist as a pure validator, but no producer or CaptureService call site was found. Its current tests use synthetic complete scans; they do not validate live visual classification.
- `SingleStepAgentCoordinator` is a one-action, injected coordinator with fresh post-action verification, but the active `CaptureService` contains no coordinator invocation or concrete `AgentObservationSource`/`AgentActionExecutor` adapter. Therefore the Android runtime is not yet running the full observe→cloud decision→execute→verify loop.
- This is an integration boundary finding, not a code failure. Do not wire current sparse mint-green candidates directly into complete scan evidence: the video audit already showed the detector misses many visible units, and a missing candidate cannot establish an empty cell.
- The repaired test commit `5bda444b4e1e34dbf9cbf89e56ce9d7383e17224` has a fresh Android workflow run `52681482182` in progress on the subsequent WORKLOG checkpoint; wait for its exact result before claiming CI green.
- Next parallel tasks: keep validating the mapper/CI, design an explicit per-cell evidence producer with conservative UNKNOWN/OCCLUDED defaults and same-frame provenance, and specify concrete capture/executor adapters only after the producer can supply trusted `GameObservation` evidence.


## Session update — 2026-12-30 (37-cell scan assembly boundary)

- Added `BoardFrameScanAssembler.kt` and `BoardFrameScanAssemblerTest.kt`.
- The assembler accepts explicit per-cell visual assessments only; it does not inspect pixels or infer EMPTY from missing detections.
- It emits a fixed 37-position record only when the static geometry is device-verified and matches frame dimensions/aspect and game build. Missing, duplicate, stale-frame, low-confidence, UNKNOWN, and OCCLUDED assessments become UNKNOWN with zero confidence, causing coverage verification to fail closed.
- Synthetic tests cover full explicit same-frame coverage, missing assessment, duplicate assessment, stale/low-confidence evidence, unknown/occluded state, and unverified/build-mismatched geometry.
- Commits: assembler `e6dbf6d3e3ef8d32bbcd6f18a15007bfa06af367`; tests `3abd254ae941c8213996ea4a4180a78f0dbc37e3`.
- Important limitation: this is a conservative evidence assembly boundary, not a pixel classifier and not yet connected to CaptureService. It cannot make the existing sparse health-bar detector a complete scanner.
- CI run 52681482182 (run 804) was cancelled during Debug APK build; a later run 52681654218 (run 805) was still in progress at last check. Neither is a completed green result for the new assembler commits.
- Next: verify exact-HEAD CI after this checkpoint; independently develop/test per-cell visual classification using frame pixels and verified geometry, then wire it only when its EMPTY/OCCUPIED/UNKNOWN/OCCLUDED semantics have real-frame validation.


### CI follow-up clarification (2026-12-30)

- Workflow run 52681654218 (run 805) is now completed with overall conclusion `cancelled`, but its build job's Debug APK build, signing identity verification, and upload steps all report success.
- It produced artifact `ChessCoach-debug` (artifact ID `18212276341`, 52,640,660 bytes; SHA-256 `2f1e9e8bcc727ee221a8f3568fad2a0aab064664cf824bd8ccb17895cd368c03`). The artifact belongs to head `6f607c21071e38429dd5cbbccd6be79460c2d3a6`, before the new 37-cell assembler and tests. It must not be represented as containing or validating those changes.
- No exact-HEAD workflow run or status was returned for checkpoint `7cb571d1fb51d96cf256f4eba111efcde71a1bcc`. The new assembler/test changes remain CI-unverified.


## Session update — 2026-12-30 (scan input contract hardening)

- Hardened `BoardCellVisualAssessment` so BOARD indices must be 0..27 and BENCH indices must be 0..8 at construction; malformed region/index pairs can no longer silently sit outside the 37-cell assembly domain.
- Added unit coverage for out-of-range board and bench indices.
- Commits: source `aeec8aaa09faad18cbb6fc2a04a2f42ad9905e06`; tests `ed4b0fa87ce26e542b4724e2a2a3ea50ffbc0287`.
- This remains a fail-closed assembly contract, not a pixel classifier. Live CaptureService integration remains blocked on validated per-cell visual evidence and verified device geometry.
- CI discovery for prior checkpoint `64180fc84e213e39f2cd85478c0fbaa1c82fb425` returned no exact-head push run/status. The new commits also require CI verification; no test pass is claimed.


## Session update — 2026-12-30 (37-cell scan contract exact-HEAD CI)

- Rechecked the active branch checkpoint `95dea1dbfdb183f373f7be6a9d1ede5bf5327e6d` and confirmed Android workflow run `52682105741` (run 812) completed with conclusion `success` on that exact HEAD.
- All workflow steps passed, including WORKLOG freshness, visual-asset tests, cloud gateway tests, PP-OCRv6 model verification, Gradle unit tests, Debug APK build, package/signing identity verification, and artifact upload.
- Confirmed artifact `ChessCoach-debug` ID `18211263610`, 52,647,809 bytes, SHA-256 `5d8a1540fe36f8e8bc6891902c0dbd20008fef6268acd298124c328585e52b73`, expires 2027-03-30 04:51:08Z. Artifact is tied to exact HEAD `95dea1dbfdb183f373f7be6a9d1ede5bf5327e6d`.
- This verifies compilation and synthetic unit tests for the scan input contract and assembler boundary. It does not establish real-frame pixel classification, verified device calibration, CaptureService integration, or full-game automation. No real-device test was performed.
- Next: develop a pixel-backed per-cell classifier independently from the assembler, with conservative UNKNOWN/OCCLUDED outcomes and real-frame fixtures; do not wire incomplete classifications into the live agent path.


## Session update — 2026-12-30 (invalid scan-threshold fail-closed hardening)

- Tightened `BoardFrameScanAssembler` so a non-finite or out-of-range `minimumConfidence` prevents any per-cell results from being emitted. Previously the coverage verifier rejected such a threshold, but the assembler could still return apparently classified cells for a negative threshold; a downstream caller that mishandled the coverage flag could misread those cells.
- Added `invalidConfidenceThresholdCannotExposeClassifiedCells` tests for NaN, negative, and above-one thresholds. Each case asserts an empty cell list and `invalid_confidence_threshold` coverage rejection.
- Source commit: `b70f483fe2715079c1514f871e09de4ce2fa1b44`; test commit: `e283f2cf8d4080a2c10c4587f2d0728c18ef2a3a`.
- CI discovery for the test commit returned no push workflow run at the time of this checkpoint. The change is implemented but not yet CI-verified; do not claim the new test passed.
- Scope remains limited to the pure assembly boundary. No pixel classifier, device calibration, CaptureService integration, or live agent action path was added.
- Next: locate/trigger exact-HEAD Android CI for the code commits, inspect results, then continue pixel-backed classifier design with conservative UNKNOWN/OCCLUDED outcomes.


## Session update — 2026-12-30 (threshold hardening CI and pixel classifier prototype)

- Recovered the active branch from GitHub rather than relying on chat context. Starting branch HEAD was `4fcd15fa125098cc4bad5440974635c83adcc92b`.
- Exact-HEAD Android workflow run `52682452857` (run 816) completed successfully for that HEAD. WORKLOG freshness, visual asset tests, cloud agent gateway tests, PP-OCRv6 model verification, Gradle unit tests, Debug APK build, signing/package identity verification, and artifact upload all passed.
- Confirmed artifact `ChessCoach-debug`, ID `18212608474`, size 52,647,842 bytes, expires 2027-03-30T04:53:53Z. It belongs to HEAD `4fcd15fa125098cc4bad5440974635c83adcc92b`. It is a CI validation build, not real-device verified and not a full automation release.
- Added `BoardCellPixelClassifier.kt` (commit `196edec8402581135904ddeec8c69d69d5a58f20`): 4×4 RGB patch descriptors; requires a complete device-verified, build/aspect-pinned 37-cell empty-reference profile; EMPTY only on per-cell reference match; OCCUPIED only from one unique same-frame/same-calibration positive unit mapping; explicit high-confidence occlusion can emit OCCLUDED; changed pixels alone remain UNKNOWN; ambiguous/conflicting evidence fails closed.
- Added `BoardCellPixelClassifierTest.kt` (commit `74fb3708f2ec42a7bcca6f30053c45df7980453f`) covering descriptor bounds, exact empty-reference match, changed-patch UNKNOWN, positive mapped OCCUPIED, duplicate evidence, occlusion, conflicting evidence, untrusted/mismatched profile, and invalid frame/threshold.
- Added `docs/BOARD_CELL_PIXEL_CLASSIFIER.md` (commit `f653e45eb851de1174f3c0c72d080944405ea6f3`) documenting semantics and trust boundary.
- The classifier is a standalone pixel-backed primitive, not wired into CaptureService. No production empty-reference profile, validated mobile positive-unit mapper output, or occlusion detector currently exists. Synthetic tests cannot establish real JCC CN S19 accuracy. Do not publish its results to the agent runtime until those sources are calibrated and real-frame validated.
- CI for the three classifier/documentation commits is pending; this WORKLOG checkpoint will trigger the exact-HEAD workflow. Do not claim the classifier compiles or its tests pass until that run completes successfully.
- Next: inspect exact-HEAD CI and repair any failures; review the classifier for correctness/performance; then design a safe capture-time profile acquisition and labeled validation protocol. Do not connect unverified classification to automated actions.


## Session update — 2026-12-30 (pixel classifier evidence-boundary hardening)

- Recovered branch HEAD and confirmed exact-HEAD Android CI run 52684103246 (run 820) completed successfully on HEAD 9c382e5c3417d5085f3e37654da47f14dad9bc88. All workflow steps passed, including Gradle unit tests, Debug APK build, signing/package identity verification, and artifact upload.
- Confirmed artifact ChessCoach-debug ID 18213391207, 52,652,425 bytes, SHA-256 9b798a50db9a08c8fa045261b64383f658d2e8197d72114b9650397b80ad6f06, expires 2027-03-30T05:06:50Z. This is a CI build only; not real-device verified.
- Review found three safety gaps in the standalone classifier: profiles could alias all 37 cells to one ROI; stale occlusion evidence was silently ignored; external evidence did not require matching calibration identity.
- Hardened BoardCellPixelClassifier: all 37 ROIs must be distinct; positive-unit and occlusion evidence must belong to the exact classified frame and match the trusted profile calibration ID; stale or mismatched evidence rejects the whole frame; pixel buffer dimensions use Long multiplication to avoid integer overflow.
- Updated synthetic fixtures to use distinct cell ROIs and added tests for duplicate ROI rejection, stale positive/occlusion evidence, and calibration mismatch. Updated classifier trust-boundary documentation.
- Commits: source cb9bafa77a76f780130fe8e01903e90e72757d70; tests c3e1ab5259e72ff4ea2e28662d35ffd268294826; docs d354583c1400c7eb81deb57fda910bf7e6f61483.
- The hardened changes are committed but require exact-HEAD CI. CaptureService remains unconnected; no production profile, validated positive-unit producer, or occlusion detector exists. No real-device test or full-game automation is claimed.
- Next: verify exact-HEAD CI; then inspect the capture pipeline for a safe, bounded calibration-frame acquisition path and define labeled real-device validation without enabling actions on unverified scan output.


## Session update — 2026-12-30 (explicitly labeled empty-frame profile factory)

- Added a private-constructor BoardCellEmptyAppearanceProfile factory. It can create a profile only from a complete, explicitly operator-confirmed empty frame, a verified device/game-build geometry calibration, and 37 cell-specific ROIs ordered as board 0..27 then bench 0..8.
- The factory checks frame ID and pixel-buffer dimensions, exact geometry/build/aspect compatibility, ROI count/validity/uniqueness, and that each ROI center is within the corresponding calibrated cell-center tolerance.
- Profile validation additionally rejects overlapping ROI rectangles, preventing two cells from sharing pixels and bounding aggregate descriptor work to non-overlapping frame regions.
- Added tests for profile creation gates, explicit empty confirmation, unverified geometry, duplicate/overlapping ROIs, while retaining classifier state/evidence tests. Updated docs.
- Commits: factory source 0f85296db0d156dbd2bcadffc76cac83844eb26a; tests 5b9921c664726347f6e78db1f1cf3139c089056b; docs 553055c11b1a7d548a97b424654046ddb9db8c60.
- The factory is a pure calibration primitive only. No actual user-device profile has been created, no calibration UI/persistence has been added, and the classifier remains disconnected from CaptureService and agent actions.
- Exact-HEAD CI is required before claiming compile/test success. No real-device validation is claimed.
- Next: verify exact-HEAD CI; inspect the profile factory and ROI strategy against real mobile geometry constraints; then implement a user-confirmed calibration capture/persistence flow only after actual device geometry is available.


## Session update — 2026-12-30 (explicit empty-profile factory CI and classifier edge-case hardening)

- Exact-HEAD Android workflow run 52686476919 (run 828) completed successfully for HEAD cf8809263c4afa444cdcc2a5f73599dd06eb42c1. WORKLOG freshness, visual asset tests, cloud gateway tests, PP-OCRv6 model verification, Gradle build/tests, Debug APK build, signing/package identity verification, and artifact upload all succeeded.
- Confirmed CI artifact ChessCoach-debug ID 18214346773, size 52,653,768 bytes, SHA-256 6fb2e24713963b5f31c00e0b4950180a669f4e5b4471e6d3c388894d295172b5, expires 2027-03-30T05:24:35Z. This artifact belongs to the exact CI-tested HEAD above; it is not a real-device-verified release.
- A post-build source review found two classifier edge cases: the classify entry point used 32-bit width×height multiplication, and a low-confidence occlusion could fall through to an EMPTY match.
- Fixed frame-buffer size validation to use Long multiplication. Low-confidence occlusion evidence now yields UNKNOWN and cannot be ignored in favor of EMPTY.
- Added synthetic tests for both cases, including a dimension product that overflows 32-bit arithmetic. Updated classifier documentation.
- Commits: source fc55315ab8c148bf0d00ffda443861bfcc4726cf; tests bad83de470894e34351f00e22fbd50be5e6a8293; docs 5cdc83e1ff3ebeaac4808138c5edd99acfbf5df0.
- These edge-case changes are committed but require a new exact-HEAD CI run. No claim is made yet that the new tests compile or pass.
- Runtime review reconfirmed that CaptureService currently has a reduced sourceBitmap pixel path for diagnostic BoardUnitVision/OCR, but does not own or load a verified BoardGridGeometryCalibration or BoardCellEmptyAppearanceProfile. The pixel classifier and BoardFrameScanAssembler remain disconnected from CaptureService. No production 37-cell profile, validated mobile unit-to-cell mapper, or occlusion detector exists. Therefore no occupancy result is trusted by the live agent and no automated board action is enabled by this work.
- Next: verify exact-HEAD CI for these fixes; then design the capture-time calibration and labeled validation path against actual device frames. Keep all scan output diagnostic-only until real device geometry, empty references, unit mapping, and occlusion evidence have been validated together.


## Session update — 2026-12-30 (immutable board calibration profile snapshot)

- Starting branch HEAD before this change: `929fc573a4268a1eda3f4bd6883b7258dd1d4115`; exact-HEAD Android CI run 52686476919 (run 828) was rechecked and completed successfully, with Debug APK build, signing/package identity verification, and artifact upload all successful.
- Confirmed run 828 artifact `ChessCoach-debug`, ID `18214346773`, size 52,653,768 bytes, expires 2027-03-30T05:24:35Z. It belongs to the prior CI-tested HEAD, not the changes below, and is not real-device verified.
- Hardened `BoardCellEmptyAppearanceProfile` against post-validation mutation: it now defensively copies the 37 cell references and each nested RGB descriptor, then exposes unmodifiable collection views.
- Added a regression test that attempts to mutate both the outer references list and an inner descriptor, then verifies the profile remains valid and still classifies its original empty frame.
- Updated `docs/BOARD_CELL_PIXEL_CLASSIFIER.md` with the immutable snapshot trust boundary.
- Commits: source `0fea2c22404ac3aa70a81f11617fdef9777bad8b`; tests `7ac00fda897054e0b54fe4f5f942972bccb3403e`; documentation commit is recorded in GitHub history.
- This is a profile-integrity hardening change only. It does not create a real-device calibration, add calibration persistence/UI, connect the classifier to CaptureService, or enable board actions. Exact-HEAD CI is required before claiming the new test passes.
- Next: verify this exact HEAD in CI, then continue toward a user-confirmed calibration acquisition path using real target-device frames. Keep unvalidated scan output out of the agent action path.


## Session update — 2026-12-30 (immutable verified board geometry)

- Rechecked exact-HEAD CI run 52687504817 (Run 836) for commit `7477952fc4e31116bf578aac4ccf4e21125fb0ca`: all jobs succeeded, including Gradle tests, Debug APK build, signing/package identity verification, and artifact upload.
- Confirmed artifact `ChessCoach-debug`, ID `18214657896`, size 52,653,725 bytes, expires 2027-03-30T05:32:30Z. This artifact corresponds to the immutable empty-profile change and is not real-device verified.
- Continued the trust-boundary review and found that `BoardGridGeometryCalibration` exposed caller-owned mutable coordinate lists. A verified geometry could therefore be changed after validation by mutating the original list or a list obtained from the object.
- Changed geometry calibration to defensively copy the 28 board and 9 bench coordinates and expose unmodifiable lists. Preserved the named/default `copy` API used by existing code.
- Added a regression test that mutates the original input lists and attempts to mutate both exposed lists; the verified geometry must remain unchanged and valid. Updated the board classifier documentation.
- Commits: geometry source `70f1733cf70e846264253602d8ca9cea4fb46ead`; geometry test `c6385cc272862051ea36a4d5ca76134381e854c9`; documentation commit is recorded in GitHub history.
- This is a trust-boundary hardening change only. It does not create production calibration data or connect occupancy classification to CaptureService/agent actions. Exact-HEAD CI is pending.
- Next: verify this exact HEAD in CI; review serialization trust/restore paths and ensure persisted geometry cannot silently regain device-verified status without an explicit trusted restoration decision.


## 2026-12-30 — Preserve board geometry value semantics

- Confirmed CI Run 840 succeeded for HEAD `c1de4bafb931eb025a1d0defc139c05a7dfd823e`; Debug APK signing/identity verification and artifact upload passed. Artifact `ChessCoach-debug` ID `18215690717`, 52,653,599 bytes.
- Audited `BoardGridGeometryCalibration` after converting it from a data class to an immutable class. Added explicit `component1..component8`, structural `equals`, `hashCode`, and `toString` to retain the former value/destructuring API while keeping defensive immutable coordinate copies.
- Added regression coverage for equality, hash stability, destructuring, and copy behavior.
- Important integration finding: current `CaptureService` and `MainActivity` do not reference `BoardGridGeometryCalibration` or `BoardGridGeometryCodec`. This geometry/classifier path is still isolated from live capture; no real-device board calibration or automated board actions are claimed.
- Next: run CI for this compatibility change, then design the actual user-confirmed board calibration and persistence flow before connecting per-frame scanning to CaptureService. Persisted verification flags must not be treated as proof without a trusted re-verification path.


## Current work session — 2026-12-30 (continued)

### CI and artifact confirmation
- Workflow run 52688873487 for HEAD 414859d58aae9d2b484de53345c536a7f606b23f completed with conclusion success.
- Debug APK build and signing/app-identity verification succeeded; artifact ChessCoach-debug (ID 18214697568, 52,654,067 bytes) was uploaded and is not expired at time of check.
- This is build/CI verification only, not real-device verification.

### Trusted calibration JSON boundary hardening (implementation in progress)
- Removed the caller-controlled allowVerifiedProfile trust override from board geometry decoding; all JSON-decoded board profiles are forced unverified, regardless of the serialized flag.
- Audited shop calibration callers and found CaptureService and MainActivity currently rely on allowVerifiedProfile=true to restore the user-marked local calibration. The initial removal would break the existing shop calibration flow, so the shop codec/API was restored unchanged. Secure shop persistence is deferred until a device-local integrity mechanism (for example Android Keystore-backed MAC) can replace the caller-controlled boolean without breaking calibration.
- Board geometry tests assert normal and forged verifiedOnDevice=true JSON cannot restore trusted state. Shop tests retain explicit local-approval coverage and assert default decode remains untrusted.
- Pending: run targeted tests/CI, inspect all board codec call sites, and record final commit/run status. No real-device calibration or capture integration is claimed.


## 2026-12-30 — Board geometry trust boundary and documentation reconciliation

- Exact-HEAD CI run 52689318693 for HEAD ff9dc620693154bd72fa00cc237336dce6c1c2b3 completed successfully. Debug APK build, signing certificate/app identity verification, and artifact upload all succeeded.
- Artifact: ChessCoach-debug, ID 18214783597, 52,654,206 bytes; expires 2027-03-30T05:46:30Z. This is CI/build evidence only, not real-device validation.
- Replaced the stale board calibration document, which described the older BoardLayoutCalibrationCodec anchor schema and its caller opt-in trust flag, with the current BoardGridGeometryCalibration schema: 28 board cell centers plus 9 bench slot centers.
- Documented that BoardGridGeometryCodec.decode(json) always forces verifiedOnDevice=false, and that BoardGridGeometryVerifier is currently a pure multi-frame algorithm rather than a production capture, user-confirmation, freshness, or secure-persistence workflow.
- Rechecked MainActivity and CaptureService: neither currently references BoardLayoutCalibration/BoardCalibrationVerifier nor BoardGridGeometryCalibration/BoardGridGeometryCodec. Live capture integration remains outstanding.
- Legacy BoardLayoutCalibrationCodec/BoardCalibrationVerifier are a separate model and must not be conflated with the current geometry codec. Their production call-site status remains a follow-up audit item; code-search indexing returned no results and is not treated as proof of repository-wide absence.
- No real-device profile, calibration UI, Keystore-backed profile integrity, live 37-cell scan, or agent action integration is claimed.
- Next: audit legacy model references across the complete branch tree; then implement actual stable-frame geometry acquisition and device-bound profile integrity before CaptureService integration.


## Session update — 2026-12-30 (shop calibration immutability)

### Changes made
- Converted `ShopRegionCalibration` from a data class exposing its caller-owned `slotCentersX` list into an immutable value class.
- Constructor input is defensively copied and the exposed list is unmodifiable. Preserved named construction, `copy`, structural equality/hash code, string representation, and destructuring components for compatibility.
- Added regression coverage proving mutations to the original input list and attempts to mutate the exposed list cannot change validated purchase coordinates.
- This hardens in-memory calibration integrity only. It does **not** replace the existing `allowVerifiedProfile` persistence trust override; Android Keystore-backed authentication remains outstanding.
- Tests are added but are not yet CI-verified at this entry.
- Exact next action: run the branch CI, inspect all steps and APK artifact, then continue immutable gesture-calibration review and legacy call-site audit.


## Session update — 2026-12-30 (immutable gesture targets and runtime audit)

### CI confirmation
- Exact-HEAD workflow run 52690063019 for commit `3da3c331b1bd7f91a5fbe914e345f0bed88a81b8` completed successfully.
- All build steps passed, including Android Gradle build, APK signing/app identity verification, and artifact upload.
- Artifact: `ChessCoach-debug`, ID `18215696408`, size 52,654,672 bytes, expires 2027-03-30T05:52:18Z. This is CI evidence only, not real-device verification.
- The shop calibration immutability regression test was included in this exact-HEAD build.

### Additional trust-boundary change
- Converted `VerifiedShopGestureCalibration` into an immutable value class with defensive copying and an unmodifiable five-point gesture-target list.
- Preserved named construction, `copy`, structural equality/hash code, string representation, and destructuring components.
- Added a regression test proving caller mutation of the original point list and mutation attempts through the exposed list cannot change the executor's tap targets.
- Updated the board calibration document with the actual legacy adapter boundary and live-capture status.

### Runtime integration audit correction
- `CaptureService` does publish encoded HUD/shop frames through `AgentFrameEncoder` into `LatestAgentFrameStore`, and it instantiates `AgentNetworkMonitor`. These are real integrations and should not be described as wholly disconnected.
- However, CaptureService does not supply `FrameBoardEvidence` to `AgentFrameEncoder`; current published observations therefore do not contain trusted board units.
- `BoardLayoutCalibration` and `BoardUnitObservationAdapter` are referenced by the isolated `AgentFrameBridge.FrameBoardEvidence.fromAnalysis` path, but CaptureService does not invoke that path. The legacy codec/verifier are not called by CaptureService/MainActivity.
- `SingleStepAgentCoordinator`, `CalibratedShopGestureExecutor`, and `AgentRuntimeStateMachine` are not wired together under a live Android runtime owner. No automatic action loop or full-game automation is claimed.
- Shop calibration persistence still uses `allowVerifiedProfile=true` in CaptureService/MainActivity. In-memory immutability does not solve the persisted trust problem; Keystore-authenticated save/load remains a P0 security task.
- Next: run CI for immutable gesture targets; then design a Keystore-backed shop-profile store that preserves the existing five-tap calibration flow and rejects missing/invalid MACs. After that, implement an Android runtime owner with explicit lifecycle gates before any automatic action can be enabled.


## Session update — 2026-12-30 (Keystore-authenticated shop calibration)

- Added `ShopRegionCalibrationSecureStore`: private SharedPreferences profile plus HMAC-SHA256, with key generated and retained by Android Keystore.
- Runtime loading verifies exact stored JSON before authenticated decoding. Missing MAC/key, malformed signature, tampering or invalid geometry fails closed as no calibration.
- Verified profile is cached in-process to avoid a Keystore operation for every frame.
- Replaced direct SharedPreferences writes in both shop calibration UIs with secure save; failures are shown and are not reported as success.
- Replaced MainActivity and CaptureService caller-controlled `allowVerifiedProfile=true` reads with secure-store loading.
- Removed the public boolean trust override from `ShopRegionCalibrationCodec.decode`; ordinary decode always returns untrusted. Authenticated decode is called only after MAC verification.
- Added pure HMAC tamper tests and codec trust-boundary tests. Android Keystore persistence still requires real-device verification.
- Legacy profiles without MAC are intentionally rejected and must be recalibrated once.
- Added `docs/SHOP_CALIBRATION_INTEGRITY.md`.
- Pending exact-HEAD CI and real-device Keystore verification; do not claim hardware verification until tested.


## Session update — 2026-12-30 (board geometry secure persistence foundation)

- Added `BoardGridGeometrySecureStore`, using an Android Keystore HMAC-SHA256 key distinct from the shop calibration key.
- Save requires a verified geometry that matches active capture dimensions and exact game build. Load authenticates exact serialized JSON, then restores in-memory verified state and rechecks dimensions/build/aspect ratio.
- Missing or invalid MAC/key, malformed JSON, and stale dimensions/build fail closed.
- Extracted constant-time HMAC helper as shared `DeviceProfileMac` and reused it for shop and board profile persistence.
- Updated board calibration documentation: persistence foundation only; calibration UI, stable-frame collector, real-device geometry samples, empty-appearance profile persistence, and CaptureService scanning remain unimplemented.
- Keystore path is not hardware-verified until tested on the user's phone.
- Previous exact-HEAD shop Keystore change passed CI: run 52691200363, commit 67902f28ef51c795432d7408fa75b5c7c5bdb690; Debug APK artifact 18214869106 (52,660,123 bytes).


## Session update — 2026-12-30 (same-frame 37-cell scan pipeline)

- Added `BoardCellScanPipeline` as a pure fail-closed composition boundary between the pixel classifier and 37-cell coverage verifier.
- Requires the empty appearance profile to match the active geometry calibration ID, exact game build, and aspect ratio before classifying.
- Only current-frame assessments reach coverage validation. Missing/stale/mismatched/ambiguous evidence produces 37 UNKNOWN cells when geometry is trusted; untrusted geometry produces no addressable cell results.
- Never reuses previous-frame classifications. A scan is accepted only if pixel classification succeeds and all 28 board cells plus 9 bench slots pass coverage.
- Added end-to-end pure JVM tests for empty scan, same-frame positive occupancy evidence, missing profile, mismatched calibration, stale evidence, occlusion, and untrusted geometry.
- This is still a pure composition layer: not wired to CaptureService, no production empty-profile codec/Keystore persistence, no live positive unit-to-cell mapper, and no champion identity feed. No automatic actions may consume it yet.
- Previous board geometry secure-store commit `9d4a075ed797a046995447f1da5fd46e9fc2b439` passed CI run 52691771404; Debug APK build/signing/upload succeeded.


## CI correction — 2026-12-30 (scan pipeline test fixture)

- CI run 52692278149 compiled the application and new scan pipeline successfully, then reported 330 tests completed with one failure.
- The failure was isolated to `untrustedGeometryProducesNoAddressableCellResults`: its helper default attempted to create an explicitly labelled empty profile from the same untrusted geometry and force-unwrapped the expected null before invoking the pipeline.
- Corrected the test to pass a separately created valid empty profile while supplying untrusted active geometry. This now exercises the intended production rejection path rather than failing during fixture setup.
- No production code change was needed for this failure. Rerun full `testDebugUnitTest assembleDebug` on the corrected HEAD.


## Session update — 2026-12-30 (board calibration status reconciliation)

- Re-read the active branch work log, current source, tests, and calibration documentation before continuing.
- Confirmed branch HEAD: `5a2e1c9a6fefb4f7203659455597326259cf5daf`.
- Confirmed exact-HEAD workflow run `52692592598` completed with conclusion `success`; the preceding run `52692278149` failed only in the untrusted-geometry test fixture and was corrected before the successful run.
- Audited `CaptureService`: it currently does not reference `BoardGridGeometrySecureStore`, `BoardCellScanPipeline`, or a live board calibration profile. The screenshot path already has the full-resolution `sourceBitmap` and an existing pixel buffer used for board-unit candidate diagnostics; avoid creating a second capture service or implying that this diagnostic detector is a trusted 37-cell mapper.
- Corrected stale statements in `docs/BOARD_CALIBRATION_PROFILE.md`: geometry Keystore persistence is implemented, but still lacks target-device verification; empty-appearance profile persistence and the live calibration/capture workflow remain outstanding.
- No production behavior was changed in this documentation reconciliation. Next engineering milestone remains the real calibration acquisition workflow, followed by authenticated empty-profile persistence and same-frame CaptureService scan integration. Keep all board cells UNKNOWN and actions gated until the complete evidence chain is real and verified.


## Session update — 2026-12-30 (authenticated empty-board appearance persistence)

- Added schema-versioned BoardCellEmptyAppearanceProfileCodec for all 37 cell references, including per-cell normalized ROI, 48-value RGB descriptor, and threshold.
- Ordinary JSON decoding always yields an untrusted profile. The authenticated decoder is internal and restores trust only at the Keystore-store boundary.
- Added BoardCellEmptyAppearanceSecureStore using a dedicated Android Keystore HMAC-SHA256 key and exact-JSON MAC verification. Save/load bind the profile to the verified geometry calibration ID, game build, capture dimensions/aspect ratio, and full 28+9 reference set. Missing keys/MAC, tampering, malformed data, or mismatch fail closed.
- Cache key includes capture width/height, game build, and geometry calibration ID; authenticated load validates the binding before returning a profile.
- Added codec tests for trust downgrade, authenticated restoration boundary, malformed/incomplete references, descriptor length, and duplicate cell identity.
- This commit adds production persistence primitives only. The profile acquisition workflow, multi-frame freshness validation, UI, CaptureService integration, and target-device Keystore verification remain outstanding. No live scan or automatic-action readiness is claimed.


## Session update — 2026-12-30 (multi-frame empty appearance acquisition primitive)

- Added `BoardCellEmptyFrameSample` and `BoardCellEmptyAppearanceProfile.fromStableExplicitlyLabeledEmptyFrames`.
- Acquisition requires explicit operator confirmation, 3–10 distinct frame IDs and content fingerprints, monotonic elapsed-realtime timestamps spanning at least 1.2 seconds by default, exact capture dimensions/game build, and a matching trusted 37-cell geometry.
- Every cell's 48-component RGB descriptor is measured independently in every sample; unstable cells reject the entire profile. Accepted descriptors are averaged across samples. Pixel arrays are consumed synchronously and not retained.
- Added tests for valid stable acquisition, missing operator confirmation, duplicate frames/content, insufficient duration, timestamp order, build/dimension mismatch, per-cell visual instability, and untrusted geometry.
- This is a pure tested acquisition primitive only. No capture/UI integration, real-game empty-state verification, threshold tuning on device, or Android Keystore hardware test is claimed.
- Starting HEAD: e463f2b4d12de960cea2d806a58db7dc68d2ac4b. CI run 52700434866 passed and confirmed APK artifact 18219113577 before this change.
- Next: run full CI on this commit; then build the actual user-confirmed calibration UI/capture workflow and wire its resulting profiles into secure stores and diagnostic-only live scans.


## Session update — 2026-12-30 (CaptureService same-frame board scan diagnostics)

- Verified exact-HEAD CI run 52719662626 for commit `c6f93cc2b2874343e12d7c83cea00c5f842465be` completed successfully. Work-log freshness, visual asset tests, cloud gateway tests, PP-OCRv6 model verification, Debug APK build, signing/app identity verification, and artifact upload all passed.
- Confirmed artifact `ChessCoach-debug`, ID `18227369876`, size 52,669,633 bytes; SHA-256 `58041761bcee662ef7d14916051bc1f9be965d06275cdea377b4c880ca3220be`. CI evidence only; not real-device verified.
- Integrated the current `BoardCellScanPipeline` into `CaptureService` using the already-created pixel buffer from the same MediaProjection bitmap; no second screenshot or pixel conversion is introduced.
- Loads geometry and empty appearance only through their Android Keystore-authenticated stores, bound to actual capture dimensions and exact installed game version. A shared frame ID is used for scan diagnostics and the downstream observation path.
- Emits a reason-code diagnostic and aggregate counts only when scan status changes. Missing/untrusted geometry or empty profile is explicitly reported; scan results are not published to AgentFrameEncoder/LatestAgentFrameStore and cannot trigger actions.
- No positive unit-to-cell or validated occlusion evidence is supplied. During gameplay, changed/occupied cells therefore remain UNKNOWN and coverage remains incomplete. This is intentional fail-closed behavior, not a claim of working occupancy recognition.
- Files changed in this follow-up: `CaptureService.kt`, `docs/BOARD_CALIBRATION_PROFILE.md`, and this work log.
- Exact next action: run exact-HEAD CI and inspect the resulting APK artifact; if successful, proceed with a user-confirmed geometry calibration acquisition UI tied to fresh MediaProjection frames, rather than treating the pure verifier as production calibration.


## Session update — 2026-12-31 (startup recovery and exact-HEAD reconciliation)

### Startup recovery from repository source of truth
- Re-read the complete 1,662-line `WORKLOG.md` on `ppocrv6-android-experiment`, then independently queried the branch ref, commit history, exact-HEAD workflow, job steps, and artifact metadata.
- Starting branch HEAD: `5cef1a85bcdf1ed72e7e2879be5548f24c5769cf` (`feat: run calibrated board scan diagnostics in capture pipeline`).
- The exact-HEAD Android workflow run `52720200594` completed with conclusion `success`. Every job step passed, including work-log freshness, visual asset Python tests, cloud gateway tests, PP-OCRv6 model verification, `gradle testDebugUnitTest assembleDebug`, persistent signing-certificate verification, package identity verification, and APK upload.
- Confirmed artifact `ChessCoach-debug`, ID `18227817052`, size 52,669,901 bytes, SHA-256 `908ef532029277fc0b8c53a04b3c77f7edb331b42884769ef44fbbc553d25970`, expires 2027-03-30T09:21:29Z. It belongs to the exact starting HEAD above. This is CI/test/build/signing evidence only, not a real-device test.
- Commit audit found the latest HEAD includes the CaptureService scan integration and its WORKLOG/docs update; no later active-branch code commit was found. GitHub API cannot inspect an unpushed local working tree, so no claim is made about local uncommitted files.

### Source audit and corrections
- Re-read the actual CaptureService frame path, board geometry model/verifier/secure store, empty-appearance factory/classifier/codec/secure store, scan pipeline, tests, manifest, and calibration documentation.
- Confirmed CaptureService reuses the same MediaProjection-derived bitmap/pixel buffer for BoardUnitVision and the diagnostic 37-cell scan; it loads geometry and empty appearance through the Android Keystore-authenticated stores, uses one frame ID for scan/OCR/shop observation, and does not pass board scan results into AgentFrameEncoder or the action path.
- Confirmed no production geometry calibration UI or capture-bound multi-frame collector exists. The pure geometry verifier does not itself bind sample fingerprints/timestamps to actual MediaProjection frames. No positive unit-to-cell mapper or validated occlusion producer is wired. Target-device Keystore behavior remains unverified.
- Confirmed the coordinator, cloud decision provider and gesture executor are not combined under a lifecycle-owned Android runtime; no production gateway endpoint/session configuration is available.
- Found stale statements in `BoardCellPixelClassifier` KDoc and older sections of `docs/BOARD_CALIBRATION_PROFILE.md` that still said the scan/persistence were not connected. These are corrected in this checkpoint to match the current source.
- Hardened `fromStableExplicitlyLabeledEmptyFrames`: elapsed-realtime timestamps must be strictly positive, matching the app's frame-freshness convention. Added regression tests for zero and negative timestamps.

### Files changed in this checkpoint
- `app/src/main/java/com/chesscoach/BoardCellPixelClassifier.kt`
- `app/src/test/java/com/chesscoach/BoardCellEmptyAppearanceCalibrationVerifierTest.kt`
- `docs/BOARD_CALIBRATION_PROFILE.md`
- `WORKLOG.md`

### Remaining blockers (source-audited)
1. No UI/user workflow to mark all 37 static geometry landmarks on fresh actual device frames.
2. No collector that captures and cryptographically/provenance-binds multiple fresh MediaProjection frames to the geometry verifier's samples.
3. No production positive unit-to-cell mapper or reliable occlusion producer; changed pixels must remain UNKNOWN.
4. No live board evidence passed into GameObservation; board/bench completeness remains false.
5. No lifecycle-owned observe → cloud decision → action → fresh-frame verification runtime.
6. No configured mainland-reachable production gateway/session; no real-device Keystore verification.
7. No physical-device validation of the newly integrated diagnostic scan.

### Exact next action
- Run exact-HEAD CI for this checkpoint and inspect all steps/artifact.
- After CI settles, implement the actual user-confirmed geometry acquisition flow around fresh MediaProjection frames. Do not fabricate geometry from video-derived hypotheses or synthetic fixtures; do not enable actions from diagnostic scan output.


## Session update — 2026-12-31 (geometry verifier timestamp provenance)

### Prior checkpoint verification
- Exact-HEAD workflow run `52799371420` completed with conclusion `success` for commit `a041859d18a9fb920d36732c45ee6f1b0246548e`.
- All steps passed: work-log freshness, visual asset Python tests, cloud gateway tests, PP-OCRv6 model verification, `gradle testDebugUnitTest assembleDebug`, persistent signing certificate verification, package identity verification, and APK upload.
- Confirmed artifact `ChessCoach-debug`, ID `18261497450`, size 52,670,054 bytes, SHA-256 `a791cb50c917ce5fdd5d3faa987a6ba8cae3f60a716aeaf6458b06da48e873ef`, expires 2027-03-30T17:10:20Z. Exact tested HEAD only; no real-device validation.

### Newly identified verifier gap and change
- Source audit found `BoardGridGeometryVerifier.FrameSample` had frame IDs and SHA-256-shaped fingerprints but no capture timestamp. The verifier could therefore accept duplicate/out-of-order timestamps or a set of distinct frames captured over too short a period.
- Added `capturedAtElapsedRealtimeMs` to geometry frame samples.
- Geometry verification now requires positive monotonic elapsed-realtime timestamps, a minimum 1.2-second sample span by default (configurable 0.5–10 seconds), and rejects invalid duration settings.
- Added tests for zero timestamps, non-monotonic timestamps, insufficient sample duration, and invalid duration configuration.
- Updated calibration documentation. The verifier still cannot prove that caller-supplied timestamps/fingerprints originate from real fresh MediaProjection frames or enforce maximum sample age; a production capture-bound collector and explicit UI remain required.

### Files changed
- `app/src/main/java/com/chesscoach/BoardGridGeometryCalibration.kt`
- `app/src/test/java/com/chesscoach/BoardGridGeometryVerifierTest.kt`
- `docs/BOARD_CALIBRATION_PROFILE.md`
- `WORKLOG.md`

### Next action
- Run exact-HEAD CI and inspect the full result/artifact.
- Then implement the capture-bound geometry sample collector and user-confirmed 37-anchor calibration overlay. Do not promote video-derived estimates or synthetic fixtures into device calibration.


## Session update — 2026-12-31 (capture-bound calibration frame history)

### Exact prior checkpoint verification
- Exact-HEAD workflow run `52799847825` completed successfully for `a95ac6891a098f4fb88461fc839730e9928e6202`.
- All workflow steps passed, including work-log freshness, visual assets, cloud gateway, PP-OCRv6 model verification, Android unit tests/build, persistent signing certificate and app identity checks, and artifact upload.
- Artifact `ChessCoach-debug`, ID `18261074552`, size 52,672,268 bytes, SHA-256 `81945a682bb3abf6bd3d786e21aa90f01f4762c8f8ae6b03820ccd8d003cc1d0`. This is CI evidence only; not target-device verification.

### Source audit finding and implementation
- The geometry verifier previously rejected repeated image fingerprints. That is too strict for a real stable board: separate MediaProjection acquisitions can legitimately have identical pixels. It now requires unique frame IDs and strictly increasing positive elapsed-realtime timestamps, while allowing identical image fingerprints. A regression test covers this case.
- Extended `LatestCapturePreview` from one bitmap to a bounded five-frame capture history. Each entry contains the unique frame ID assigned at ImageReader acquisition, callback elapsed-realtime timestamp, source dimensions, installed game build, SHA-256 fingerprint of the preview pixels, and an owned scaled bitmap.
- History is only populated when Accessibility reports the official game foreground; it is reset when source dimensions or game build change. A recent-frame retrieval API requires at least three frames and rejects stale, recycled, duplicate-ID, out-of-order, or mismatched-context history. It returns caller-owned bitmap copies.
- Passed the ImageReader callback's frame ID and monotonic timestamp into `processImage`; preview history no longer substitutes a later processing-time timestamp. The exact game build lookup is reused for board geometry/profile loading.
- Updated classifier docs to remove stale claims that CaptureService scan integration does not exist.
- This is not yet a user calibration UI or a verified geometry profile. History is process-local, expires, and does not itself detect/label the 37 board/bench landmarks. No automatic action path is enabled.

### Files changed
- `app/src/main/java/com/chesscoach/ShopCalibrationActivity.kt`
- `app/src/main/java/com/chesscoach/CaptureService.kt`
- `app/src/main/java/com/chesscoach/BoardGridGeometryCalibration.kt`
- `app/src/test/java/com/chesscoach/BoardGridGeometryVerifierTest.kt`
- `docs/BOARD_CALIBRATION_PROFILE.md`
- `docs/BOARD_CELL_PIXEL_CLASSIFIER.md`
- `WORKLOG.md`

### Next
- Run exact-HEAD CI and inspect all steps/artifact.
- Build a calibration acquisition UI over the real captured-frame history, but do not create verified geometry until the 37 landmarks are independently detected/confirmed across multiple snapshots. Keep the capture-history metadata bound end-to-end and keep the classifier diagnostic-only.


## Session update — 2026-12-31 (capture-history CI correction and lifecycle hardening)

- CI run `52800897949` for commit `5a5addb4538adf973452a0815c8f4d4e3793cf2e` failed at Kotlin compilation, before unit tests: public `LatestCapturePreview.obtainRecentCalibrationFrames` exposed an internal `CalibrationFrameSnapshot` return type. No APK artifact was produced.
- Corrected the API visibility to internal (all callers are in the app module).
- Hardened capture-history lifecycle: clear immediately when source dimensions or game build change (before frame-throttle evaluation), clear on CaptureService capture release, select the newest requested N frames rather than allowing an older retained frame to invalidate a fresh trailing set, and recycle any partial bitmap copies if snapshot copying fails.
- Updated the capture-history documentation. These changes do not claim a calibration UI or verified geometry; the history remains bounded/process-local.
- Exact next action: run CI on the corrected HEAD; inspect the full unit-test/build/signing/artifact outcome before further implementation.


## Session update — 2026-12-31 (geometry ordering regression)

- CI run `52801325847` for `8050582456e169536e940a6d878000125f2e2bf7` compiled and assembled the APK, but unit tests failed: the old test still expected identical image fingerprints to be rejected after the deliberate policy change allowing independent static frames with identical pixels.
- Removed the obsolete assertion and retained the positive regression that identical pixels with distinct frame IDs/timestamps are accepted.
- Source review found a deeper calibration issue: the verifier performed unordered set matching, so swapping two cell indices in a sample could still pass. Changed verification to compare each detected board/bench point against the corresponding semantic index, and added a regression test for swapped cell indices.
- Bounded the requested recent-frame age to the store's 15-second maximum even if a caller passes a larger duration.
- Updated geometry documentation to describe ordered-index validation.
- Next: rerun exact-HEAD CI; only after success continue with the explicit 37-anchor, three-frame in-game calibration overlay.


## Session update — 2026-12-31 (three-frame in-game geometry calibration UI)

### CI and regression checkpoint
- Exact-HEAD workflow run `52801790324` passed for commit `8249a02a6c778a6b8bc0d0f693e91896af61b970`.
- Confirmed all steps successful, including 346 Android unit tests, APK build, persistent signing certificate and package identity checks, and upload.
- Artifact `ChessCoach-debug`, ID `18262780452`, size 52,679,409 bytes, SHA-256 `f20c5aa3479fe40368133a07194613ec132ebfd29abfcfb4100fee23cccdf999`. CI evidence only; no physical-device validation.
- This run also verified the capture-history API visibility correction and the geometry verifier's ordered-index check. The preceding runs `52800897949` and `52801325847` were failed intermediate checkpoints; their exact causes and corrections are recorded above.

### Implemented
- Added `BoardGeometryCalibrationOverlay`, launched from a new in-game floating assistant control.
- Requires recognition enabled and the official game foreground. It consumes the newest three fresh process-local MediaProjection snapshots; validates game build, source dimensions, distinct frame IDs, monotonic elapsed-realtime timestamps, and a minimum 1.2-second span.
- User labels all 37 points in each snapshot (28 board cells row-major, then 9 bench slots left-to-right). Includes undo, reset-current-frame, previous/next frame navigation and explicit save gating until all 111 taps are complete.
- Each sample retains the original captured frame ID, fingerprint, timestamp, dimensions and game build. Ordered-index verifier checks corresponding cell identities across frames; it cannot pass by swapping two cells while keeping the same point set.
- Verified geometry is saved only through `BoardGridGeometrySecureStore`. Missing/stale frames, inconsistent manual taps, invalid dimensions, verifier rejection or Keystore save failure do not activate geometry.
- Calibration overlay pauses new OCR/observation processing while active and is dismissed/cleared on recognition pause, capture release, overlay hide or service destruction.
- Updated `BOARD_CALIBRATION_PROFILE.md` with the implemented flow and its limitations.

### Explicit limitations
- This is deliberate manual landmark acquisition, not automatic grid detection. It has not been exercised on the target phone; CI does not prove 111 manual taps are ergonomic or accurate.
- It establishes geometry only. Empty appearance acquisition, positive unit-to-cell evidence, validated occlusion, real-device Keystore checks, and end-to-end agent execution remain outstanding.
- Do not ask the user to replace the installed v11 build until a later APK passes source audit and concentrated device validation.

### Files changed
- `app/src/main/java/com/chesscoach/BoardGeometryCalibrationOverlay.kt` (new)
- `app/src/main/java/com/chesscoach/CaptureService.kt`
- `docs/BOARD_CALIBRATION_PROFILE.md`
- `WORKLOG.md`

### Next
- Run exact-HEAD CI, inspect test/build/signing/artifact results.
- Then implement the user-confirmed empty-board appearance capture using the same three-frame provenance model and geometry ROI; preserve the no-action fail-closed boundary.


## Session update — 2026-12-31 (geometry overlay interpolation and work-log freshness)

- Commit `3039b88da8093eb18fea931e992ad4322bf630b1` added the three-frame 37-anchor in-game overlay, service lifecycle gating, and initial documentation/work-log status.
- Source review caught Kotlin string interpolation escaped by the code-generation transport in the new overlay. Commit `702204e62d5f22adc49ce9bd1f31aeb49e7d41a9` corrected all nine occurrences so build labels, progress, diagnostic reasons, generated calibration IDs, and bench marker labels resolve at runtime.
- Exact-HEAD workflow `52802753753` stopped at the work-log freshness guard because the interpolation-only source correction was not yet recorded in WORKLOG. No compilation or unit tests ran for that commit. The preceding workflow for `3039b88` was cancelled when the correction commit was pushed.
- Reconciled older `BOARD_CALIBRATION_PROFILE.md` paragraphs that still claimed no geometry UI existed. The manual overlay is implemented; it is not yet tested on the target phone.
- Next action: commit this log/docs-only correction, run exact-HEAD CI, inspect Kotlin compilation, all unit tests, signing checks and APK artifact. Fix any actual code/test failures before extending the calibration workflow.


## Session update — 2026-12-31 (geometry UI CI success and stable empty-frame correction)

### Geometry acquisition overlay CI
- Exact-HEAD workflow run `52802968142` passed for commit `06001d03ce323402002c8e118f5b5b62163b29f9`.
- Work-log freshness, visual asset tests, cloud gateway tests, PP-OCRv6 model verification, Android unit tests/build, persistent APK signing certificate, package identity, and artifact upload all passed.
- Artifact `ChessCoach-debug`, ID `18263485449`, size 52,685,101 bytes, SHA-256 `150b7a712322c006f8b370b1839bb538610a7e371ad656d857d2c08e55cdc671`. This verifies CI build/signing only, not real-device overlay usability or Keystore operation.

### Newly found consistency issue
- Geometry verifier now correctly permits identical pixels across separate fresh captures, but the empty-appearance stable-frame factory still rejected duplicate fingerprints. Static empty boards can produce identical pixels on separate ImageReader frames, so this would block the next calibration stage.
- Removed the fingerprint uniqueness requirement from the empty-profile stable-frame verifier. It continues to require unique frame IDs, positive monotonic timestamps, minimum time span, same game build/dimensions, and per-cell descriptor stability across all samples.
- Replaced the old duplicate-content rejection test with a regression asserting that independent frames with identical content are accepted.
- Updated calibration documentation to distinguish acquisition identity (frame ID/timestamp) from visual content identity (fingerprint).

### Next
- Run exact-HEAD CI.
- Then implement the explicitly confirmed empty-board appearance overlay. It must show the captured frames, require an affirmative "all 37 cells are empty" confirmation, derive non-overlapping ROIs from the trusted geometry, and save only after three-frame per-cell stability checks pass.


## Session update — 2026-12-31 (capture-session provenance binding)

### Prior checkpoint CI
- Exact-HEAD run `52803489859` passed for commit `54e83131d1a2f6b6b80274c5cca025ea41e61ec2`.
- Android unit tests, APK build, persistent signing certificate, package identity and upload all passed.
- Artifact `ChessCoach-debug`, ID `18262082824`, size 52,684,493 bytes, SHA-256 `d78df570384f106d7a954df2d618987930ae60e311da5a3ad64224778c5cb47a`. CI evidence only.

### Provenance race found and corrected
- Capture history previously bound frame ID/timestamp/dimensions/build but not the MediaProjection session. A coroutine from a released session could theoretically finish after history was cleared and append a stale frame, or a late `onStop` callback from an old projection could interfere with a newer session.
- Added a unique capture-session ID when each MediaProjection session starts. The ImageReader callback closes over that ID and passes it into `processImage`.
- History snapshots now retain session ID, clear when it changes, and only return frames from the active session. Geometry calibration verifies all three snapshots share the same session.
- CaptureService only publishes a calibration frame if the coroutine's session ID still matches the active projection; release invalidates the session before clearing history. Projection `onStop` callbacks are ignored if they belong to a superseded session.
- Display-rotation ImageReader replacement retains the current session ID.

### Next
- Run exact-HEAD CI and inspect all tests/build/signing/artifact.
- Then proceed with the user-confirmed empty-appearance capture UI, ensuring three-frame pixel stability and per-frame explicit empty-state confirmation.


## Session update — 2026-12-31 (atomic capture-session history lifecycle)

### Prior checkpoint CI
- Exact-HEAD workflow `52804178020` passed for commit `e694483126829eac7d5ff7a5d45b5cc23892e023`.
- All workflow steps passed, including Android unit tests/build, persistent APK signature and package identity checks, and upload.
- Artifact `ChessCoach-debug`, ID `18264140314`, size 52,686,219 bytes, SHA-256 `b057f9dc603cb6ca293a4c7c05f3e0ea2be51a828abe28990147607c4a4ff147`. CI evidence only.

### Race hardening
- A second-order race remained: a coroutine could pass the service's active-session check, then the capture session could be released/cleared before that coroutine appended its frame.
- Added an explicit synchronized `beginCaptureSession` / `endCaptureSession` contract to `LatestCapturePreview`. Frame insertion now requires the supplied session ID to match the history's active session under the same lock; end-session invalidates and clears atomically.
- CaptureService begins history before creating the ImageReader, ends it before releasing capture resources, and retains the service-level session guard. A dimension/build change clears frame contents while preserving the active session token.
- Added unit tests for current, superseded, blank and absent session IDs.

### Next
- Run exact-HEAD CI and inspect all steps/artifact.
- Then build the explicit empty-appearance acquisition overlay; require the operator to confirm all cells are empty in each of the three captured frames and let the existing per-cell stability verifier reject unstable visual samples.


## Session update — 2026-12-31 (geometry visibility confirmation gate)

### Exact-HEAD CI verification
- Exact-HEAD workflow run 52804699019 passed for commit `413b9fe74368ce7fcfe93af0702c8ed38cec94fe`.
- Work-log freshness, visual asset tests, cloud gateway tests, PP-OCRv6 model verification, Android unit tests/build, persistent signing certificate, app identity checks, and APK upload all passed.
- Artifact `ChessCoach-debug`, ID `18263168977`, size 52,686,058 bytes, SHA-256 `4a605f8ab7837d481a1e35bf3729b7fe87251434d1c189899620e54963d897d8`. CI evidence only; not target-device verification.

### Source-audit correction
- The geometry overlay previously set `gridOverlayVisible=true` merely because the operator tapped all 37 points. That conflated manual point labeling with confirmation that the placement lattice is actually visible in the original captures.
- Added an explicit operator confirmation checkbox covering all three source frames. Save remains disabled until all 111 landmarks are marked and this confirmation is checked; the verifier samples now receive the confirmed value rather than an unconditional true.
- Updated geometry documentation to state this is operator confirmation, not automatic visual attestation.
- Corrected empty-appearance documentation: frame fingerprints are validated as SHA-256-shaped but are intentionally allowed to repeat for separate identical static captures; clarified that CaptureService only loads a saved profile for diagnostics and no empty-profile UI exists yet.

### Next
- Run exact-HEAD CI for this correction, then implement the empty-board appearance acquisition overlay with fresh capture-session-bound frames, explicit all-37-empty confirmation, stable per-cell descriptors, geometry-derived non-overlapping ROIs, and Keystore-backed save. Keep scan output diagnostic-only.


## Session update — 2026-12-31 (in-game empty-appearance acquisition overlay)

### Exact prior checkpoint
- Exact-HEAD workflow run 52805512573 passed for commit d0b7e22668d8e265b887d5ffe6f2d1209f09b13e.
- All steps passed: work-log freshness, visual asset tests, cloud gateway tests, PP-OCRv6 model verification, Android unit tests/build, persistent APK signing and identity verification, and artifact upload.
- Artifact ChessCoach-debug, ID 18264231699, size 52,686,377 bytes, SHA-256 2976d52e19f4c255ac0d50726787be3d4179311e9a10cdf5cce0d27971323541. CI evidence only.

### Implemented
- Added geometry-derived conservative sampling ROI generation for all 37 board/bench cells. It uses nearest-center spacing, clamps to normalized frame bounds, and rejects malformed, duplicate, too-small, or overlapping regions.
- Added a floating in-game empty-appearance calibration overlay. It requires a currently trusted geometry profile for the installed game build, three recent frames from one active MediaProjection session, unique frame IDs, monotonic capture timestamps, matching source dimensions/build, and fresh frame age.
- The operator must inspect all three original captured previews and explicitly confirm that all 28 board cells and 9 bench slots are empty in every frame. The overlay draws the generated sampling regions and refuses save until all three frames have been visited and confirmation is checked.
- The overlay converts owned preview bitmaps into synchronous frame samples, invokes the existing per-cell temporal stability verifier, and saves only through BoardCellEmptyAppearanceSecureStore (Android Keystore HMAC). No profile is saved if any cell descriptor is unstable or metadata is stale/mismatched.
- Added unit tests for 37 valid, centered, pairwise non-overlapping geometry-derived ROIs and rejection of malformed/duplicate geometry.
- Integrated a separate 空棋盘校准 floating-assistant control. It shares the existing board-calibration pause/lifecycle gate; hide, recognition pause, capture release and service destruction dismiss the overlay.
- The resulting profile remains diagnostic-only. It is not wired into AgentFrameEncoder, cloud strategy or action execution.

### Remaining verification/risk
- History stores 640px preview bitmaps while CaptureService classifies the current source bitmap at its processing resolution. Descriptors are normalized 4×4 RGB averages, but cross-resolution consistency and thresholds still need synthetic scale tests and eventual target-device validation.
- The operator's empty-state confirmation is a human assertion, not a visual proof. Hidden units, animations, overlays, or effects can contaminate the profile; temporal stability only rejects changes across the three frames.
- No real-device geometry/empty profile or target-device Keystore verification exists. Do not enable action use of these diagnostic scan results.

### Next
- Run exact-HEAD CI and resolve compile/unit-test failures before further feature work.
- Add scale-consistency tests for preview-derived descriptors versus runtime-resolution frames; if they fail, bind acquisition and classification to a common deterministic sampling resolution.
- Continue only after CI; then assess diagnostic coverage and implement positive unit-to-cell evidence separately.


## Session update — 2026-12-31 (preview/runtime descriptor scale check)
- Verified exact-HEAD run 52806446613 for `bc00f20eb4b28b493966d033d478b23edd44b126`: all CI steps passed, including Android unit tests/build, APK signing and identity verification, and artifact upload.
- Artifact `ChessCoach-debug`, ID `18262384507`, size 52,695,440 bytes, SHA-256 `b044b2b20560678dc1b715bc0ed1cf6051f91c1bacb4130ce57e63fa8ebda6f9`; CI-only evidence, not target-device verification.
- Audited the new empty-appearance overlay against the profile store: both use normalized 4×4 RGB descriptors and aspect-ratio compatibility rather than requiring equal pixel dimensions. Added a synthetic cross-resolution descriptor drift test (800×400 to 320×160) with a conservative 0.01 mean-difference bound.
- This test does not establish real-game or target-device color stability. The profile remains diagnostic-only; positive unit mapping and validated occlusion production are still absent.
- Strategy architecture direction from the user-provided discussion: prioritize deterministic rules/simulation and data-guided search; reserve neural/multimodal inference for perception and genuinely ambiguous decisions. Reinforcement learning remains an optional later experiment, not a prerequisite.
- Next: run exact-HEAD CI; inspect capture-history ownership/session lifecycle and diagnostic scan coverage before considering any observation/action-path integration.


## Session update — 2026-12-31 (calibration overlay pause lifecycle audit)
- Exact HEAD before this correction: `314096cd097c66010806e802aca7e19746d26668`; workflow run 52807029553 passed all steps and uploaded artifact `ChessCoach-debug` ID `18265065116`, size 52,695,440 bytes, SHA-256 `c076c945affc9aeb767099795b5ebfa33bf6bd0ecc78a01f047473d6565e0e9c`.
- Reviewed both user-provided gameplay videos. The first demonstrates a desktop visual agent observing and acting through a mirrored iPhone session; the second demonstrates replay/history-based lineup, item, and positioning analysis. These are reference workflows, not proof of the hidden agent's internal implementation.
- Strategy architecture direction: keep game rules and search deterministic where possible; use historical match/replay data for offline evaluation; reserve multimodal models for visual interpretation and ambiguous strategic context. RL is optional and should not delay the observe-decide-act-verify loop.
- Lifecycle audit found that pausing recognition dismissed shop and geometry calibration overlays but omitted the newly added empty-appearance calibration overlay. The pause path now dismisses it too and resets the shared board-calibration-active gate, preventing a calibration surface from remaining above the game after recognition is paused.
- Empty-appearance scan output remains diagnostic-only. No real-device profile, production board-to-unit mapper, or verified occlusion producer exists; no board evidence is published to the agent yet.
- Next: exact-HEAD CI, then continue the actual observation/action integration audit and prioritize the smallest safe end-to-end increment.


## Session update — 2026-12-31 (ground-point calibration verifier)
- Exact prior HEAD: `d662b9fd0235b459f8dcea7b0331e12d8299d26e`; the preceding recognition-pause overlay lifecycle correction is queued for CI as run 52808632990.
- Source audit confirmed the live board detector yields health-bar rectangles, while the existing UnitGroundPointMapper correctly refuses to equate health-bar centers with cell centers. However, there was no verified profile derivation path.
- Added a pure verifier that derives separate board and bench vertical offsets from explicitly labeled health-bar-to-cell correspondences. It requires a matching trusted geometry/build, at least three distinct frames spanning at least 1.2 seconds, unique per-frame cell labels, at least three board and two bench labels, monotonic capture timestamps, valid fingerprints/metadata, and bounded residuals. Tolerances are derived from measured residuals rather than guessed.
- Added JVM tests for successful offset derivation and rejection of insufficient temporal span, missing bench labels, large residuals, wrong geometry identity, and duplicate labels.
- This is a calibration verifier only. It does not fabricate calibration samples, persist a profile, detect health bars more accurately, or authorize occupancy evidence. The actual user-facing labeling/Keystore path and target-device validation remain outstanding.
- Next: exact-HEAD CI; then connect manually labeled capture samples to this verifier and secure store before any positive occupancy evidence is emitted.


### CI correction — ground-point verifier fixture
- Exact-HEAD run 52808937411 reached Android unit tests; compile and APK assembly succeeded, but one new test failed because its "short time span" fixture assigned the exact same timestamp to all three distinct frames. The verifier correctly rejected the non-monotonic/equal timestamps before evaluating the minimum span.
- Corrected the fixture to use strictly increasing timestamps only 100 ms apart, so it now tests the intended `insufficient_frame_time_span` rejection instead of the earlier monotonicity guard.
- No production logic was weakened. Re-run exact-HEAD CI before proceeding.


## Session update — 2026-12-31 (ground-point profile secure persistence)
- Exact-HEAD CI for `83cf3f3ff3b559817a9fd8e02977e4f0b8922261` passed all 356 Android unit tests, cloud gateway tests, model verification, APK assembly, signing/app identity checks and artifact upload.
- Artifact `ChessCoach-debug`, ID `18265782066`, size 52,704,177 bytes, SHA-256 `b9cde68912ccc1a3ed00800c017206c8fff39f6a94834bc47517a85d1fa86034`.
- Added strict JSON codec and Android Keystore HMAC persistence for verified unit ground-point profiles. Save/load binds profile to the exact device geometry calibration ID, game build, frame dimensions/aspect ratio and authenticated payload; serialized trust flags are not accepted without a valid Keystore MAC.
- Added codec tests for round-trip values, unsupported schema, malformed payload, invalid thresholds and refusal to encode unverified profiles.
- The profile is not yet generated by a user-facing calibration UI and is not consumed by CaptureService. No positive occupancy evidence is emitted from it yet.
- Next: build the in-game paired health-bar/cell labeling overlay using fresh capture-history frames, then wire a conservative same-frame positive-evidence producer only after multi-frame temporal and identity validation.


### Source review correction — profile codec
- Converted the authenticated decoder to a block-bodied function so its early schema rejection is valid Kotlin syntax. This is a compile-safety correction only; trust restoration remains behind the Keystore MAC check.


## Session update — 2026-12-31 (ground-point calibration coverage hardening)
- Confirmed exact HEAD `457802f01d4231a2a5f160a2136b76bd9657fca6` CI run `52809948887` completed successfully, including all build/signing/artifact steps. Artifact ID `18264797874`, size 52,711,836 bytes, SHA-256 `a32fe5af059beab12e805ac75292e357f65387dc96092e83bf6fc06a062932bc`.
- Review found the ground-point verifier required three independent frames and board/bench labels in aggregate, but did not require each frame to contain both regions. That allowed a weak draft to satisfy the temporal check while deriving one region's offset from only a subset of frames.
- Hardened verification: every independent frame must now contain at least one board and one bench correspondence. Added rejection tests for each missing-region case. This is conservative and still does not produce or authorize occupancy evidence.
- Next: validate the UI/sample source contract and build a safe user labeling flow that binds annotations to the exact immutable capture frame; do not synthesize timestamps, fingerprints, or frame IDs.


## Session update — 2026-12-31 (stable unit-to-cell evidence assembly)
- Exact-HEAD CI for the preceding per-frame board/bench coverage hardening is running as workflow run `52895692235`; all setup, Python, gateway, model and signing setup steps passed, with Android build still running at the time of this update.
- Audited the live detector/classifier score contract: mobile-layout unit candidates intentionally remain area UNKNOWN and have heuristic confidence below 0.90, while the pixel classifier previously required 0.90 for positive evidence. That made the current detector unable to contribute positive occupancy evidence even with a valid ground-point calibration.
- Added a conservative positive-evidence assembler that requires temporal support from at least two frames, a matching trusted geometry+ground-point profile, valid normalized bar bounds, the mapper's existing 0.65 confidence floor, and a unique cell match. Multiple candidates colliding on one cell are all withheld. Evidence is stamped only with the current frame ID and matching calibration ID.
- Separated positive-evidence confidence threshold (default 0.65, matching the mapper) from the existing 0.90 per-cell appearance/coverage threshold; added tests proving weak positives remain UNKNOWN and the empty-cell threshold is unchanged.
- Added board+bench mapping, unstable/low-confidence/unmapped candidate, duplicate-cell collision, and missing/mismatched calibration tests.
- This assembler is not yet connected to CaptureService or AgentFrameEncoder. It cannot infer occlusion; all scan results remain diagnostic-only and no action path consumes them.


### CI correction — positive evidence assembler visibility
- Exact-HEAD run `52895970644` compiled dependencies and reached Kotlin compilation, then failed on the expected visibility boundary: the public assembler API exposed `BoardUnitTemporalTracker.StableCandidate`, whose containing tracker is internal.
- Made the assembler internal to match the tracker visibility. No runtime logic or evidence threshold was changed. Re-run CI on the corrected HEAD.


## Session update — 2026-12-31 (bind stable candidates to exact capture frame)
- Exact-HEAD run `52896173742` for `319775b47b8d728dcf2cf53a5feb3941f58d9fdb` passed the full workflow, including Android tests/build, signing and package identity verification, and APK upload. Artifact ID `18301902690`, size 52,711,610 bytes, SHA-256 `c161786eba1aafaab5be8810c21ffd2c98f9a75c9a02124f5501803a48245583`.
- Tightened the temporal evidence contract: stable unit candidates now carry the ID of the exact frame in which they were most recently observed. The assembler rejects a candidate if that ID differs from the frame being scanned, preventing stale temporal state from being relabeled as current-frame evidence.
- CaptureService now supplies its MediaProjection frame ID to the tracker. Added a regression test for stale candidate/frame mismatch.
- This still does not publish board occupancy to GameObservation or enable actions. The next integration remains diagnostic-only until the target-device calibration and occlusion path are validated.


## Session update — 2026-12-31 (wire ground-point overlay into capture lifecycle)
- Added the new health-bar/cell pairing overlay as a mutually exclusive calibration surface in CaptureService.
- Added a floating-assistant entry for “棋子落点校准”; it requires recognition enabled and the target game foreground, uses the existing fresh three-frame capture history, and requires the authenticated geometry profile.
- Wired dismissal into screen-capture restart, assistant hide, other calibration overlays, recognition pause, capture release, and service destruction. Reset the temporal unit tracker when entering/leaving this calibration surface so pre-calibration detections cannot leak across the pause.
- The overlay only derives and securely stores the ground-point profile; it does not enable board occupancy publication or game actions. Exact-HEAD CI is required before treating the integration as build-valid.


## Session update — 2026-12-31 (connect ground-point mapping to same-frame scan)
- Exact-HEAD run `52897217397` for `364ae19d82a0fa8c0c075f8f50f48b4c9c30ee98` passed the full CI workflow, including APK signing and identity checks. Artifact `ChessCoach-debug`, ID `18301513396`, size 52,729,996 bytes, SHA-256 `922f6bd6c20739bfb6ecebf082c76af0771031d5ad772f0e2bffded86769959c`.
- CaptureService now loads the authenticated ground-point profile, detects health bars, obtains temporally stable candidates bound to the current capture frame ID, assembles unique cell evidence through the calibrated mapper, and passes that evidence into the same-frame 37-cell pixel scan.
- The scan still requires the separate trusted empty-appearance profile. Changed pixel appearance alone remains UNKNOWN. The positive confidence floor is 0.65 (matching the mapper) and is separate from the 0.90 empty/coverage threshold.
- Added a pipeline regression test for detector-range positive evidence. Updated classifier and calibration docs to reflect the now-connected diagnostic-only path.
- No occlusion producer exists; no scan result is published to GameObservation/AgentFrameEncoder or action execution. No target-device profile or real-game accuracy validation has been performed.
- Next: exact-HEAD CI; then inspect scan logs/diagnostic semantics and add a validated occlusion pathway before considering any agent observation integration.


### CI correction — separate occupied-cell coverage threshold
- Exact-HEAD run for `26fffc3dde51f57f5316708f2b634db0832b4aba` compiled the app and ran 367 unit tests; one new pipeline test exposed that `BoardFrameScanAssembler` and `BoardScanCoverageVerifier` still applied the 0.90 empty/coverage threshold to OCCUPIED results.
- Split coverage thresholds end-to-end: OCCUPIED requires the mapper-aligned 0.65 positive threshold; EMPTY continues to require 0.90. UNKNOWN/OCCLUDED remain incomplete. Added tests that 0.70 OCCUPIED passes, 0.64 OCCUPIED fails, and 0.70 EMPTY still fails.
- No threshold was relaxed for empty appearance or occlusion. Re-run full CI on corrected HEAD.


### Source review correction — threshold expression grouping
- Parenthesized the per-state threshold expression in `BoardFrameScanAssembler` so the confidence comparison is evaluated before the remaining Boolean eligibility checks. No threshold values or classification semantics changed.


## Session update — 2026-12-31 (ground-point tolerance hardening)
- Exact-HEAD run `52897978512` for `e397c6fc85d2565fdc113b983641d50521e59e2a` passed all CI steps, including the 367-test Android suite, APK build/signing/identity verification and artifact upload. Artifact ID `18301408987`, size 52,729,016 bytes, SHA-256 `692f77bf12ca93f8299944573f10ff6b63f3c101b06f52ff07c3da0ace1c8b32`.
- Tightened ground-point mapping calibration: derive X and Y tolerances independently from measured residuals, add a small 0.005 margin, and cap each by the matching geometry detection tolerance and an absolute 0.04 normalized maximum. The profile model and JSON codec enforce the same 0.04 ceiling.
- Added tests for independent axis tolerances and rejection of a loose mapping. This prevents one noisy axis from widening the other axis and reduces ambiguous neighboring-cell matches.
- Next: exact-HEAD CI; continue auditing capture/scan lifecycle and conservative handling of unknown/occluded cells.


## Session update — 2026-12-31 (capture resize temporal invalidation)
- Exact-HEAD run `52898352193` for `ced62bb1bec596a497ee926b779dfe234c457bad` passed all CI steps. Artifact `ChessCoach-debug`, ID `18302885640`, size 52,728,970 bytes, SHA-256 `79ea500c05e4a9bf82291a93cba3ff10397385f6b53310be890ab123262d9ace`.
- Lifecycle audit found display-size changes replaced ImageReader/VirtualDisplay surfaces but retained temporal unit/shop trackers and the latest agent observation. That could let evidence from the prior capture geometry influence the resized stream.
- On resize, now reset shop/unit temporal trackers and frame-change baseline, clear the latest agent frame, and reset board/shop diagnostic reason caches. This prevents cross-resolution temporal support and stale agent observations.
- Next: exact-HEAD CI; continue checking session/rotation invalidation and board scan's diagnostic-only boundary.


## Session update — 2026-12-31 (foreground and game-build temporal boundaries)
- Exact-HEAD run `52898821706` for `7bbeb4b9bf14c9cac87764f3ecc255904a879e01` passed the full CI workflow. Artifact ID `18302386969`, size 52,728,714 bytes, SHA-256 `e08142827faae2805a16d8d73591203a08df993e939ed0d28ecb16d406b8c7cf`.
- Tightened temporal evidence context: unit tracker history now resets on game-build changes; stable candidates carry their game build and the assembler rejects mismatches.
- When foreground state is not positively verified as the target game, or a shop/board calibration overlay is active, CaptureService now clears the latest agent frame and resets unit/shop/frame-change trackers. Board-unit detection and the 37-cell scan run only for a verified target-game foreground and current MediaProjection session. Local OCR fallback remains available under explicit consent, but it cannot generate board-cell evidence.
- Added regression tests for build-bound temporal support and stale-build candidate rejection.
- Next: exact-HEAD CI; then audit that no diagnostic-only board scan data can reach the agent observation/action path.


### Source review correction — verified-frame guard block structure
- While reviewing the foreground/build guard before CI, found the existing vision `try/catch` had remained nested inside the new `if` and would not correctly pair with its `else`. Moved the guard inside the existing vision `try` block.
- Updated the assembler test fixture for the new stable-candidate game-build field. No runtime policy changed.


## Session update — 2026-12-31 (audit agent observation boundary)
- Exact-HEAD run `52899400347` for `05f850ad3b743a49fbce49899dc085230a4a9146` passed full CI. Artifact `ChessCoach-debug`, ID `18302622860`, size 52,728,458 bytes, SHA-256 `f7341a34465c6999996d9629a743335cb66f7054e9316abc0fae128a04478e43`.
- Audited CaptureService's actual AgentFrameEncoder call and AgentFrameBridge: the new 37-cell scan result is local diagnostic data only and is not passed into GameObservation.board. The existing board observation adapter is a separate portrait-identity path requiring verified FrameBoardEvidence.
- Added an explicit code comment and documentation boundary to prevent accidental publication of occupancy-only evidence as champion identity or actionable board state.
- Next: exact-HEAD CI; continue toward robust board observation only after on-device calibration and a validated occlusion/unknown-state strategy.


## Session update — 2026-12-31 (capture-session publication race)
- Exact-HEAD run `52899816464` for `6713565ae19488136991b2b2e5735958c11bb142` passed full CI. Artifact ID `18302463215`, size 52,728,408 bytes, SHA-256 `e54bdf4d30d1f9d84584449cd55b1c19675072c7f15471ea010116e7ce9bf332`.
- Concurrency audit found the publication gate serialized recognition pause and foreground checks, but did not bind a late OCR result to the MediaProjection capture session that produced it. An old OCR coroutine could theoretically finish after a new capture session re-enabled the gate.
- CaptureService now drops a frame if its capture-session ID is already stale before encoding, and rechecks session identity inside the publication gate's synchronized foreground callback. The gate rejects with `capture_session_not_current` and clears the latest frame.
- Added a regression test proving a session-mismatch publication is rejected and cleared.
- Next: exact-HEAD CI; continue reviewing action/observation lifecycle races and stale-frame invalidation.


## Session update — 2026-12-31 (capture-time foreground provenance)
- Exact-HEAD run `52900205072` for `bd77e3c7eb3d13fbbeb737d771f2c98a396eae01` passed all CI steps. Artifact ID `18303372375`, size 52,728,404 bytes, SHA-256 `e355fe73cbe8b66ecb95ff95a28fa26030d9ab4a323e0f41cd583bea4d0355f0`.
- A further publication race remained: local OCR fallback is permitted when Accessibility foreground state is unavailable, and foreground could become verified before the OCR result publishes. Without preserving capture-time foreground status, an old screenshot could be upgraded retroactively.
- The publication gate now rejects any frame whose capture-time foreground status was not `target_game_foreground`, even if the app returns to the game before publication. Local OCR fallback remains diagnostic-only and cannot publish a cloud agent frame.
- Added a regression test for capture-time foreground provenance.
- Next: exact-HEAD CI; then continue action/observation freshness audit.


## Session update — 2026-12-31 (bind one-step agent cycle to capture session)
- Exact-HEAD run `52900532437` for `b706b8b4a6e2cb0701a81f2ee42c8ad19b338e2c` passed full CI. Artifact ID `18302503210`, size 52,728,424 bytes, SHA-256 `617297b635c0b7c33b81caa33b000133b35861ff74e42fbbfe95d5cc87ce602e`.
- Audit of the currently standalone `SingleStepAgentCoordinator` found its precondition gate checked frame freshness and frame ID but did not bind the whole cloud-decision/execution/verification cycle to one MediaProjection capture session. A delayed cloud response could theoretically outlive a session restart.
- CapturedAgentFrame now carries a required capture-session ID; the coordinator requires the current session to match after capture, after cloud decision, immediately before execution, after execution, and after verification capture. The action executor receives the session ID so a future Android executor can enforce it during gesture dispatch.
- Added tests for session changes during cloud decision and during execution. This coordinator remains standalone and is not yet wired into CaptureService.
- Next: exact-HEAD CI; continue runtime lifecycle and action-precondition audits before integrating the one-step coordinator.

- Completed all standalone coordinator fixtures with the required current capture-session supplier and removed the duplicate named argument. Verified each of the eight constructor call sites now supplies exactly one session source.


## Session update — 2026-12-31 (cross-conversation consolidated handoff)
- User requested a consolidated recovery of prior conversations and work progress after subscribing to Plus. Added PROJECT_HANDOFF_ZH.md as a concise Chinese master index of project direction, decisions, historical evidence, current module status, verification limitations, and prioritized next steps. This is a summary of accessible records, not a verbatim full account chat export. Historical WORKLOG entries remain intact.
- Reconciled actual branch HEAD before this documentation checkpoint: `51bb60396a6fe9e90b37185458373e72c54a31d2`. Exact-source CI `52901074932` completed FAILURE at `:app:compileDebugKotlin`, job `163775791754`; no artifacts. Log confirms AgentFrameBridge.kt:251 missing captureSessionId and CalibratedShopGestureExecutor.kt:94/101 not implementing the new AgentActionExecutor.execute signature. Python, gateway, model verification and signing setup passed; APK signing/identity check/upload were skipped. The preceding `6085153` run was cancelled. Do not distribute an APK for either SHA.
- Last independently verified successful full CI remains `52900532437` for `b706b8b4a6e2cb0701a81f2ee42c8ad19b338e2c`; artifact `ChessCoach-debug` ID `18302503210`, 52,728,424 bytes, ZIP SHA-256 `617297b635c0b7c33b81caa33b000133b35861ff74e42fbbfe95d5cc87ce602e`, non-expired at check. No new real-device evidence or full automation result.
- Next work starts with fixing the source interface mismatch, auditing all call sites and retaining fail-closed session provenance, then exact-HEAD CI. No production code changed during this handoff consolidation. No additional user device test requested.

## 2026-12-31 — Repair capture-session interfaces and reject expired queued taps
- Starting HEAD 00a6019d85b749d4ba234865e38241f9f8fe46d0. Run 52966334494 failed in compileDebugKotlin with the two interface mismatches from 52901074932. No APK was produced.
- CaptureService now passes the original ImageReader session through AgentFrameEncoder to CapturedAgentFrame. Blank session IDs are rejected. CalibratedShopGestureExecutor takes the new execute argument and a mandatory live session supplier. The Android main-thread callback checks session, coroutine cancellation, age, service instance and automation enablement again just before dispatch.
- Added JVM tests for blank/missing/changed sessions, restart during calibration checks and a mismatched verification frame. The coordinator remains standalone. No user gesture or cloud integration was enabled.
- Verified the 242-frame recording archive 18205172072 against its SHA-256 for offline investigation. Full CI and artifact checks follow this commit. No phone test requested.

## 2026-12-31 — Mobile numeric HUD, first video regression checkpoint
- Recovered branch HEAD ec48889c36c1aea767df3bcb7bde39b04e782e5e. Push CI 52967446388 / job 163994919252 succeeded, including 32 tooling tests, 9 gateway tests, testDebugUnitTest, APK build, package and signing verification. ChessCoach-debug 18329344625, 52,728,473 bytes, ZIP SHA-256 632f8dee20a9f65f92c0ff5029e0e05e1583c31e7273e8db72733f86100dce8b, 0.4.22 (26), nonexpired at check. This resolves the earlier compile failure.
- Verified and inspected recording archives 18205172072 and 18160810197. The phone UI displays unlabelled gold next to a coin at bottom right, level in the lower-left badge, XP as a fraction above the purchase control. The purchase cost and adjacent player HP are distinct. The labelled-only parser misses these counters.
- Added MobileHudReader (pure Java, same ARGB input as the Android pipeline) and tools/hud with handwritten numeric labels and a repeatable scorer. Local JVM replay of 242 JPEGs at both 1600×720 and bilinear 1280×576 gave the same counts at each size. Gold 185/188, level and whole XP each 193/194, large-ring HP candidate 167/167, no wrong numbers or emissions on labelled hidden regions. All three economy counters correct together on 185/188, or 170/173 excluding the 16 prototype frames. Adjacent samples from one recording, not a device accuracy claim.
- Added a separate least-privilege video sweep workflow for the pinned recording and 113 timestamps outside those windows. Its results and Android CI still need verification. No screenshots or tokens committed. No trusted HUD state, agent or gesture behavior changed yet. Next integrate pixel candidates with same-frame OCR, preserve conflict rejection and report diagnostics without raw text.

## 2026-12-31 — Whole recording check and Android HUD integration
- Rechecked 3babc9cd2ae8b71a47620bd31d5401ddd99e4ca5. Android run 52969766183 passed (job 164002582274, 32 tools + 9 gateway tests, testDebugUnitTest, build/signing/identity/upload). Artifact ChessCoach-debug 18332456047, 52,734,508 bytes, ZIP SHA-256 5c0a21a667dd7e821f78fde7c96b95ce71bb79801a78c8e7111a42ba761ea271. It does not yet include the following service hookup.
- Replay 52969766382 / job 164002581938 succeeded on the SHA-256-pinned original Release. Of 1,933 frames sampled at 1 Hz, 1,503 had all three economy candidates, 1,575 gold, 1,670 level, 1,592 XP, 1,198 yellow-ring HP. These are coverage counts including downtime. Among 113 separately hand-labelled timestamps outside the training windows the Java reader got gold 92/95, level 99/101, XP 95/97, ring HP 63/66, complete economy 88/91, no observed wrong or spurious values. The remaining readable fields were missed. Neither number measures Android screen capture or OCR agreement.
- Hooked the reader to the local capture buffer. Unlabelled economy fields require same-frame native or 2x OCR, stage and purchase-button context, position, valid confidence and exact text agreement. No confidence is assigned by the pixel classifier. Ring HP remains a separate local candidate. Explicit labels no longer accept purchase prices, descriptions or ambiguous counters. Safe journal records changing availability flags only, local history now uses the same values and capture time as the encoder.
- Prevented consumption of change hashes during the 1.2 s OCR cooldown, added three small counter regions and reset timing on resume/resize. An invalid shop frame, build or profile can no longer confirm an in-game screen when the HUD is unknown. Added JVM regressions. Incremented to 0.4.23 (27) with matching CI identity check and JVM test totals.
- Follow up with exact-commit Android CI and test targeted OCR of small counters. No new phone or action verification. No change to gesture opt-in or the cloud runtime.

## 2026-12-31 — Confirm Android integration and start small-text model evaluation
- Verified HEAD 464f65a71c5e7be3f4b91058a9b7f394a1de9f64 and successful Android run 52970536030 / job 164005139163. All 390 JVM tests passed (0 skipped), along with 32 tooling and 9 gateway tests. Package com.chesscoach 0.4.23 (27) passed signing and identity checks. Nonexpired ChessCoach-debug 18331417950, 52,744,619 bytes, ZIP SHA-256 f63d0e07c0c17167108cf8f78af3f48fe3ab5047ec6f5bc9e67ae825f19638f6.
- Added shared source-pixel rectangles for four tiny controls and an offline single-line PP-OCRv6 comparison step after the pinned video sweep. Only labelled samples with a pixel candidate get temporary crops inside the runner. The workflow publishes no images or raw model text. Locally compiled the Java tools and syntax-checked the evaluator. The new OCR evaluation and crop tests still require CI.
- Next evaluate the actual agreement rate, then wire bounded recognition-only retries to the existing engine. The APK above uses full-screen OCR for corroboration, so pixel-reader numbers do not measure live coverage. Still no phone test requested.

## 2026-12-31 — Bound recognition-only counter retries and drop late frames
- Checked f2de795da541561ffa6b693a792bc555435537bd. Android CI 52971002578 / job 164006685779 passed (392 JVM tests, none skipped, 32 tooling and 9 gateway tests). Persistent certificate and com.chesscoach 0.4.23 (27) verified. ChessCoach-debug 18332496420, 52,744,736 bytes, ZIP SHA-256 6cb358b49023dac8c4b4051b5139b9728667471e650ab99f310c5d450aa120ca. The independent replay 52971002475 was still running at this checkpoint.
- Added a single-line path to the existing in-memory PP-OCRv6 recognition session and bounded retry planner. On a reliable stage it reads only missing fields on the original bitmap, reprojects boxes for a 2x OCR result, keeps disagreement unknown, and never feeds crop text into the shop pipeline. Bad marker, cancellation, pause, wrong session, unsupported scale or a late frame stop the optional work. New crops stop starting at 200 ms of extra work or after 1,150 ms capture age. This is a scheduling budget, not a hard interrupt of a running native call.
- Serialize ORT inference and teardown, recycle crops and release native Mats. Do not encode if original focus was unverified or age exceeded 1,500 ms. Recheck age inside publication lock. The safe journal now includes frameAgeMs on publication or rejection. Six JVM tests cover missing-only retries, scaled boxes, confidence, cutoff, cancellation and conflict preservation.
- Next verify exact-HEAD build and the desktop PP-OCRv6 comparison, document gaps and confirm the archive. Device timing, actual focus and verified player identity are still open. Do not enable gestures from video or local candidates.


## 2026-12-31 — Counter retry build verification
- Verified source HEAD `c2cfa877a6c99026a52eaaa0c76389ef755c7f3e`: Android run `52971514617`, job `164008393434`, completed successfully. All listed build steps, model verification, signing and app identity verification passed.
- Confirmed nonexpired `ChessCoach-debug` artifact `18332996075`, 52,761,702 bytes, ZIP SHA-256 `96625e4285f1af2ca0a074578686da014c0ac7acedac65da2e33c93a467435bb`. This is CI evidence only; no new device test or live OCR accuracy claim.
- No production code changed in this checkpoint. Next: inspect desktop OCR comparison results and assess crop agreement and missed fields before further recognition changes. Preserve the diagnostic/action boundary.


## 2026-12-31 — Desktop OCR replay verification
- Recovered completed replay run `52971002475`, job `164006685714`, source `f2de795da541561ffa6b693a792bc555435537bd`. Both pinned recording sweep and PP-OCRv6 single-line evaluation succeeded. No artifacts published by replay workflow.
- Actual job log: PURCHASE 94/99 agree, 5 disagree; GOLD 91/92 agree, 1 uncertain; LEVEL 99/99 agree; XP 95/95 agree; marker plus all economy counters 87/91. These are offline conditional crop agreement counts, not independent live Android accuracy. The 1 Hz sweep reproduced 1933 frames and 1503 complete economy candidates.
- Purchase marker disagreement is the largest observed crop agreement gap; next inspect marker crop/preprocessing and compare bounded alternatives offline before changing runtime gating. Preserve unknown on disagreement. No production code changed in this checkpoint; no new device validation. Do not infer the interrupted model's unsaved work.


## 2026-12-31 — Offline purchase marker preprocessing experiment
- Commit `6f2b2eaa0be91b0ac0174e35e5d776798736a34a` extends tools/hud/score_ocr.py with three independent offline marker variants: replicated 2-pixel border, grayscale CLAHE and grayscale only. Logs aggregate agreement, uncertainty, disagreement, baseline rescues and regressions at the unchanged 0.90 confidence floor. Rejects unreadable crops explicitly.
- Baseline and runtime behavior unchanged. This is an exploratory comparison on existing labelled samples, not independent validation; no variant selected or deployed. CI/replay results pending. Next verify replay workflow trigger and inspect results; validate any promising variant on held-out samples before runtime integration.


## 2026-12-31 — Marker experiment results and handoff refresh
- Replay 52973106994 / job 164013663212 succeeded. Baseline 94/99; replicated border 94/99; grayscale CLAHE 95/99 (one rescue, no observed regression); grayscale 94/99 (one uncertain, four disagreements). Joint baseline 87/91. No runtime change justified by a single rescue on reused samples; retain original gate and evaluate independent samples before adopting CLAHE.
- Handoff document refreshed in ae9ce93f49a339fa42412c4744c027271cb9681d. Android run 52973122376 cancelled; subsequent 52973445474 failed at WORKLOG freshness before compilation because the handoff-only commit did not update WORKLOG. This checkpoint updates WORKLOG; verify the next exact-HEAD run. Last verified APK remains artifact 18332996075. No new device evidence or production code changes.


## 2026-12-31 — Board occlusion conflict regression
- Read actual BoardFrameScanAssembler and existing tests. Existing assembler already converts explicit occlusion and duplicate assessments to UNKNOWN. Added regression in 399ad765c23c4e700f5e4060ca8041784f248ee3 covering conflicting EMPTY/OCCLUDED evidence at first/last board and bench cells in both input orders, asserting incomplete coverage, UNKNOWN and zero confidence.
- Test-only change; no runtime occlusion producer or device validation. CI pending. Next inspect upstream pixel evidence producer rather than duplicate existing assembler safeguards.


## 2026-12-31 — Cell sampling guard
- Runtime diagnostic classifier commit 96ee3cbaef7d9ca098ebf3245fb3bbcf81efcd07 requires a non-null sampled patch before accepting positive occupied evidence. Added regression using an aspect-compatible 4x2 frame with unsampleable ROI and strong positive evidence; expected UNKNOWN, zero confidence. CI pending. No live accuracy claim or action enablement.

## 2027-01-01 — 中断恢复与交接规范
- 对比 ae9ce93f 至 a496fb6a0b918fc661a7e72a57d077378c4decea 共 6 个提交，净变更为日志、像素分类器及两份测试。399ad765 冲突回归、96ee3cba 采样保护已有记录，补记测试 f60dff59924d1cc29aad24745989581e1d540f9b。未发现其他遗漏的源码净变更，无法将提交归因到特定 24 分 35 秒，旧会话未保存内容未知。
- 基线构建 52981845587 / job 164042694011 核对检出 SHA、gradle testDebugUnitTest assembleDebug 成功、签名及上传通过，ChessCoach-debug 18336334222 未过期。录像 52973106994 的结论见前文。新增 AGENTS.md 长期规范，交接摘要置顶。下一步复现局部像素变化误判空格，真机未验。

## 2027-01-01 — 棋盘及备战席局部变化保护
- 基线 e8146ad4157a4d721299d01d31b6745a35a64a20。单块灰度 96→128，局部差 0.12549，整格相似度仍达 0.92157，旧规则可误报 EMPTY。保留原占用判断，只有空格分支增加逐块 RGB 平均差检查，超限降为 UNKNOWN、置信度 0。多帧校准也按稳定阈值检查每个子块。
- 新增 4 项回归，覆盖首尾棋盘及备战席各 16 个子块、占用冲突、微小漂移与瞬时校准干扰。提交时已核算合成输入，待同 SHA 的 gradle testDebugUnitTest assembleDebug、签名和产物核查。
- 未验证实机，不是遮挡或身份检测。光效可能增加未知格。下一步用带独立标注的回放比较误空与未知率，缺样本先补跨分辨率回归。

## 2027-01-01 — 相邻子块与分辨率回归
- 文档 CI 53009704246 取消，随后的 c0d26165b4628cfa70b354ad47ff43137fd48148 构建 53009823044 成功，JVM 404 项无失败、错误或跳过，签名通过，APK 18349235356。
- 独立几何模拟按测试的 7×6 布局取 37 格，640×288、1280×576、2560×1152 灰底 96 加 32 灰度。每格 16 处对齐变化均拦截，但向右下偏移半子块的 9 处变化全部漏过（999 个合成例）。增加滑动 2×2 区域检查，扣除其余 12 块估计的三份背景差，均匀漂移只计一次。模拟复查拦截 1776 个对齐和 999 个偏移样例。以上为合成数值实验。
- 补 2 项 JVM 回归，含三种实际采集尺寸的 27 个跨界位置、均匀漂移与分散噪声。提交时待本次 Actions 验证。下一步收集独立标注的逐格空/占用/遮挡样本，分别统计误空和未知率，关注动画光效引起的过度拒绝。未改变动作许可。

## 2027-01-01 — 验证交接
- 已核对 fa5865839443d403e05f8b6c979e20bb608dd0f5 的 Actions 53010270803 / job 164138067865。JVM 406，失败、错误、跳过均为 0。另两组 Python 测试 32 和 9 项通过。APK 签名和身份校验通过，ChessCoach-debug 18348875774（52,761,128 字节，核对时未过期）。
- 仅回填文档。分类器仍有冗余条件警告。下一步对齐独立逐格标注与同设备空格参考，比较修改前后误空格、未知格比例，未完成真机验证。交接时先核对最新 HEAD 与本源码 SHA 的差异。

## 2027-01-01 — 逐格录像回放
- 接手 20b60749556c09bc43f87e65951b33fe6188be65，仅比 fa586583 多交接文档。53010666177 成功，JVM 406 项全过，Python 32+9，签名通过，APK 18349020819。无本地检出。
- 校验 18164487414 归档 SHA 后目视标注，修订末行目测位置。新增 tools/board/replay_empty.py，已在本地跑完 16 帧三种分辨率。每种均为真空 90/131 判空，有单位 0/99、面板遮挡 0/8 判空，局部保护没有新增未知。单场局部样本，不能推断线上准确率。
- 备战席索引 6 改用三帧中位数多认 9 例，属事后探索。下一步用保留帧和同组均值对照。未改 Android，提交时 CI 待验。

## 2027-01-01 — 空格校准参考值自检
- ea49d1cc / 53021593331 验证成功，406 项 JVM，签名通过，APK 18352802413。独立校验归档 18205172072 后运行 compare_bench_reference.py，三种分辨率下保留窗口第七槽真空 8 例，单帧/均值/中位数各命中 0/1/8。4 个异主题有单位和 4 个过渡画面均无判空。只对比参考值，跨窗口帧不满足真实校准要求。
- 发现均值可能认不回任何原始空格。Android 先执行原稳定检查，保留能认回严格多数的均值，否则要求中位数也通过所有帧稳定性和多数检查，仍失败则拒绝校准。共享运行时判空函数。新增三项测试覆盖顺序、稳定性、保留均值与平分拒绝。未改自动操作权限。
- 待本提交 CI，关注更严格自检造成重试。下一项检查横屏棋盘校准面板遮挡。真机未验。

## 2027-01-01 — 校准控制区与截图分离
- 7e0bae7c / 53022110108，JVM 409 项通过，Python 32+9，签名和上传成功，APK 18352894848。仍无设备证据。
- 原商店上下按钮和三种棋盘校准顶部面板覆盖预览。改用共享 CalibrationWindow，横屏控件靠侧，竖屏在下，区域可滚动。商店按钮纵排，图片绘制和触摸继续共用局部坐标。保留三帧确认、校准安全存储和防黑屏检查。
- 新增五组窗口尺寸和 45 处归一化坐标回归，提交时待 CI。窗口测试只验证几何，不代替设备触摸、字体缩放、旋转与重新采集。后续重点核验小屏点选和校准入口可用性。未启用实战自动操作。

## 2027-01-01 — 校准开发交接
- 275d094c8d29c04c1a44e1fa271fdbc3b607d5db / 53022625068 / job 164179299378，核对检出提交，JVM 410 项无失败、错误或跳过，Python 32+9 通过，APK 身份签名和上传通过，ChessCoach-debug 18352999802（52,760,911 字节）。源码、测试、回放脚本与记录已回读一致。本次只更新交接。
- 续接先比较 HEAD 与上述版本。实机重点核对横屏上方商店五槽与棋盘首行可点、竖屏控制区滚动、大字体、退出重开和旋转。预览缩小可能降低手指精度。空格参考自检可能增加重试。录像回放没有验证全盘识别、身份或自动操作。

## 2027-01-01 — 宽屏棋子血条分段复核
- a34af5a1 仅回填文档。53022990879 成功，JVM 410、Python 32+9，签名通过，APK 18354520620。CaptureService 仍仅把棋盘结果用于诊断。
- 浅色背景和压缩边框导致可见条被玩家条过滤。BoardUnitVision 新增受宽屏、尺寸、三边框和内部刻度约束的补充检测，保留原规则及未知区域/星级。增加三项 JVM 测试和尺寸溢出防护。
- 已运行 replay_unit_bars.py，归档 18205172072 校验通过。7 帧 66 个绿色单位条，1600/1280/640 宽分别从 11/3/0 提升到 61/62/24，未匹配候选 0。单场离线 Python 模拟，不能推断身份或实机精度。提交时 CI 待查。下一步核对跨帧重复与歧义处理。

## 2027-01-01 — 跨帧证据去重和同会话匹配
- 0577e9b4 / 53024129577 成功，413 项 JVM 与 41 项 Python 全过，签名通过，APK 18354480992。replay_unit_bars.py 另加取整采样模式，模拟 1600 输入到 1280 的候选匹配 13→60/66，到 640 为 26→54/66。保留双线性结果，不作为实机精度。
- CaptureService 改用采集时间和会话 ID。BoardUnitTemporalTracker 清理过期观测，窗口内同帧或同时间不重复计票，会话切换重建支持，只用双向唯一匹配，避免邻近两条复用同一条旧证据。5 项新测试。密集阵容可能更多未知，未接入动作。提交时 CI 待核。
- 下一步核对候选置信度、落点映射与占格阈值。未进行真机验证。

## 2027-01-01 — 血条评分和落点联调
- 1926bf38 / 53024633892 成功，418 JVM 和 41 Python 全过，签名通过，APK 18354842025。
- 原宽屏评分最高 0.5525，永远达不到 0.65。只对通过完整结构检查的分段条使用填充率和行覆盖率较小值，封顶 0.85，保留映射门槛。几何评分不代表身份概率。增加 aboveMappingFloor 日志与从像素、跨帧、映射到 37 格冲突和占用的合成测试。
- 本地 Python 回放取整采样 1280 宽，66 条中命中 60，59 达单帧分数门槛，未验证实机。下一步比较真实多帧匹配及误报。提交时 CI 待验。

## 2027-01-01 — 占格联调验证
- 7f0094ccb526af31a108b03d32fccddbc4a4695c，53025005971 / 164187209957，419 JVM 无失败错误跳过、Python 32+9、签名上传通过，APK 18354951181。合成占格与空格冲突测试通过。
- 归档 18205172072，临时 Python 模拟 1280 宽取整采样，按窗口重置，当前与前两帧双向唯一匹配。11m07、11m24、18m23、29m38 各窗口得到支持/当前达标次数分别 125/139、118/131、142/164、125/142。21m04 的 32 帧无达标候选。无逐帧真值，不能推断准确率。下一步检查错配和身份模板，未启用实战动作。

## 2027-01-01 — 身份模板与单候选歧义
- 98998e99 仅更新交接，53025395752 通过，419 JVM、41 Python，签名通过。解包 18353688977 发现视觉清单 assets=[]，无已核验模板，不可宣称能识别棋子身份。
- ChampionPortraitMatcher 在截取 topK 前计算不同身份间真实分差，缺少可用模板时跳过描述符计算，防尺寸溢出。新增 3 项回归，提交时 CI 待验。
- 下一步核实录像身份标签及授权素材并留帧验证。未修改动作或身份阈值。

## 2027-01-01 — 上方商店独立帧验证
- ec7e77c6 / 53025935877，422 JVM 和 41 Python 通过，签名通过，APK 18355028090。目视核对 18164487414 的 18m23-18m30 帧 02–04，贾克斯2、奇亚娜2、佛耶戈3、巴德3、阿萝拉4 与候选目录一致。商店卡面不能当棋盘外观模板。
- 商店改用采集时间和会话，窗口内去重，剔除过期支持。新增手工标签位置及过期测试，未测实际 OCR。提交时 CI 待验。下一步对照真实 OCR 和部分售空行。

## 2027-01-01 — 手动单次试购
- c1bd3343 / 53027358982，424 JVM、41 Python 通过，签名通过，18355771110。此前缺少悬浮窗试购入口。
- 试购第一格需新鲜已发布画面、可靠阶段和金币、已验证完整五槽、第一格精确文字、同一报价二次确认与独立新帧。确认后锁定，暂停识别重置。仅 Android 回调和后续金币变化，不能证明已持有。未接自动刷新或经验。提交时待 CI，未真机验证。仅限获准的测试环境。

## 2027-01-01 — 6% 额度交班
- 8a3bad0e / 53030389961 Python 32+9 通过，Kotlin 编译在 CaptureService.kt:1071 失败，无 APK。本次将回调 Toast 上下文改成 this@CaptureService。查本提交 Actions 验证修复。
- Dot 接手核对 HEAD、测试、签名、APK，优先复核试购前台、暂停、遮挡、重入和超时保护，再查 SHOP_TRIAL。未实测，金币差额不能证明持有，不能开启连续动作。无需用户转述技术细节。

## 2027-01-01 — Dot takeover, verified baseline and trial/recognition guards
- Recovered AGENTS.md, handoff and log tail; branch HEAD e3481f78743bd36db5c313f6f585a4cc5aea24b4. Exact SHA Android CI 53030645025 / job 164205927558 completed SUCCESS: 427 JVM, 32+9 Python tests; package com.chesscoach 0.4.23 (27), persistent signing and artifact upload verified. Nonexpired ChessCoach-debug artifact 18355474195, 52,775,113 bytes, ZIP SHA-256 95f30de381c148c23987f32d2bb30842b75b0d047bc4db08b492f50a8c609523. This verifies build only, no actual purchase or device result.
- Trial: bind both confirmations to the same stage and recognition generation, invalidate outstanding reviews on overlay collapse/hide, calibration, resize, pause/release, and reject pre-generation OCR and unpublished frames. Use explicit dispatch owner; late callbacks/timeouts cannot disable a later trial in the same service. Stop on timeout; no retry. Request bounded fresh frames while awaiting double confirmation or gold verification (existing OCR cooldown remains).
- Post-gesture evidence: require new published, fresh capture after Android completion in the same capture session/stage. Distinguish exact purchase-price debit from unrelated changes; neither establishes champion ownership. Changed stage/session or timeout remains unknown. No new action type, cloud dispatch or automated loop.
- Shop OCR: only whole normalized labels are exact. Reject multiple distinct identities / normalized collisions; unique embedded alias remains diagnostic-only below verified shop confidence. Audited 94 canonical S19 names with no normalization collisions or containment across identities. Added three synthetic tests, not actual OCR accuracy.
- Board identity: reject clipped body crops at frame edges instead of stretching a partial body to a full template; avoid copying body crops when no templates; guard size multiplication. Two synthetic regressions including matching the previously clipped fragment. Manifest remains empty; no true identity improvement claimed.
- Added three ShopTrial regressions for invalidation, missing quote, exact-cost vs unrelated/stale/context-changed gold evidence. All new code/tests await exact-HEAD CI. Next: verify CI/Android tests and artifact, review actual device verification constraints and independently validated partial-shop/identity evidence. No device test requested yet; only authorized test environments.

## 2027-01-01 — Trial hardening verification and partial shop label coverage
- Verified exact source faa52d8faf87865f240ac1656f0fd0629d46199d: Android 53031643412 / job 164209262478 success, 435 JVM tests (0 failures), Python 32+9, package 0.4.23 (27), persistent signature and upload confirmed. Nonexpired ChessCoach-debug 18356323398, 52,777,373 bytes, ZIP SHA-256 a9dfd6c1ecc8c2cb04eb2bcca7a1936c947994a9b26fa0da4b859549f5b1eabe. No phone test.
- Added calibrated per-slot name coverage independent of full row detection: exact/weak/ambiguous/unrendered/no-label. Missing OCR never means sold-out or owned. Reject wrong build/aspect, invalid geometry, ambiguous slot association and non-finite/out-of-frame OCR.
- The test purchase now requires all five exact names to agree with prior verified shop evidence, and both confirmation presses must agree on the entire quote, not simply the first slot. After a cost-matching fresh debit, distinguish no first label with four unchanged exact names from a still-visible original label or inconclusive evidence. This is local diagnostic only and cannot prove a purchase. No other action permitted, no retry.
- Added four coverage tests and one OCR bounds/confidence test; existing fixture now includes five-card quote plus change-of-other-slot regression. CI pending for this source. Next verify exact SHA; investigate verified ownership/board identity with nonredistributed samples and device calibration, not assume a missing label is an empty or purchased slot.

## 2027-01-01 — Partial coverage verified; real purchase replay and window occlusion guard
- Verified e72753cedde78b362bbb8faafcde5c1ca318c0f7 / CI 53032197296 / job 164211112881: 440 JVM (0 failures/errors/skips), Python 32+9, package 0.4.23 (27), signing and upload passed. Nonexpired ChessCoach-debug 18356348765, 52,786,573 bytes, ZIP SHA-256 3b93718931b5b188befc8f07c446c85a213640c4878e37fa8b5f0054d34f51ec.
- Independently downloaded and verified existing user recording archive 18164487414 against SHA-256 8769df76f4a409942950391451275853adaa4444b1a67375d5a1627e447cdf5c. Visually inspected frames 04–06 of 18m23–18m30: 4th shop card 巴德 costs 3, touch visible in frame 04 (~18:24.5), gold 60→57 and a visually matching horn-bearing red unit appears at a previously empty bench location in frame 05/06. Strong candidate purchase evidence, not an independent identity label or current phone trial.
- Added and ran tools/board/replay_purchase_identity.py on pinned archive, including 1600/1280/640 floor sampling. Offline bar probe found 16/16,14/16,7/16 selected anchors; reference missing automatically at both downscaled sizes. With native-anchored crops, single appearance template at current 0.94 threshold matches only 4/10 visually same-appearance examples (same slot), 0/5 visually different. Removing bar does not improve aggregate; 2-location exploratory prototypes (excluding second reference) improve 4/9→6/9, 0/5 visually distinct in all three sizes. One sequence with weak labels, no threshold change or template shipment. No source images committed. Next obtain more independent, explicitly identified samples across star/position/theme, assess detector and descriptor separately.
- Added best-effort interactive window occlusion guard to manual trial before and at queued dispatch: requires target application bounds containing point, rejects missing/duplicate bounds evidence or competing higher/same-layer windows that overlap or have unusable bounds. Existing overlay/aspect/freshness checks remain. Android windows may omit overlays; still need device testing. Three synthetic window regressions, new code pending exact-HEAD CI, no added action permission or automatic loop.

## 2027-01-01 — Occlusion guard verified and downscale divider recovery
- Verified 36ee4b29705c180fa936020968973f04af6162cb / CI 53032886695 / job 164213395025 success: 443 JVM (zero failures/errors/skips), Python 32+9, persistent signing, package com.chesscoach 0.4.23 (27), upload passed. Unexpired ChessCoach-debug 18357916364, 52,792,515 bytes, ZIP SHA-256 458fa19f3409be272fb26ef793847117d82135ef2d75910eaec2abd698d8e529. No device trial.
- Recovered the expanded 242-frame archive 18205172072 (SHA-256 66cc00cc52d77dafee74e46803df59f94f12956e1769b8fbfafa914744134fe9). On the native purchase reference the source divider is clearly visible but 1280 floor resize retains 3/4 pixels at max RGB 150–152: previous strict <150 divider test rejects that bar despite full three borders. At 640 the divider vanishes entirely; still UNKNOWN.
- Executed tools/board/replay_divider_threshold.py with thresholds 150/155/160/165. In prior 66 labeled green bars, 1600/1280 accepted at score>=.65 remained 59/66 and unmatched 0 under all variants; 640 51→52 with 155, unmatched 0. On separate selected 16 appearance trace anchors (same user match), 1280 14→16 with reference recovered, 640 7→9 but reference still missing, 1600 16/16 unchanged. Exploratory offline mirror, no general accuracy claim.
- Set only dark divider threshold 150→155 (smallest tested rescue); retain size, dark frame, left border, fill and segmented-flank checks. Still diagnostic geometry, no identity or authorization threshold change. One JVM regression tests anti-aliased divider intensity 152, rejects 155, missing border and uninterrupted fill. Updated Python mirror default; purchase identity historical replay explicitly pins 150 to reproduce previous measurements.
- Added docs/SINGLE_SHOP_TRIAL_TEST_ZH.md for a concentrated authorized device safety test (not requested immediately). No raw game images or user identifiers committed. Next verify new exact-HEAD JVM/CI/APK, then independently label additional identity samples and verify capture timing and possession evidence. No continuous automation enabled.

## 2027-01-01 — Divider fix verified; bounded diagnostic bench delta after trial
- Verified 5be4e767a78ae535b93ba9fad1fd19a657107efc / CI 53033283686 / job 164214726549: 444 JVM (0 failures/errors/skips), 32+9 Python tests, persistent signing and APK identity com.chesscoach 0.4.23 (27) passed. Nonexpired artifact 18357423171, 52,792,123 bytes, ZIP SHA-256 8017bb65c00a2746ec0661ca8e496ff27bc21a37c11e7519a1369f7e7c62d680. No real device verification.
- Added optional same-frame bench diagnostic snapshots only around an explicit trial. Requires verified geometry and ground profile, empty reference identity, exactly nine independently classified bench slots at existing confidence floors, same capture provenance, same profile, distinct increasing frames. Compare EMPTY→OCCUPIED single addition, unchanged, other change, or inconclusive. No identity assigned and no use for action permission or cloud observations.
- After a fresh same-stage exact-price debit, if there was a complete pre-tap bench snapshot but the post-tap evidence is incomplete or unchanged, wait within the existing bounded 5-second verification window for a possible new occupant; never issue another tap. Record SHOP_TRIAL_BENCH state as diagnostic only. Unrelated debit/stage change or timeout stays unknown, and a single new occupied cell is not proof of acquired champion. Added three pure JVM regressions and updated the device test checklist. New source CI pending.
- Next verify CI and APK; further identity work needs independent labeled appearance tracks and explicit verification of possession. No request for device test yet.

## 2027-01-01 — Bench diagnostics verified, second identity trace and shop OCR replay
- Verified 7b4b86cab83373a43679908a321be3564ef09956 / 53033723573 / job 164216179321 success: 447 JVM (0 failures/errors/skips), Python 32+9, com.chesscoach 0.4.23 (27), fixed signing and upload. Artifact 18357832709, 52,793,698 bytes, ZIP SHA-256 1ec66602e662c854183caca1acdf0979a2f592e98b11e978464f44715bfe0da3, nonexpired. No phone test.
- Visually confirmed second appearance anchor in the same pinned 18164487414 recording: 11m07–11m13 frame12 shows highlighted red/white unit with wearer tooltip 加里奥; preceding frames show the visually tracked bench unit dragged onto board (04→05→06). Tooltip frame excluded from matching due to occlusion. Added tools/board/replay_two_identity_traces.py; ran local with divider 155 and actual pixel crops. At 1600 and 1280 all 20 anchors available; reference-only 5/16 correct, 11 unknown, 0 wrong; two location references (excluding references from queries) 12/16 at 1600 and 11/16 at 1280, 0 observed wrong on two labels. 640 only 13/20 anchors, reference incomplete, no comparison. Same recording and weak continuity labels, not general identity accuracy; no production templates shipped or threshold changes.
- Visually marked 7 upper-shop frames across 18m23 and 29m38: 25 displayed names and actual prices, 10 dark unlabelled shop slots, plus 2 closed-shop frames / 10 negative slots. Catalog comparison for these names agrees with visible prices. Added recognition-only crop replay tools/shop/score_shop_ocr.py and dedicated least-privilege Actions workflow using the existing 16MB frame artifact with pinned SHA rather than re-downloading full 1.95GB video. Exact name and displayed-price agreement at 0.85/0.90; report high-confidence false label candidates by negative class; no raw OCR text/images exported. Locally verified all 9 frame paths/dimensions, inspected label/price crops and Python syntax. Actual ONNX replay awaits workflow (local ONNX runtime unavailable). No runtime shop price gate change yet.
- Next verify exact-HEAD Android and independent shop replay; use actual recognition rates to inform calibrated name/price retry and preserve rejection of any uncertain cost. Continue independent identity track collection rather than lowering confidence on one recording. No device test required now.

## 2027-01-01 — Real shop OCR verified; require actual first-slot price for trial
- Verified 60211b9592a8b78d6944e8510baf7092b35a1b5c / Android CI 53034244007 / job 164217870498: 447 JVM (zero failures/errors/skips), Python 32+9, persistent signing and APK identity com.chesscoach 0.4.23 (27) passed. Nonexpired artifact 18358960348, 52,793,698 bytes, ZIP SHA-256 ae237a899526778448106a69fb74c5f16cb9d9f67729604bfcb7da20e7228055.
- Real shop OCR replay 53034244081 / job 164217870776 SUCCESS using pinned PP-OCRv6 recognition model and archive 18164487414. Catalog vs visible price mismatches 0 of 25. At both confidence 0.85/0.90, 1600 names/prices/joint 25/25; 1280 name 22/25 (3 uncertain, 0 observed wrong), price 25/25, joint 22/25; at 640 name 16/25 (5 wrong,4 uncertain) at .85 and 14/25 (2 wrong,9 uncertain) at .90; price 4/25 under both, 2 wrong at .85, none observed at .90, joint 3/25. Across 20 blank/closed annotated slots no high-confidence canonical name, price or joint candidate. Single match, hand-placed crops; not full-screen OCR or live accuracy.
- Added first-slot displayed price requirement to test purchase. Derive a bounded same-frame price ROI relative to actual exact name OCR box and calibrated five-slot pitch, not fixed recording coordinates. Only larger native frames (>=1000 width); accept a single 1–7 digit at >=.90 confidence from full-frame OCR within ROI or one bounded single-line recognition-only crop before the existing 1.5s freshness limit. Reject conflicting, missing, mismatched or stale price; the hard ShopTrial precondition requires displayedPrice==catalogue cost on both confirmations. Only the first-slot trial gate changed; no new operation/action permission.
- Three JVM geometry / exact digit / confidence / conflicting-evidence tests, older ShopTrial regression now includes missing and differing displayed price. Added stable SHOP_TRIAL_PRICE diagnostic. Actual dynamic ROI and device timing remain unverified. Next verify exact HEAD build/CI then assess targeted price and name ROI on separate frames; do not lower thresholds based on one recording.

## 2027-01-01 — Displayed-price gate verified; single glyph and long shop labels
- Verified 1cfb69a10e0b200649372403e61cc8e06647a5cb / CI 53034668546 / job 164219269265: 450 JVM (0 failures/errors/skips), Python 32+9, com.chesscoach 0.4.23 (27), persistent signing and upload passed. Nonexpired artifact 18358403229, 52,804,256 bytes, ZIP SHA-256 02c6c7763298911019fe5248732a63fbcaa0353c8f4cb137e405b722b95b6be7. First-slot visible price guard compiled; no device trial.
- Inspected expanded archive 18205172072 earlier/later shop windows 07m28 frame32 and 29m20 frames26–32. Verified labels include 芸阿娜, 辛德拉, long 烈娜塔·戈拉斯克, and single glyph 蔚. Actual packaged catalog contains 蔚、烬、霞、洛; old screen diagnostics and crop parser excluded all one-character aliases. Now allow complete exact one-glyph label at stricter >=.90 confidence only, never substring/fuzzy for one glyph; reject invalid confidence/geometry. Verified first-slot price crop supports longer exact labels only where name remains separated from price ROI. Added 3 regressions; exact CI pending.
- Added tools/shop/score_shop_holdout.py and extended the independent replay workflow to SHA-pin expanded archive. 39 visually labelled name/price slots across other match moments and 16 negative slots (dark/closed/loading/combat tooltip). Compare baseline width, wider complete-name ROI, edge padding and contrast, at unchanged .90 confidence; score canonical/alias identity, full label, prices, one-character/long label and false positives separately. Local syntax and 11 source-frame dimensions checked. Actual model results pending. Do not deploy a variant or lower thresholds without its results and further independent verification.
- No actual ownership/identity proof or continuous automation. Next examine CI and held-out replay; use results to guide bounded targeted OCR on reliable shop geometry.

## 2027-01-01 — Eight-commit audit; real wide-name replay and test candidate version
- Verified 5100ad82d435c2269bcff17da7a1d6b2053ccb4a / CI 53035135479 / job 164220814085: 453 JVM (zero failures/errors/skips), Python 32+9, com.chesscoach 0.4.23 (27), persistent signing and upload passed. Artifact 18359426139, 52,804,949 bytes, ZIP SHA-256 9eae361094ea896866326ee34f251cafae25418b85c95e9a0699a56605becfe4; nonexpired.
- Independent time-window replay 53035135521 / job 164220813967 SUCCESS. All 39 visible catalogue prices agree; recognition at 1600 and 1280 price 39/39. At 1280 name baseline 28/39, 5 wrong and 6 uncertain; wider plain strip 37/39, 0 observed wrong, 2 uncertain; all 5 long labels and 2 single characters correct. Wide border 38/39 but one single-glyph regression (1/2), so prefer plain wide crop conservatively. 640 price 9/39 with one wrong; no high-confidence known label/digit in 16 negative slots across these tests. Hand-labelled crops from the same match, not live or general accuracy.
- Full checkpoint: exact branch is 8 commits ahead of e3481f78, zero behind, diff includes 32 files (runtime/tests/scripts/docs/workflow, no raw images). All eight exact-HEAD Android workflows succeeded and artifacts confirmed; JVM count 427→453, Python 41. Two separate PP-OCRv6 recording workflows succeeded. No overlapping remote edits or uncommitted source checkout; local scratch crops used only for evidence. No verified champion ownership or full automation; no phone test claimed.
- Added a bounded diagnostic-only wide-name retry: derives crop start/pitch from >=2 unique exact labels and verified shop geometry, retries at most two missing/weak slots with unpadded wide crop and existing capture freshness budget; rejects ambiguous/unrendered slots and low-confidence/nonexact names; records SHOP_NAME_RETRY but does not synthesize OCR boxes or promote targeted text into trusted shop evidence. Two pure regression tests. This lets authorized device testing measure benefit/latency before promotion.
- Bumped test candidate to 0.4.24 (28) with matching CI identity check and checklist. It is a controlled first-slot test candidate, not full automated play. Verify exact source CI, fixed certificate and artifact before delivery; subsequent work should retain all permissions/safety checks and evaluate actual device logs, separately extend identity samples.

## 2027-01-01 — 0.4.24 test candidate verified and price sensitivity evaluation
- Verified exact runtime source 9379df85eecf8ef01fe5e54eb0dd79aabc74c152 / CI 53035588721 / job 164222315272 SUCCESS: 455 JVM tests (0 failures, errors, skips), Python 32+9, com.chesscoach version 0.4.24 (28), persistent signing certificate and upload verified. Artifact 18358509218 (52,810,093-byte ZIP), SHA-256 fd5581cbc00412d8cfc36c94eb2a21fa7bb4034e6f3464973907c08ec29626ff, nonexpired. Independently downloaded, checked archive hash, extracted single app-debug.apk and passed ZIP integrity/AndroidManifest presence check, APK size 86,020,766 bytes, SHA-256 fd8598234520bf00eee1c971d9ca6f05ef6c3ff3bc7d44b35f0750c34a716409. Shared verified candidate privately with owner via Library; not tested on phone. This is the nominated runtime test candidate, not full automated play.
- Summarized 64 direct visible name/price observations, 22 distinct candidate names corroborated in client's recording, in docs/S19_CATALOG_VIDEO_EVIDENCE.md. Catalog remains third-party candidate; other 72 names/prices and other mechanics not independently verified by these observations. No game artwork or templates shipped.
- Added tools/shop/score_shop_price_jitter.py and workflow step comparing current derived price ROI to a wider experimental one over 64 labeled and 36 dark/closed negative slots, five hypothetical anchor/pitch jitters at 1280. Local syntax check completed; model replay pending. This tests sensitivity to plausible pixel-coordinate errors; it does not represent Android detection boxes or permit an action. No runtime source, version, permission or threshold changes in this checkpoint.
- Next verify the independent workflow’s price jitter results and exact-HEAD build; note 9379df85 runtime candidate remains ready for an authorized focused trial with explicit device validation checklist. Continue collecting independent identity data before any real ownership claims or enabling additional actions.

## 2027-01-01 — Price ROI jitter verified; expanded real purchase-trace extraction
- Verified e22458a80aec056ca2b0c10c372712ae5e3d07c0 / Android CI 53036084546 / job 164223975041 success: 455 JVM (zero fail/error/skip), Python 32+9, package 0.4.24 (28), persistent signing passed, unexpired APK 18359421392 (52,810,093-byte ZIP, SHA-256 950cfc6f67008f45550a00290f0965c5e3a19abc3d2f852156cae094d74dadb3). Source since 9379df85 changes only offline tooling/docs, runtime test candidate already shared from that SHA.
- Independent price sensitivity replay 53036084501 / job 164223974816 SUCCESS. At 1280 current price ROI reads 64/64 nominal, 7/64 left/up jitter, 41/64 left/down, both right jitters 64/64, all-jitter consistent 6/64, no high-confidence wrong. Wider alternative nominal only 3/64 (mostly uncertain, includes coin edge), not adopted. Both no high-confidence digit on 36 negatives. Added right-shift candidate and "retry only if primary unreadable" comparison to offline script, never overwrite reliable mismatched prices. Do not change runtime before replay result.
- Downloaded / hash-verified original 1 Hz dense contact-sheet archive 18160810197 (99,563,215 bytes, SHA-256 a36bba64ba0172ea3f7df6162a4aa6170f64515044d26996aa306d898893afc2). Ran tools/board/triage_dense_purchase.py on all 1933 timestamps: 7 single-slot disappearance candidates and 30 panel-close/bench-change candidates. Visually reviewed seven single-slot pairs, with visible debit observations respectively 14→12 (1346), 24→22 (558), 27→22 (1706), 59→56 (983), 27→24 (598), 54→51 (987), 15→11 (1207). Some may include merges, so not ownership proof. Closed-panel candidate 1104→1105 recovered known Bard; other apparent bench/coin changes can be sales/income or movement, not purchases.
- Added bounded native-window extraction script and least-privilege independent workflow: nine reviewed candidate seconds including ambiguous panel-close cases, 4 seconds × 4fps per candidate from the pinned original recording (no audio), temporary frame artifact retention 7 days. The user need not provide footage again. Script syntax checked; workflow pending. Intended use: annotate visible name, price, shop disappearance, independent bench/board evidence and negative/merge cases, then evaluate identity across different units and positions. Do not commit raw game images or deploy weakly labelled templates.
- No runtime changes, no new operation permissions or device claims. Next verify extraction archive and fallback replay, then evaluate native trace data and stage further controlled code after device feedback.

## 2027-01-01 — Verified native trace archive and bounded safety hardening
- Verified 0dd3561598cf8302af2d3cc437c671a06c76899e / Android CI 53036727059 / job 164226083371 SUCCESS: 455 JVM, Python 32+9, package 0.4.24 (28), APK artifact 18358872441. Runtime unchanged from the nominated 9379df85 candidate.
- Independent PP-OCRv6 price replay 53036727054 / job 164226083064 SUCCESS. 1280-wide 64 labeled price crops: retry-only-if-unreadable small right shift raised left/up jitter 7/64→52/64, left/down 41/64→64/64, all-five-jitter consistent 6/64→52/64; nominal and right jitters 64/64. Zero observed high-confidence wrong and zero high-confidence digits in 36 negatives. Same recording, hypothetical anchor noise, not a phone accuracy claim.
- Extraction CI 53036727124 / job 164226083540 SUCCESS, artifact 18359981046 (40,706,318 bytes, SHA-256 097fbbea4f3e8b73872258caacfded5fba4c038f1507e49f51bb12e420931edc). Downloaded and checked archive and each of 144 source-resolution 1600×720 frame hashes (9 short windows). No raw images committed. These are candidate purchase/merge/negative traces, not confirmed identity; annotate independently before assessing any descriptor.
- Added bounded price retry only on unreadable primary, never on reliable discrepancy/conflict, using same original frame, verified calibration and small .025-pitch right shift, frame freshness and OCR budget. Diagnostic logs record retry; final displayed-price/cost match and all prior safety gates retained. Added unit regression coverage.
- Standalone single-step coordinator now requires fresh strictly post-executor completion evidence, rejects unknown execution, session/clock/freshness or permission/network loss; purchase gate/verifier require trusted same-frame round stage, successful executor and stable stage plus existing identity and debit rules. Added regression cases for stale evidence, lost permission, stage and unknown status. Not wired to live autonomous actions. Exact-HEAD CI pending for these changes.
- The nominated user test candidate remains 9379df85 artifact 18358509218, not replaced by this patch. No phone test, full-round automation, or ownership proof. Next check CI, then inspect independent native trace identity samples; confirm authorized phone trial with logs before promoting recognition or widening any operation.

## 2027-01-01 — 12-commit handoff checkpoint and six-appearance native replay
- Exact runtime HEAD 6b7ea2c95df69a6bf47b36a4cdf8327069d64a9c / CI 53037403490 / job 164228354915 SUCCESS: 460 JVM, Python 32+9, package 0.4.24 (28), signing and APK upload succeeded; artifact 18359768113, 52,813,886 bytes ZIP, SHA-256 dee3aabf568cf987575245a6a6f7aa26cd6ab0b1340d608d33ba859f7c18f6aa, nonexpired. Already delivered candidate 9379df85 / artifact 18358509218 remains distinct; no new device result or change to test instructions.
- Native review of nine source windows distinguished two purchases in t0983 (霞4 then 加里奥3) and recovered two distinct purchases in t1310 (约里克4 then 永恩4); t0397 selected sequence showed no debit/cards unchanged, not a positive; t0987/t1207 include motion/merge risk, t0558/t1346 lack reliable bench bars. Implemented hash-pinned offline replay tools/board/replay_native_purchase_labels.py and docs/NATIVE_PURCHASE_WINDOW_EVIDENCE.md. Six weak appearance labels; at both 1600 and 1280, 30/30 bar detections, 21/24 same-location held-out short frames accepted correct, 3 unknown (永恩 animation), 0 observed wrong, and 0/12 visually distinct negative acceptances. At 640, 25/30 anchors, 5/6 references, fail closed all 24, zero negative acceptances. Syntax check passed. Same recording/adjacent frames, NOT independent accuracy or ownership verification. No templates or images shipped.
- Verified branch compare from e3481f78 to 6b7ea2c9: 12 commits ahead, zero behind, 47 changed files. Android test count 427→460, Python 41 stable. All prior commits' verification recorded above. Saved runtime safety, evidence and handoff; this checkpoint only adds offline script/docs, no runtime changes. Next: cross-location identity evaluation and authorized real-device first-slot trial on the nominated candidate, verify capture/price/gesture/independent result logs; no continuous play release. 

## 2027-01-01 — 跨位置对照
- 由 e3481f78 核对到 0622998c 共 13 次提交，CI 53037911908 成功，460 JVM、41 Python，APK 18360490449。复现同位置 21/24。
- 核对原录像两归档哈希，运行 replay_cross_slot.py。1280、1600 宽跨格 20/24，4 次霞未知，31 个对照未接受，移动或上场仅 2/7。640 参考不足全部拒绝。开发集弱标注，有相邻帧，不提供线上模板。脚本与说明已保存，CI 待查。下一步检查首格试购和商店漏读。

## 2027-01-01 — 商店冲突和扣款后复核
- 4d177c24 构建 53094757875 通过，460 JVM、41 Python，签名与上传成功，APK 18384310899。
- 修复中途换报价再恢复仍可用旧确认的问题。保留每帧一票，检查所有几何匹配行的 ID 和价格差异。点击后要求同校准、独立帧和严格递增的采集时间，两次预期扣款且首格变化状态一致才描述标签变化。局部补读只否决缺失，不能授权点按。仍需独立持有证据。
- 增加 5 项测试。提交时待 CI。无真机结果，五秒超时仍未知并保持锁定。下一步核实测试包、操作指引、日志和失败分支。

## 2027-01-01 — 0.4.25 单次试购候选
- 583375c4 / 53095072109 JVM 465，Python 32+9，签名上传通过，18384036103。新加「仅检查」不发手势，取消待确认状态，不解锁已发送试购。失效报价显示原因。增加两项测试、同步版本号与 CI 包身份检查，签名检查不变。待当前 CI。
- 下一步核对 0.4.25 (29) 构建。先做无消费核验，再在授权环境验证首格单次试购。未实测，不可声称持有或自动对局。

## 2027-01-01 — 0.4.25 测试包核验
- 运行时代码 fa2b02ad470a9eadc50392dede296ba017a67392 / 53095442324 / job 164416264877。467 JVM 全部通过，0 跳过，Python 32+9 通过。包名 com.chesscoach、版本 0.4.25 (29)、固定签名通过。指定测试包 18384625610，ZIP SHA256 86b20685871caa5264921ac213ed4e99a9ff23c80ad89e53755a9b742b58a2b3 与上传日志相符，内部 APK 完整性检查通过，APK SHA256 af96d296d5a84089694ff37828922b77ce7e7644adc8bdb9bb79156a8ff22382。
- 回看原 53035135521 日志确认 1280 宽条姓名 37/39、价格 39/39；手工裁剪离线结果不等于设备 OCR。新包尚待设备核验。先仅检查并核对状态，如有阻断收集脱敏原因。测试包与后续文档构建分开追踪。

## 2027-01-01 — 修复按钮反馈不可见
- 2128c314 / 53095780287 JVM 467、Python 41，签名检查通过，18383159004。新会话 13:58:13–13:59:35（北京时间），版本字段缺失。无障碍已连接、两次商店校准成功，12 次过期 2302–3431ms，均值 2949ms，1 次上下文变化；未见 frame_published。原按钮仅 Toast 和 coach.log，结构化报告不能证明有无点击。
- 反馈在控制面板保留 6 秒，新增 shop_check_pressed、shop_trial_pressed 及反馈事件。过期明确显示帧龄。新增 2 项 JVM 测试待 CI。未修改执行条件。下步压缩识别耗时，核查五格缺失；不据此宣称购买或真机修复。

## 2027-01-01 — 0.4.26 调整实时 OCR 和导出诊断
- 468061e8 / 53098125798，469 JVM、41 Python，签名及上传成功，18384128930 为中间包。为避免按钮移动，固定面板状态区。
- 检测模型输入由短边至少 736 改为长边至多 1088。1280×576 输入时按 SDK 对齐由 1632×736 变为 1088×480。识别裁剪仍从原图取像素。根据本帧已耗时间和首次识别耗时限制整屏重试，保留 1500ms 拦截、置信度与报价门槛。小字漏检和实际耗时需真机比较。
- 约 5 秒抽样导出预处理、首次检测、首次读字、其余耗时及五格名称状态变化。测试新增超时样本、预算边界、时序字段和槽位顺序。当前 CI 待验。下一步只查悬浮窗反馈及帧发布，若仍慢按实测时间分段优化，详见 docs/SINGLE_SHOP_TRIAL_TEST_ZH.md。

## 2027-01-01 — 0.4.26 指定包核验
- c23c3a16e59f1efc162d92562df0d451a9a99be3 / Actions 53098406893。JVM 473 项、Python 32+9 项成功，JVM 零跳过，com.chesscoach 0.4.26 (30) 与固定签名核验通过。指定产物 18384897735 已下载，ZIP SHA256 c9cd1160e057bfd24610f0d4803fd1a8b971d7b3f373445bc4f93b7860a48695 与 CI 一致，app-debug.apk 内部完整性检查通过，SHA256 bb2342430327c40953f10434f972027270fab5c4814692445dcaa5101c32d7fc。
- 下一次真机只验收反馈和新鲜帧。保持面板远离上方商店，等识别运行后按一次仅检查，记录状态并导出同一份结构化报告。没有按钮事件则查触控分发，有事件无显示查主线程与面板生命周期。时延和五格读全率待实测。后续文档构建不替换指定包。

## 2027-01-01 — 0.4.26 真机反馈与匹配优化
- 基线 c711dc5b / 53098664888，473 JVM、41 Python、签名成功，18384428781。新会话 recognition_enabled 1798784303267 到暂停 1798784402607，不计暂停后的拒绝。34 次过期、11 次 hud_not_likely_game_screen，平均帧龄 1970ms；shop_names_nnnnn，未发布。多次仅检查收到反馈，多为过期。未见试购发送。
- 消除每条 OCR 文本遍历每个别名时重复构建正则、重复标准化，保留同名碰撞拒绝。加两项测试及 hud_*_shopms_*_hits_* 抽样，CI 待验。无法从旧日志直接归因 rest 段。下一步独立只读抽查，复用录像的宽名称带和价格带，不合成授权证据。

## 2027-01-01 — 0.4.27 只读新帧检查
- 0439cc96 / 53100032020：475 JVM、41 Python、签名成功，18384809676 为中间包。
- 按一次仅检查，缺有效报价时合并等待中的请求，优先处理点击后采集的新画面。已校准、匹配游戏版本及原录像比例时，按 1600×720 录像标注归一化，先读首格宽名称带与独立价格，再读其余名称。局部诊断不经全屏检测和棋盘扫描，结果只供面板核对，不写入报价、对局或手势通道。失效帧、前台变化、会话/校准变化、低置信或目录冲突不显示首格报价。无触摸或连续操作授权。
- 新增 4 项测试，覆盖框换算、布局、时限、价格和名称。CI 待验。局部区域位置源于同一录像，真机 UI 偏移仍可能影响结果。先核验新包再做只读测试。

## 2027-01-01 — 核验 0.4.27 指定测试包
- 08625d3f / Actions 53100298670，479 JVM 无跳过、41 Python、签名、版本通过。artifact 18385562949 下载验证，ZIP SHA256 4664bdf4536cc346a7d6346fd1473fcd02c5f7f6478d6ed3fba099b66f69938d 与 CI 相同，内部 app-debug.apk 完整性通过，SHA256 8e78e289e570e4ab138b945c44fa53026a6f2725443e5d0616e158facbb37428。后续文档构建不替换此包。
- 1280×576 与 1600×720 下六个局部读取框的整数换算均与回放脚本标注一致。仅为几何核对，不等于手机 OCR 通过。下次若布局不适配先查 profile 与实机宽高比，若名称缺失比较局部/全屏覆盖及时间，完整授权仍依赖原门槛。

## 2027-01-01 — 真机遮挡与面板避让
- 7e64cbb9 / 53100617187，479 JVM、41 Python、固定签名检查成功，18386460801。仅统计 1798785351569 至 1798785395321，5 帧发布，16 次过期，常规平均帧龄 1641ms。三次只读 375、374、362ms，eeenn_no_price。用户确认第 4、5 格的价格被悬浮窗盖住，不能从这个样本判断两格名称识别能力；no_price 特指首格。抽样 hud_gold_missing，右下角金币可能同样受遮挡，尚未证实。
- 仅检查切换底部中央紧凑控制条，保留检查、暂停、展开、最小化。使用独立窗口参数保留拖动位置。确认实际视图位置避开上半屏及两侧，再等 120ms 取新画面。位置变化、遮挡或超时拒绝。加 2 项几何测试，CI 待验。本次不开放操作。

## 2027-01-01 — 0.4.28 首格价格与余额复核
- 0880b583 / 53101856532，481 JVM、41 Python、签名成功，18386073357 为中间包。首格原价框未返回可靠单数字时，按录像宽度比例左右各偏移约 6/1600，最多两次，原读数可靠时绝不替换。冲突或与目录不符不采信，诊断不进入执行逻辑。
- 在剩余帧龄预算内对同一图像补做金币像素、购买经验与金币 OCR 匹配，仅导出状态，不输出余额。3 项新测试覆盖边界、冲突及余额一致性，CI 待查。核对 docs/SINGLE_SHOP_TRIAL_TEST_ZH.md 中复测说明，实机遮挡与速度待验证。

## 2027-01-01 — 核验 0.4.28 指定包
- 3587c359 / 53102145755，484 JVM 全过无跳过，Python 32+9，com.chesscoach 0.4.28 (32)、签名通过。18386073652 下载后 ZIP SHA256 ed520ab3f8cb3dfa9588ff21d37d5161e4b58f13a38ecd6e364c8c6c3e340777 与上传日志相符。内层 APK 完整性通过，SHA256 9435f10b5b184a59a5070aca95adb800de435a31123aa810f11002f464d04e88。
- 仅检查后应确认后两格及金币露出，无须重新校准。若仍漏读，优先按位置检查控制条、首格标价补读和金币一致性分项，避免把遮挡直接归因于 OCR。未实测，新文档构建不替换指定包。

## 2027-01-01 — 0.4.28 真机复盘与只读双帧比较
- 9226fd4b / 53102498449，484 JVM、41 Python、签名成功，18386069001。仅统计 1798786417396–1798786455921。常规 16 次中 13 过期、1 对局未确认、1 上下文变化、1 发布，平均帧龄 2003ms。两次 shop_dock_clear、shop_probe_eeeee_match、probe_price_yn_gold_agree，局部帧龄 598/581ms。五格目录命中不等于人工核验正确。首格右移可读，两次实际余额及身份是否相同无法从旧导出确认。
- 新增独立的只读双帧比较器与 6 项测试。只统计两帧各自读到且与目录一致的价格，不拼合缺失数据。测试及接入待办。局部路径不授权任何操作。

## 2027-01-01 — 0.4.29 同一请求两次局部读取
- 896ba469 / 53103617488，490 JVM、41 Python、签名成功，18386762837 为中间包。首帧五格名称、独立首格标价和余额采信且无价格冲突后，等待另一帧再比较，最多两张，维持 6 秒总期限与 1500ms 单帧上限。其余四格按 0.4.28 已观察右移量优先读，缺失再读原位，受总帧龄限制。
- 核对新帧 ID、时序、同会话与校准和尺寸、五格身份顺序及金币；逐格统计两次独立价格一致数，部分结果与完整结果分开。增加一项真实事件模式的模拟测试。CI 待验，无真机双帧或购买证据。详见 docs/SINGLE_SHOP_TRIAL_TEST_ZH.md。

## 2027-01-01 — 0.4.29 指定包核验
- e12f405f / 53103951534 491 JVM 无跳过、Python 32+9 成功，签名和应用身份通过。18387825543 已下载，ZIP SHA256 d5ec212565320348d2b786d60018310e303526c077cc5df00b78043b1a619add 与上传相符，内部 app-debug.apk 完整性通过，SHA256 2f4e2d4e282c6f13bf844c5ec852f51146f07a5d64e2ea1cf5b6708fceaa7611。文档构建不替换指定包。
- 下一步比较两帧逐格价格覆盖与耗时；若不同优先处理漏读格、回合变化与耗时，禁止降低置信度或引入目录补价。独立局部识别尚不验证持有棋子、完整回合或试购。

## 2027-01-01 — 7% 额度交接 CC，0.4.29 双帧真机复盘

- 核对交接前 HEAD a2d1b55105cdb161485b1f2815cba72d4973fbbf，仅文档，CI 53104277636，artifact 18386449946。指定运行代码 e12f405f / 53103951534 / 18387825543 不变。两次任务均成功，491 JVM 无失败无跳过、Python 32+9 通过，com.chesscoach 0.4.29 (33) 固定签名通过，产物未过期。此次仅文档，当前会话无待提交源码。新文档构建不替换指定包。
- 范围只取 recognition_enabled 1798789848809 至 recognition_paused 1798789889104。旧导出片段重叠，不累计。头部无版本号，按 shop_pair 和 shop_prices 事件对应 0.4.29。3 次 shop_check_pressed 均见 shop_dock_clear、shop_pair_first、shop_pair_complete_5。每对两张独立画面，五个名称按序相同，屏显价格逐格与目录相符，余额复核相同。6 次均见 shop_probe_eeeee_match、shop_prices_eeeee、probe_price_yn_gold_agree，保留首价偏移补读。帧龄 587/564、555/556、561/631 ms，平均 576 ms，点击到完成分别为 1496、2580、2389 ms。只证明本次同对一致性，未人工核对具体数值，也无法判断三组是否不同商店。
- 常规全屏 14 次 capture_frame_expired，1571–2205 ms，均值 1955 ms，0 次 frame_published。6 条分段诊断中检测平均 488 ms、文字识别平均 1325 ms。还见 shop_analysis_five_card_row_missing、shop_names_nnnnn、hud_gold_missing 和 board_geometry_missing_or_untrusted。优先缩减识别区域和等待时间，不能延长 1500 ms 上限。无试购触发、手势或购买确认记录。
- 录像复用入口为 53036727124 / artifact 18359981046，9 窗口 144 张 1600×720，复核 ZIP SHA256 097fbbea4f3e8b73872258caacfded5fba4c038f1507e49f51bb12e420931edc。目视候选开店回合框 (574,3)–(619,27)，按实际宽高归一化，关店布局可能右移。仅属研究候选，未跑回合 OCR 或提交图片。
- CC 接手先查 git log -5 --oneline、git status --short、HEAD 的 CI/签名/产物。第一步在 CaptureService.readShopOnly、finishProbe、ShopProbePair 和对应测试中验证只读回合识别，未知保持未知，两帧回合冲突拒绝，覆盖关店、跨回合、旧帧、超时。第二步评估限时连续局部检查与全屏 OCR 互斥，保留单次模式，暂停、切后台、无障碍断开或上下文变化立即取消。对比发布率、帧龄与点击到完成时间。两项均未开发，不能将局部样本交给试购。后续仍需独立验证完整对局状态、购买前后证据、持有棋子跨位置身份以及棋盘几何。按 AGENTS.md 保存并回填本次文档 CI。

## 2027-01-01 — CC 接手：只读商店双帧增加独立回合核对
- 核对 HEAD 07eeaf3068b9af1631e3e89bb70df61648082742 / CI 53109738995 / job 164460775460 success；491 JVM、Python 32+9、0.4.29 (33)、固定签名与 APK 18389508499，52,851,288 bytes ZIP，SHA256 31fffab6ec5db90e57f0e14e4d3cb898299c50c06c63c7873f365e4c37eff45b，未过期。仅文档，不替换指定真机 e12f405f / 18387825543。
- 只读局部路径只在已验证相同比例、游戏版本与校准且五格名称、首价及独立余额可用时，在同一原图和既有预算内读开店回合框 (574,3)-(619,27)，单行精确格式、至少 .90 置信度、拒绝多余字符；未知不回填。双帧各自读出的回合必须相同，否则分别记录 unknown/change，不宣称完整一致。回合诊断不发布 AgentFrame 或试购样本，保持1500ms和6秒请求限制，无障碍断开也拒绝回调。三项新增回归，CI待验。此框仅来自已目视录像候选，未测设备回合准确率，下一步真实录像单行回放并处理局部/全屏OCR调度。

## 2027-01-01 — 有界连续只读检查与全屏互斥
- 77ee55eeee2fa6c84826c30480c5290aabc245ba / CI 53110349368 / job 164462650070 SUCCESS，494 JVM、Python 32+9、签名与 APK 18390360501成功，ZIP SHA256 b1eab332cbddc129451dfbf16a21b08aa83623920673fb5b86c11db6df496262，52,856,698 bytes未过期。局部回合门已通过编译/测试，尚无真机回合识别。
- 新增明确手动入口「连检3组」，最多三组各两张新画面，单组6秒、总上限18秒；仅完整同回合/同商店/标价与余额核对成功才开始下一组，未知、部分、冲突、窗口/前台/会话/权限变化即停止，不自动重试、不发手势。保留单组入口与原试购隔离。局部等待和回调期间不进入全屏OCR；启动检查清除既有报价上下文及已发布帧，避免旧结果。3项独立有界连续模式测试，CI待验。
- 下一步加全屏逐批协作预算（后台不能中止已开始的 native 调用，不返回半份读数），并离线回放验证局部回合框和等宽批处理。仍待真机确认新版UI、耗时及成功率，不替换0.4.29指定测试包。

## 2027-01-01 — 全屏OCR协作式预算中止
- 核对 39bd46b7da6716dcda96905a372cd2c34aa752d3 / 53110660261 / job 164463630381 SUCCESS：497 JVM、41 Python、签名和APK 18389833400，52,860,201 bytes ZIP，SHA256 9baf6fe2b3714bbc5c8cefe51ed28f1e6628090c655b780828b4d79e3c86656a，未过期。连检仅单测与构建，未真机。
- Full-frame PP-OCRv6 在转换/检测前后、每文本裁剪与识别批次前后查当前采集会话、暂停、校准、代际、新局部请求和单调时钟，1350ms 推理截止为解析预留150ms；超过限时或上下文失效立即丢弃整个结果，不返回部分行、不回退重读。原始1500ms发布门与识别阈值不变。原始裁剪与 native 调用预算检查释放 Mat；无法打断已在执行的单次 ORT 推理。新增独立 abort diagnostic + 3项回归测试。不是提高识别成功率的证明，真机须比较 complete、budget_exhausted、各阶段时延。
- 确认现有 APK 的固定PP-OCRv6识别模型动态 batch 维度；先离线比较等宽无填充批处理和单条 CTC 结果与置信度，不能直接提升混合宽度 recBatchSize。后续并行加入回合框标注复验和跨位置弱标签实验（仅离线）。本次 CI 待验。

## 2027-01-01 — 固定预算验证和录像算法复验
- 12709b69370da84c3eb892de244873ed400a8824 / 53110939628 / job 164464503936 SUCCESS：500 JVM、Python 32+9、签名及0.4.29 (33)，APK 18390014062，52,861,957 bytes ZIP SHA256 ad2e3374cdad5883a365d8dfaf636540ef191c7c17e92468a99f891e01bce3ec，未过期。协作预算中止仅构建/单测验证。
- 复核用户两份原始归档 SHA；执行 tools/board/replay_cross_slot_robustness.py，见 docs/CROSS_SLOT_ROBUSTNESS_2027_01_01.md。1280及1600静止跨格均20/24（霞4未知），43视觉阴性未观察错认，1280移动/上场基线2/7→异窗口补充最高4/7，1600仍2/7，640原参考5/7因缺全量全部拒绝。背景残差反而16/24，未采用。原有实验 .50/.15 不等于运行时门槛；同一局与相关帧，不独立，不能证明持有。
- 目视标注9窗口的36帧（开店30、关闭/非开店6），回合框实际随界面开合移动；新增工具用固定PP-OCRv6对原回合和稍宽框、1600/1280/640及闭店对照运行；闭店可能仍读到真实回合，必须由完整商店质量/独立字段过滤，不能把读到回合等同对局。加入动态模型等宽无填充批次对比，相同文本及85/90门限、置信差与耗时，尚未改运行时批次。三脚本语法检查通过；实际PP-OCRv6回放待 CI。补充集中测试说明，现有指定真机包不变。

## 2027-01-01 — 回合框29/30、等宽批处理回放及接入
- 7ebefce794aa61e93add98b74c2c03b6fce528f6 / Android 53111362418 / job 164465828412 SUCCESS：500 JVM、Python 32+9、签名及 APK 18391050701，52,861,957 bytes ZIP，SHA256 2b8f216ff1140bdb7a8dff7582ca6a0acb2cda3b52630a11bf6a986dc6656611，未过期。
- 回放 53111362352 / job 164465827733 SUCCESS：1600、1280、640各宽开店30帧，名义与宽框均29正确/1未知/0观察错读；闭店6帧均2读对可见阶段/4未知，绝非完整商店或对局证据。宽框没有改善，维持原框与 >=.90，640运行时仍拒绝。等宽无填充模型批处理每宽90条，CTC全部一致、.85/.90门限跨越0；1280置信差0，1600最大0.00000062，640最大0.00000137；CPU推理单条→分组分别314.1→256.6、311.8→256.5、304.8→251.4ms（约18%，非手机端到端）。同局固定裁剪，实际检测框宽度分布可能不同。
- 在只用于守护全屏路径接入精确同宽批次：每次最多看8个框、每ORT批最多4条，分组沿用真实预处理宽度公式，禁止混宽填充，恢复原始框序与索引绑定，批结果数不符拒绝。旧SDK公共路径、单行只读OCR及阈值不变，协作预算逐批检查仍保留，不发布中间结果。增加日志批次数/最大批量、2项纯测试。CI待验，真机若无分组收益或常规帧仍超时则继续研究优先区域而非放宽门限。

## 2027-01-01 — 0.4.30 (34) 集中只读真机候选
- b1de46be950a4495b73ff53be1c5e58ec2329f81 / 53111769716 / job 164467096857 SUCCESS：502 JVM、Python 32+9、签名和0.4.29 (33) 通过，APK 18389154865，52,866,849 bytes ZIP SHA256 254368bfc11be0d7100176b07194578df80b0362e2eca904c3274429a268cc96，未过期。等宽分组接入通过构建，不代表真机提速。
- 结构化报告加入完整首次OCR行数/批次数/最大批量、提前中止的有限白名单边界诊断、单组双帧复核总毫秒数；不输出OCR内容、姓名或金币。批次路径不输出可能误导的部分逐行耗时，新增1项指标边界测试。版本升为0.4.30 (34)，CI签名/包身份检查同步，集中真机说明仅要求回合、普通读帧及最多3组只读检查。当前候选构建待验，先核实新APK再指定，0.4.29基线保留。
- 真机验收：先查看全屏 frame_published、capture_frame_expired、ocr_budget_exhausted 和实际分组形状/边界；再按一次仅检查，核实真实回合、五个名称、实际价格和余额，成功后按一次连检。无需真机试购；不因提前中止而谎称常规识别已修复，后续按设备日志优化。未有购买成功、持有身份或整局自动证据。

## 2027-01-01 — 指定 0.4.30 测试包，阶段核查
- 核对 79e401c226b03c77b81ab441aa508677dc6ef49c / Android CI 53112173563 / job 164468346841 SUCCESS：503 JVM、Python 32+9、com.chesscoach 0.4.30 (34)、固定签名与 APK 18389913366 上传通过。指定候选包 ZIP 52,866,379 bytes SHA256 6793b797ea10fe4ce9625ab45e4037cb9e6f719e42a3103188a1a0d3afea3bc6，下载后 SHA 与 CI 一致，ZIP及内层APK完整性通过、AndroidManifest存在。APK 86,069,914 bytes SHA256 b216eccdc4167a3e6e3262e2f381d98705e6cc33e8d7274a26143ace44fd2242，已私下交付用户。后续文档构建不替换该指定包。
- 对 e12f405f 旧指定与新代码区分；07eeaf30→79e401c2 共6次提交、零落后、27个改动文件，无原图或生成身份模板。各独立运行代码构建成功，491→503 JVM，41 Python保持；独立PP-OCRv6回合/批次回放通过，跨位置离线脚本成功。保留1500毫秒、现有识别置信度、局部只读隔离。新包无真机证据。
- 真机反馈重点：先常规运行后按一次仅检查，核对回合及商店实际读数；成功后按一次连检3组，暂停并导出报告，不试购；观察 frame_published、ocr_budget_exhausted、ocr_abort_*、ocr_batch_lN_bN_mN、shop_pair_ms_N 与回合未知/冲突。若完整帧仍为零，优先研究区域化检测与真实框批次分布；不可放宽发布限制或改用只读结果发手势。等待新诊断，后续继续跨位置身份证据。

## 2027-01-01 — 全屏检测与关键区域独立回放实验
- 核对仅文档 f04da7ca9d12d41c3ad63039053a8668c3e23b64 / 53112689577 / job 164469938635 SUCCESS：503 JVM、41 Python、签名、APK 18390522252，52,866,379 bytes ZIP SHA256 f6b0be733f07394302c07de0ba3b621df3f7735dc6047ee14779792842a0e1ff。指定真机仍 79e401c2 / 18389913366 / 0.4.30 (34)，已交付，未收到新真机报告。
- 用户继续委托开发。在既有9窗原图中选择9个开店锚点和2个闭店对照，目视回合、余额、11个实际标价与名称。新增独立PP-OCRv6真实检测模型和识别模型实验，Python近似复刻Android BGR预处理、.20 detector/.45 box/1.4 unclip、原画质透视裁切及等宽8框/4条批处理。对比完整检测+读字、完整检测后仅保留关键区域文字、顶部全宽及底部两角分别检测读字。统计框数/批次、det/rec耗时、单独回合/余额/购买经验/名称/价格高置信正确、缺失、冲突和错误；不输出图像/实际读数。代码和离线工作流已保存，CI待验。此试验不改变运行时、不从局部诊断生成试购证据，不保证任何候选能满足1500ms；下次查实测效益和风险后决定是否改动。

## 2027-01-01 — 全屏/关键区域回放实测，检测尺寸与分组窗口对比
- a18f53eaee2660a30eeaef0c48bd7d98e0c5a028 / Android 53113127681 / job 164471296170 success，503 JVM、Python 32+9，签名通过，APK 18391382187，52,866,379 bytes ZIP SHA256 ef2e17964bb15c5a05fddac72ead6d188c5aa5cd45a4830e0998c9afda761593。独立商店回放53113127701成功，指定0.4.30包仍79e401c2 / 18389913366，不替换。
- 独立真实检测+识别回放53113127759 / job 164471296903 success。1280宽11帧全屏593框、det1529ms/rec4221ms；全检测后筛关键框461、det1529/rec2871（rec下降31.98%，累计23.5%）；3分区检测485、det1151/rec3089。完整和筛框两者阶段9/11、金币8/9、购买经验9/9、名称8/11、价格2/11；分区阶段8/11、金币7/9、价格1/11，不能采用。1600宽全屏623框det1575/rec4654、筛框472 det1575/rec3070；完整和筛框阶段10/11、金币7/9、名称8/11、价格3/11；分区金币6/9、价格1/11。仅两个闭店样本未观察高置信商店名误接收；单局标注、部分字段；筛框有先验范围，不能证明未检查文本/冲突仍覆盖。只读局部仍优于全检测单价覆盖。CPU时间非手机端到端。
- 全屏当前最多看8框等宽分组，1280真实检测近九成批次为单条，固定商店带18%提速不能直接泛化。新增同一全检测框、16/32窗口等宽无混宽比较，检验原始quad索引/CTC/置信差/阈值变化；新增960/896/800检测长边实验，原始图片用于识别，不降阈值，统计覆盖和时间。仍然只是离线，未改变指定包和运行时策略。新工作流待验，结果若降低覆盖则不采用。
- 周期核对：07eeaf30→a18f53ea 为8个快进提交、0落后、29改动文件，全部8个Android构建成功（503 JVM/41 Python），没有原图或模板提交；指定0.4.30 APK已校验独立保存。CI/工作日志与代码提交相符；当前阶段无本地未提交运行代码，尚待真机日志。

## 2027-01-01 — 站位独立主线：离线有界搜索、人工评分与参考质量
- 38eeb2ae9fe7f2648150016077817651515ef99c / Android 53113611681 / job 164472776250 SUCCESS：503 JVM、Python 32+9、签名及APK 18390099861，52,866,379 bytes ZIP SHA256 2ec9a502f5e49a033621292dced3174561fcfc02d2d1bc44458c79e072947466。指定真机79e401c2 / 18389913366不变。
- 独立全检测权衡 53113611758 / job 164472776876 SUCCESS：1088检测+8/16/32 lookahead时，1280累计11帧rec 1903/1500/1483ms，1600 1906/1581/1546ms，593/623条实际检测框顺序关联、CTC与.85/.90门限均未观察差异（最大0.611 ppm置信差）；16相比8约21%/17%，32额外收益有限。960/896检测漏回合等，800还观察金币错读/冲突；不降检测尺寸，下一项考虑16看框加原始crop像素上限，保留4条批次及1500ms门。CPU实验非设备速度。
- 新的头像外观脚本 tools/board/replay_pose_and_reference_stability.py 实际执行成功，原2归档哈希通过；1280/1600跨格20/24、移动2/7，横向/镜像互逆无改善，43阴性未见错认。永恩入场特效参考质量：严格前两帧稳定、查询双匹配、原.94/.06门槛，1280/1600同位置15/18→17/18，18阴性未见接受，640不足全拒绝。无运行时训练/模板导出。见 docs/POSE_REFERENCE_STABILITY_2027_01_01.md。
- 用户强调站位是重中之重。核对现有代码：有棋盘格及羁绊，不具备完整战斗预测。参考Riot GDC2023神经网络战斗预测及Apache-2.0开源PC Set4站位环境的隔离架构，未复制资源、参数或代码。新增纯Kotlin OfflinePositioningSearch 有界单移动/交换与可注入评估器、独立 ManualFormationObjective 人工格位/距离评分；验证容量、重复、锁定、未知、确定性、预算，无自动操作接口，无S19数值或模拟战斗假设。7项纯测试，当前CI待验。详见 docs/POSITIONING_AI_ARCHITECTURE_ZH.md。真实S19数值与技能/攻击目标/装备/羁绊需版本核验、对局样本与校准预测模型，才能研究高水平站位；暂不接入实时。

## 2027-01-01 — 站位7项回归通过，扩大等宽窗口
- 9ee8c2401aef971449c122cd79bb414781e1f974 / 53114147635 / job 164474475199 SUCCESS，510 JVM、Python 32+9，版本0.4.30、固定签名及APK 18391217074，52,875,748 bytes ZIP SHA256 c6ab899afcba60174b78ed81078d0defaa2dff8777688fa2768129ca36902df1。7项新增离线站位回归通过，尚未连接运行时采集或执行。指定设备包79e401c2 / 18389913366不变。
- 根据独立53113611758真实检测框实验，保持1088检测，将守护全帧等宽分组 lookahead 从8提高16，仍只同实际宽度、每native批最多4条、恢复完整原读序、1350推理预算+1500ms发布限制不变。新增600000原始裁剪像素缓存上限（单条仍按原路径可处理）；超限额外框释放并在下一组首个重裁剪，不漏框，不能发布部分结果。1项缓存边界、16分组测试待CI。不是手机结果，必要时按日志回退。
- 下一项站位独立搜索可比较贪心与多候选搜索/小规模精确基线；真实战斗参数未完整核验，不导入PC数据。继续等真机只读报告，不试购。

## 2027-01-01 — 站位多候选搜索与小规模精确对照
- 2b4e29e84da0ed153883af1bee0f8c14d3466e3b / 53114445695 / job 164475412462 SUCCESS：511 JVM、41 Python、签名成功，APK 18391342589，52,875,568 bytes ZIP SHA256 2c1cedf65743133129261a85d9e29f59efd43ec54a7138b940fbee95d1665ef1。16看框像素预算通过单测/构建，指定真机包仍79e401c2 / 18389913366，未收到新真机日志。
- 站位搜索新增可复用合法格位邻域、离线有界 beam search，允许为了后续收益暂时降低几何评分，保留多个候选、去重、确定性排序、固定评估数、锁定单位不动；最优候选不低于已评分基线，截断/未知标志明确。另加至多2个实例的合法全枚举 oracle（28×27=756摆法），用于合成算法验证，不是S19胜率模型。三项回归：两步陷阱对比贪心/beam/精确、预算/去重/锁定、未知及非法规模。更新架构文档，CI待验。
- 真实战斗要独立验证完整版本、双方单位属性及胜负样本；正探索原录像可用战斗区间，不能据相关画面断定反事实胜率。不接入实际MOVE_UNIT或连续操作。

## 2027-01-01 — 站位多候选通过，真实战斗数据准入
- 9ddeb13319053d7c8fb98fec3dcd284c529df71c / 53114746939 / job 164476361200 SUCCESS，514 JVM、41 Python、签名和APK 18391925822，52,884,635 bytes ZIP SHA256 bb5a50a0212f36e8576d8629dd654ace827bc30831e51941aa3a6c9c4079c079。合成两步陷阱中贪心停止、beam达到小规模精确枚举最高分，预算与锁定验证通过。仅算法性质，不是胜率或游戏机制。
- 新增 OfflineBattleDataset 离线训练样本准入：游戏和补丁与已核验机制目录一致、同一录像独立起止帧、明确回合、双方完整棋子/星级/装备/格位与羁绊/海克斯、人工核实结果；未知/弱标签/冲突均保留为不合格。训练和验证按整场/录像来源分离，避免相邻帧泄漏；一场录像不能给独立验证。4项合成回归，CI待验。更新站位主线文档，未声称有真实可训练样本，未接入运行时。
- 原录像密集时间轴18160810197哈希核验，实际运行triage_formation_windows：1933帧/1131一致计时条/57重置/22组疑似战斗；人工复核17组准备与开场中心画面可见，5组遮挡，2个提前低条未核实结束，t1930只见整局胜利，非每轮标签。脚本与具体时间戳见docs/FORMATION_BATTLE_WINDOW_TRIAGE_ZH.md，零合格真实训练样本；已有原画质索引17组中无任何同时覆盖准备/开场两固定时间点，后续从原视频提取/核验。

## 2027-01-01 — 站位原画质候选样本提取
- 32480ddc5e42ae8d9887d75c7204a57f2fa0b038 / 53115129226 / job 164477559147 SUCCESS：518 JVM、41 Python、签名与APK 18392326380，52,892,175 bytes ZIP SHA256 a33aa86ad57548245db5aae1e1339cc0a290b1f8f7dbbb69790903e45796feb6。4项离线样本准入验证成功，尚无真实合格训练样本。旧指定设备候选79e401c2 / 18389913366不变。
- 根据已人工复核的22候选时间戳，新增只读Release原始素材提取工作流与工具。每组6个1秒精确索引候选锚点（pre、long timer前、长条开始、早运动、尾前、尾后），共132帧原画质1600×720，源文件大小+SHA核验、每张图SHA核验及索引，去音频，临时artifact7天。保留5组遮挡及2组提前尾条不确定标记；没有每轮结果或身份标签，不输出原图至仓库。CI待验；下一步只把真正人工核验的可见字段写入训练候选，弱标签不提升可信度。

## 2027-01-01 — 原画质战斗候选核验及官方数值来源审计
- 6a36ae55989dd0e7a91ebf56361c14fa31b6ec63 / Android 53115421423 / job 164478471706 SUCCESS，518 JVM、41 Python、固定签名与APK 18391128760，52,892,175 bytes ZIP SHA256 9b8eb499e44da1c963513ad1f56b2579e02eb529088ca660be3068173d0deb64。仅离线，不换指定测试包。
- 提取53115421466 / job164478471598 SUCCESS，artifact 18391756846 38,495,720 bytes SHA256 5a29528bc53c9529a1067923405daa57c8a6ee880b1236c348cf3eef7fe3d285。下载验证ZIP及132张1600×720逐帧SHA，22组索引无结果/身份标签。人工快速看长条前/首次画面筛11组双方中心形态大体可见、5组传送/特效、6组遮挡；未核验每个格、身份、属性或胜负。见docs/FORMATION_BATTLE_WINDOW_TRIAGE_ZH.md。
- 研究公开官方棋子属性入口（TanzWen/jcc-tft-simulator 仅作URL线索），新增脚本 tools/data/audit_jcc_public_battle_data.py 与独立低频元数据工作流。公开GET限官网和官方CDN域/路径，查看S19模式及已生效数据版、对照候选94名单、HP/AD/AS/射程/护甲/魔抗/法力/技能的字段覆盖与SHA，无帐户/原始素材/技能文本/图像输出。官方CDN数据版不自动等于19.2d，未验证不得加入运行时或真实训练。网页查询工具不能读取JS；工作流待查。

## 2027-01-01 — 官方公开入口已读，赛季命名冲突与CDN网络限制
- 07656758f3ca4658d02c4c0c3ea2d3734c289aee / 53115904171 / job 164479983328 SUCCESS：518 JVM、41 Python、固定签名与 APK 18392436907，52,892,175 bytes ZIP，SHA256 db7aad1a86e8462772beb922f24cdfb6e1e7f851ebee62cc05e675b7b0a04fe6。仅离线，指定0.4.30(34)包79e401c2不变。
- 官网页面实际公开读取 https://jcc.qq.com/data-js/basicConfig.js 成功（53115904183 / job164479983120，91,827 bytes，SHA256 cc26ff3f327db533c6ece2b737436931c0e3879f7f14bdc73b4863e068cb04f2），默认配置 mode=19、season=S20。与项目及用户指定S19/19.2d标注不同，可能是数据网页默认模式/编号变化，不能由此宣称用户客户端已换季或自动导入S20。官方CDN版本索引TLS握手超时，独立审计失败，未读取棋子统计或技能字段，禁止使用未验证数据。
- 新增一次有界网络瞬时超时重试（不重复HTTP拒绝、不跳过TLS/访问限制）及官方配置明确S19键检查，仍只请求公开配置和版本索引，候选模式必须按目标赛季及生效日期筛选，与用户录像目录交叉核对。不改运行时、不下载图像或输出原始数据。独立CI待验。若仍不可达记录缺口，后续可通过官方公告或客户端明示资料补足，不能将第三方默认S20或PC数值混入。

## 2027-01-01 — 官网历史S19与实际目录不匹配，审计默认模式为对照
- 144a2c53cb54a94ff4f055e72c80e89f88ea8842 / 53116306829 / job 164481280552 SUCCESS：518 JVM、41 Python、签名及APK 18391884187，52,892,175 bytes ZIP SHA256 cacba5b3ed4efb86b3e18fd8a81d42b454e89e28178790778802b429173d7702。指定真机79e401c2 / 18389913366不变。
- 53116306907 / job164481280908 SUCCESS：官方config仍mode19/S20，S19配置键未匹配；官方版本索引 https://game.gtimg.cn/images/lol/act/jkzlk/js/config/versiondataconfig.js 166889 bytes SHA256 d9f886caed1fdf4fd83eda9def7a55dd50ae9805a91b7fc7bf2008b83cd779ff。标为S19的已生效模式8、16、18最后数据版本17.17.7、18.18.8、18.18.7；官网源棋子base63/123/65、唯一名61/120/65，与目标94名仅38/60/28重合，均排除。各基础数值9字段与三技能字段可读取，未将任何错误版本值入库。
- 项目现称S19棱彩音乐盛典19.2d，官网默认mode19/S20可能使用不同编号。新增独立默认模式最近2个已生效数据版的仅对照审计：核对94名重合与仓库14个公告弈子数值变更的before/after字符串是否出现，token存在不证明技能属性语义，须后续人工/客户端核实，不从默认模式自动导入或改项目赛季。本次CI待验。 
- 第二轮综合核对：从07eeaf30至144a2c53，16次快进提交、0落后、47文件，所有16个Android构建成功、491→518 JVM、41 Python不变；无图像、模板或原始游戏数据入库。独立首轮官网CDN超时失败已记，有限重试后成功。当前指定包0.4.30未经新真机；后续新代码与该包分开追踪。

## 2027-01-01 — CC 阶段留档：官方当前版本索引可见、详情仍待验证
- 0fdff5ec6b82b27657c94d13e73f8fdf5f2ba32b / Android 53116757995 / job 164482686442 SUCCESS：518 JVM、41 Python、签名及APK 18392606470，52,892,175 bytes ZIP SHA256 9a8d05df69515d91e631b1e7dd65b48149e0398867ab9a19ff6be0710e0ff634。此前指定真机包0.4.30(34) 79e401c2 / 53112173563 / 18389913366已核验及交付，未收到新版真机报告；此后16看框OCR及站位模块没有另行作为指定包。
- 独立官方默认模式对照审计53116757959尝试1（job164482685877）CDN索引TLS超时，尝试2（job164483423949）成功再次取得官方默认mode19/S20及版本索引：19.19.1 2026-12-03、19.19.2 12-09、19.19.3 12-16、19.19.4 12-23。官网索引公布的当前详情地址 https://game.gtimg.cn/images/lol/act/jkzlk/js/19/19.19.4-S20/chess.js 再次TLS握手超时（有界重试），独立任务失败，未核对94名重合或14条公告数值，未采纳数据。官网显示编号和用户S19称呼有差异，数据发布日期与12-24公告相近但非映射证明；不更改用户目标，也不以旧S19或PC数值代替。已保存准确官方路径及核验办法，后续在网络允许时重试一次或从客户端图鉴核对。
- 阶段成果：回合双帧与连续三组、全屏协作截止、等宽分组及16框缓存预算均CI；真实录像局部回合29/30、全检测滤框rec约省32%仅诊断研究，等宽16在真实框约省21%/17%离线且未观察门槛差异；较低检测长边漏读/错读不采用。跨位置弱识别20/24，稳定参考17/18同位置，不能证明持有。站位独立贪心/beam/2棋子精确oracle与版本化训练样本准入已实现；22窗132原画质帧逐张验SHA，11组优先候选、无合格真实训练样本。所有变更保存，等待用户0.4.30真机只读报告及官网数值核验后再选择下一实际候选。仍无购买成功、可靠棋子全局身份、真实站位预测或整局自动化结论。

## 2027-01-01 — 重新接手，补记 CC 核验与公告交叉检查
- 对比 07eeaf30..9c4d92d4 为 18 次快进、落后 0。9c4d92d4 / 53117260034 / 164484250730，518 JVM 无失败无跳过、Python 32+9、固定签名通过。未过期 18392108359，52,892,175 bytes，Actions ZIP SHA256 eaea19564c5951cc19c068b9e315a1da6b6885b87f462028dc43a9cc2f9ce0a2。另复核 79e401c2 / 53112173563 / 18389913366 为 503 JVM、41 Python、签名通过，仍是唯一指定手机包，用户暂无测试时间。独立工作区无待提交旧源码。
- 重新核对 https://weibo.com/ttarticle/p/show?id=2309405379363272523837 棱彩音乐盛典英雄段，9 名弈子 14 项变化与本地覆盖文件逐项相符。修复历史配置正则双重转义，先前配置键空集不能据此定论。为避开可变首页和索引超时，按此前官网索引版本对照 19.19.4 和同路径规则的 19.19.3，独立抓取失败不丢另一版诊断。只统计唯一同名同技能、旧向量仅在旧版、新向量仅在新版的对应关系，不推断版本等价，不导入数值。新增 3 个本地单测通过，真实官网与完整 CI 待查。下一项为离线战斗评估与站位搜索对照。

## 2027-01-01 — 合成站位战斗基准与官网数列缺口
- f98e0dbe / 53137911153 / job 164548847229，518 JVM、35+9 Python、签名通过，18400762946。独立审计 53137909435 / 164548841655 旧版网络错误，整体失败。官网 19.19.4-S20/chess.js 成功，593877 bytes，SHA256 a607afc6f35917492e39f48be48a77ae3a1457e9a86142fd0f1f155d13250058。94 实体、93 名、与目录交集 92。376 星级行都有九项非负数，94 基础条目均有三技能字段。14 条中 10 条只含新值，4 条不匹配，不能视为机制确认。补诊断区分同名形态、向量前缀、非正基础量及法力倒置，4 项本地测试通过。
- 站位合成战斗仅放 JVM test，接入原搜索评分接口，固定对手、同距两种优先序、同时伤害、超时未知；6 项回归涵盖交换顺序、间隔、射程、预算和 28 种站位枚举。未假设真实伤害/时序，未接入执行。CI 待查。复核 18391756846 ZIP 哈希相符，后续复用已有血条算法研究双方观测。

## 2027-01-01 — 双边站位锚点回放及官网对照结论
- 35ba4cfc / 53138228987 / 164549852819 成功，524 JVM、36+9 Python、签名、18400924629。官网 53138228975 首次旧版连接中断，单独重试 job 164550309869 成功。19.19.4 SHA 同前，19.19.3 SHA256 d808fba8dc3549578eb7715fc14d17ead7e167820a846d1a01c102d574bd2ab4。两个版本 94 中 93 通过基础数值合理性组合，92 名交集，两个阿卡丽未消歧。10 项仅新值精确、4 项仅新值前缀，旧到新匹配为 0/14，不将官网编号当作目标客户端。
- 18391756846 的 132 帧逐一核哈希，实际分析 37 帧。橙条固定边缘定位复用分段评分，首轮 43/68，经中心四行取样和复核标注后 52/68；另四张冻结后检查 19/20，两组均额外 0。双向唯一边界和歧义 4 项本地断言通过。未改 Android 实时检测，不提交截图或原始数据。详见两份站位文档，未有完整真实训练样本。下一步核实机关遮挡、双方站位可靠性与评估器校准，CI 待验。

## 2027-01-01 — 国服公告基础数值交叉验证与离线胜率评估
- f9cd9af3 / 53138696104 / 164551311497，524 JVM、36+9 Python、签名通过，18400238996 未替换指定包。查阅国服官方 19.1a、19.2、19.2e，链接与边界见 docs/POSITIONING_AI_ARCHITECTURE_ZH.md。19.2e 的大橘大利时间卡片不混入常规模式。固定此前已核官网 19.19.4 字节摘要，核验 10 项历史生命、法力、双抗和攻击力字段，限制同名唯一与明确一星，检测源漂移，新增本地两项共 6 项审计测试通过。真实对照待验。
- 仅测试源码增加按整场等权的三类 Brier、训练集先验基线和分桶胜率校准，拒绝重复、泄漏和无效概率，弃权不评分，4 项合成回归待 CI。该模块没有真实权重或训练结论。手机端及点击策略无变化。

## 2027-01-01 — 密集血条回放复核与星级证据分层
- f0429189 / 53139019078 / 164552299269 通过，528 JVM、38+9 Python、固定签名、18401627774。官网 53139019083 / 164552298974 成功，但 10 项一星检查全为 unverified_star，娑娜 initAttackDamage 为非正，不能填充默认值。两个阿卡丽有两个不同技能名，未确定映射。增加独立四行结构核对，最低行不自动等价一星。7 项本地 Python 通过，待实际审计。
- 37 帧重跑，新增独立等间距橙色峰及暗刻度、双边框几何检查，4 项本地合成断言通过。11 张开场匹配从 52/68 到 59/68，另四张仍 19/20，未匹配候选均 0。详细缺口在 docs/FORMATION_BATTLE_WINDOW_TRIAGE_ZH.md。下一步用不同场次或保留时点检验误检与遮挡，避免在同一录像上推断泛化。无 Android 运行时修改、可信度调整或试购。

## 2027-01-01 — 完整录像抽帧扫描与阶段检查
- 2744b79f / 53139347428 / 164553320774 通过，528 JVM 无跳过，39+9 Python、签名成功，18401328747。53139347455 首次网络失败，重试 164553903986 成功，源 SHA 与已核快照一致。376 行无显式星级；10 个历史字段中 7 个所有行吻合，3 个仅最低行，详见站位文档。核对 9c4d92d4 起的五次快进，无运行时代码改动，暂无可训练的独立完整对局。
- 下载指定包 18389913366，ZIP SHA256 6793b797ea10fe4ce9625ab45e4037cb9e6f719e42a3103188a1a0d3afea3bc6 与 Actions 一致，app-debug.apk 86,069,914 bytes，内部完整性通过，SHA256 b216eccdc4167a3e6e3262e2f381d98705e6cc33e8d7274a26143ace44fd2242。无需换包或重复上传录像。
- 新增 --sweep 并实跑所有 132 帧。22 张准备画面橙条 0，其他时点统计见 docs/FORMATION_BATTLE_WINDOW_TRIAGE_ZH.md。15 张带中心标签的开场合计 78/88，未匹配候选 0；未核验的帧不计准确率。下阶段重点是遮挡、双方格位与身份核验，保持模拟和数据审计独立。新提交 CI 待核，后续检查点回填。

## 2027-01-01 — 跨格弱身份的双特征补充核对
- 复核 d6e53a0c / 53139730189 / job 164554520871，528 JVM、39+9 Python、固定签名、18402390075 未过期，较 2744b79f 变更五文件。重取原录像归档 18359981046、18205172072、18391756846，三份 SHA 均符。工作目录无独立 Git 克隆，分支为准。
- 新脚本 replay_colour_consensus.py 已在 1280、1600、640 运行。基线不变，仅缺失时要求成对特征一致，离线门槛仍 .50/.15。原静止两宽均 24/24、移动分别 4/7 和 2/7，原 43 与补充 77 阴性均无误接收；额外霞仅 3/4 与 1/4。640 缺两个参考不评分。所有帧同局、开发选择有偏，不启用在线身份。详细复现见 docs/CROSS_SLOT_ROBUSTNESS_2027_01_01.md。待查本次 CI，继续独立站位证据。

## 2027-01-01 — 双视角开场双方格位研究
- 复核 056d6941 / 53141757915 / 164560911527，528 JVM 无跳过、39+9 Python、固定签名通过，18402007977 未过期。
- 复用原双向唯一配对，加入两帧同格唯一、两种人工视角和橙侧列翻转。新增 5 项测试，本地 Python 子集 12/12。原归档 --cells --sweep 重跑 132 帧，橙条两组仍 59/68 和 19/20。排除 1864，绿 48/63、橙 50/57 为稳定配对到外排投影的保留量。人工目视三组对上 30/32，同局开发值，不作准确率。
- 不支持中间排、通用相机与未知遮挡，不生成身份或胜负，不驱动操作。下一步另选时点检验外排误差与颜色误认。待核对本提交 CI。

## 2027-01-01 — 冻结外排参数再验六个时点及遮挡
- 复核 12458879 / 53142149314 / job 164562118021，528 JVM、44+9 Python、固定签名通过，18403255355 未过期。
- 新增 replay_outer_rank_check.py，核验归档与全部帧后实跑，额外六组绿 18/26、橙 20/31，未标额外格 0。面板两组 16/34，另四组 22/23，保留全部失败结果。暗区规则在 1219 早期移动帧漏报，加入横边后复现，66 张图按时点标记 4/6/4 张。遮挡参数是开发集拟合，禁止在线放行。
- 新加 3 项测试，本地 Python 子集 15/15。CI 待复核。下一步处理未入库身份及跨窗口评估，不变更试购、真机包与安全阈值。

## 2027-01-01 — 跨格未入库压力测试及配对核验
- 6a1f9331 / 53142524247 / job 164563282857，528 JVM、47+9 Python、固定签名通过，18401749118 未过期。重新核对 d6e53a0c 起三个快进提交，研究代码和记录有变，Android 未变。
- 拆出颜色投票并补 4 项单测，本地 Python 子集 19/19。实跑两归档原回归结果一致。--withheld 移除真实标签再补视觉阴性，同窗口替换排除。1280/1600 各 202 次缺席测试，原规则与组合均无误接收。保留目标的配对阳性分别正确 176 和 160 次，余下未知；640 缺参考不评分。仅 35 个相关查询，不能外推。
- 当前 CI 待核。无实战购买或胜率证明，下一步优先多对手站位稳健性及已知误差排查，真机继续沿用指定包。

## 2027-01-01 — 固定对手集的最差场景与均值站位搜索对照
- f632bd24 / 53142858860 / job 164564344702，528 JVM 无跳过、51+9 Python、固定签名通过，18402838640 未过期。
- 仅测试源码增加 SyntheticRobustVolley，冻结对手逐一结算，任一超时则结果未知，拒绝重复对手。最差对手两种同距结算的平均奖励优先，全局均值仅打破并列。独立 Python 合成枚举 27 个位置，均值最优可取得 4 胜 2 负但最差对手奖励 -1，最差优先得到 3 胜 3 负且最低奖励 0。当前数据不足以确定实战策略偏好。新增 5 项 JVM 回归，待 CI 核对。
- 新提交不入 APK。继续保留真机版本与只读限制。下一项先确认本次构建，再核验独立录像及国服 S19 真实属性，不引入 PC 或异版数据。

## 2027-01-01 — 额度交接给 CC，保存 Android 采集转换与复现步骤
- 基线 b7a89373 / CI 53143186682 / job 164565371989 成功，533 JVM 无跳过、51+9 Python、固定签名通过，18403705966 未过期。指定手机包仍为 79e401c2 / 18389913366，0.4.30 (34)。本提交虽同版本号，运行时代码已有差异，不替换指定包。
- CaptureRgba 在普通 RGBA8888 画面按整帧或行批量读取并调换红蓝，保留非标准步长和缩放路径，截断直接丢弃。Image.close 前完整复制，两个互斥分支只用各自当帧数组，非全不透明时仍由 Bitmap 回读修正预乘差异。1280×576 每次需要 HUD 像素时减少一次 2,949,120 字节数组分配。无跨帧缓存，不改变识别阈值、发布、试购或只读隔离。
- 复现用 JDK 17+，在仓库根目录执行 `javac -d /tmp/ocr-java app/src/main/java/com/chesscoach/CaptureRgba.java tools/board/ReplayCaptureRgba.java`，再执行 `java -Xmx256m -cp /tmp/ocr-java com.chesscoach.ReplayCaptureRgba /path/to/18359981046.zip`。脚本核 SHA。工作区用 JDK21 编译器 -source 17 -target 17。早期掩码归约触发本机 HotSpot C2 错误，最终版拆出透明度检查，默认 JVM 连跑三轮均成功。每轮 144 张原录像缩至 1280×576，紧密及行尾填充两布局共 288 次、212336640 像素差异为零。纯转换旧/新中位微秒分别 1472/1386、1071/1010、1048/1024，不含 Android 位图、全屏模型和发布。无真机提速结论。
- 新增 4 项单测，完整 Android CI 提交时待核。CC 先查最新 SHA 的构建日志及签名、APK，再补记。旧全屏日志 14 帧超时，检测约 488 ms、识字约 1325 ms；下项优先按 OCR 中止阶段定位耗时，不返回半帧、不混用局部结果，不提高 1350/1500 ms 限制。用户暂无时间，暂不安排真机试购。站位研究见 docs/POSITIONING_AI_ARCHITECTURE_ZH.md，独立录像和国服真实属性仍待核实。

## 2027-01-01 — CC 第三轮接手，核验最新构建
- 远端 HEAD eee66e81587bd9d031682f383b15482d361caad3 / CI 53147009276 / job 164577422459 SUCCESS。JVM 537 测试，0 failures/errors/skipped；Python 51+9 全通过；固定证书和 com.chesscoach 0.4.30 (34) 验证成功。artifact 18404302500（更正交接初报编号），52,892,298 bytes，未过期，Actions ZIP SHA256 03a116ac4276a50a6083b1e2450649cabfc13aa2e58cc877aae41d4d89b3919a。
- 指定真机包仍为 79e401c2 / 53112173563 / 18389913366，用户暂无时间测试，不替换包，不将 CI 或同一录像回归视为真机验证。全屏原报告 14 帧均过期，检测约 488 ms、识字约 1325 ms；优先优化识字阶段，保留 1350 ms 推理预算和 1500 ms 发布门槛、不输出半帧、不降低置信度。
- 同局离线静止跨格 24/24，移动 4/7（1280）及 2/7（1600），各宽 202 次缺席测试无误接收；遮挡六组 38/57，继续移动身份和遮挡研究。国服 S19 真实属性/星级/同名形态需核验，模拟与真实训练数据严格隔离。实际购买和整局自动化均未验证。开始独立并行实验；本检查点仅文档，CI 待核。

## 2027-01-01 — 采集转换分离计时，便于定位全屏前处理成本
- 复核仅文档 845862f539928f1455cb11fd162d47512882f9af / 53147528528 / job 164579061911 SUCCESS，537 JVM（0失败/错误/跳过）、51+9 Python、固定签名通过，artifact 18405162205，52,892,298 bytes，未过期，ZIP SHA256 4f8c96a1b14cf6f44f38cb9e4863c8f6b629e52d54e1a2cf58883fe08a7a1027。
- CaptureService 对每次实际成功的图像转换，计算 Image 转为自有位图和像素（包含 close）的单调时钟耗时，同时区分确实发生透明度回读的次数。CapturePipelineMetrics 分别记录成功数、回读数、最近/平均/最大转换时间，失败继续独立计数。仅在原有 15 秒及暂停/释放汇报点写一项匿名聚合 capture_bitmap_n*_avg*_max*_a*，无像素/文字、无额外逐帧文件写入，未改模型、调度、动作或 1350/1500ms 限制。用于后续新候选实测定位转换是否占据旧报告 pre 时间，不宣称提速。
- 新增 2 项 JVM 回归，覆盖失败不计成功平均、空值、负值、汇报码长度约束；完整 CI 待验。指定 79e401c2 / 18389913366 不变，用户无需测试。移动识别、阵型遮挡和官网属性实验独立进行中。

## 2027-01-01 — 暂时面板遮挡的独立历史格位假设
- 核对上一提交 bf66d7c82e704f405cb2459548f0d7b44008d323 / CI 53147833921 / job 164580013794 SUCCESS：539 JVM（0失败/错误/跳过）、60 Python、固定签名通过；artifact 18405078162，52894513 bytes，未过期，Actions ZIP SHA256 a04276de066c723844f3cb1e35d3d0d0eacc9daefbd40a3361126ea3ce39be70.
- 复用固定 18391756846 的 132 帧归档，SHA256 5a29528bc53c9529a1067923405daa57c8a6ee880b1236c348cf3eef7fe3d285，核验全部帧摘要。新增三个离线 Python 文件，6 项单测通过；完整回放两次成功。六组固定人工参考双帧直接 38/57、额外 0；1318 前后 1 秒均清晰，在人工面板遮挡范围内建立 6 个历史格位假设，6/6 匹配前一帧人工参考；1504 持续遮挡，0；其他无面板，0。历史+直接参考覆盖 44/57，不能表述为中央帧准确率。
- 四个无遮挡窗口×双边×三个固定人工矩形的 24 组候选丢失压力测试：22 个原直接格被遮，19 个可形成历史证据，19 个匹配参考、0 额外；不是像素遮挡测试。中央遮挡时刻仍 UNKNOWN，不用于实际阵型、训练或操作。详见 docs/FORMATION_BATTLE_WINDOW_TRIAGE_ZH.md，源码/脚本及单测入库，CI 待验。指定真机不变。

## 2027-01-01 — 全屏 OCR 识字阶段：消除重复的大输出数组拷贝
- 核对上一提交 d2f1d5a8bbda47aab188412e511c02cf9087f1b6 / CI 53148135946 / job 164580959227 SUCCESS：539 JVM（0失败/错误/跳过）、66 Python、固定签名通过；artifact 18403969845，52894513 bytes，未过期，Actions ZIP SHA256 9a6b114e03a58d8e6b102fe756eed1a4953b5ff0fe62f4f8cada24b396fe156f.
- 固定 Android ORT 1.21.1。官方同版本 OnnxTensor.java 的 getFloatBuffer() 明确分配独立 Java heap copy，FLOAT 路径返回已 rewind 的完整缓冲区。原 ORTSessionManager 在此基础上又 duplicate/rewind 并创建同长度 float 数组。新增 OwnedFloatBuffer，在 hasArray 且 offset=0 且 limit=array.length 时返回拥有的完整数组，否则逐位复制原范围；保持输入 tensor/Result 关闭边界、输出 shape、所有位、CTC 及阈值完全不变，不引入缓存。版本升级需重新核验所有权契约。
- JUnit 4/4 独立实际通过（NaN payload、负零、阈值位、切片、短 limit、只读、direct 等），SHA 固定原 rec 模型实际桌面 ORT 1.21.1 三宽含 batch2 验证972,920浮点位一致，减少3,891,680字节二次拷贝；关闭Result及再次推理后 retained 数组仍一致。复现 harness 和证据在 tools/shop/ReplayOwnedOcrOutput.java、docs/OCR_OWNED_OUTPUT_AUDIT_ZH.md。
- 1280 原录像真实检测框 11帧/593框/546等宽批（研究基线分组）、8,299时间步、18,710类，原输出累计621,097,160字节、平均约56.5MB/帧；本改动理论避免相同大小的额外堆复制，不等于峰值内存或手机速度实测。没有改图模型、1350/1500ms 限制、门槛或操作。完整 Android CI 待验；指定 0.4.30(34) 79e401c2 / 18389913366 不变。后续 compact CTC 头独立离线对照。

## 2027-01-01 — 独立 compact CTC 输出研究（未部署）
- 核对上一提交 ebe866e2866560357aa1838195971343609ea785 / CI 53148417758 / job 164581863971 SUCCESS：543 JVM（0失败/错误/跳过）、66 Python、固定签名通过；artifact 18405855203，52894645 bytes，未过期，Actions ZIP SHA256 0507e646b599ef014af442749fda0c15da33e5f2926c498184d98aeac8d08f3d.
- 补证 Android onnxruntime-android 1.21.1 AAR 的 classes.jar OnnxTensor.class SHA256 6ee82718ff9d934690b9d1c88300f33adf93091ef52c6f26a30be2a7547c35a8。javap FLOAT getFloatBuffer 分支确实 allocate、put、rewind后返回自有堆缓冲，和桌面原模型生命周期实测相符。
- 本次仅离线代码/工作流：在已固定SHA的原识别ONNX图末尾追加 ArgMax(默认同值选首) 与 ReduceMax，替换输出，不修改原权重、模型资产或Android。要求opset11、Softmax、18710类、唯一动态三维FLOAT输出、全张量有限值。真实归档18359981046同一11帧每宽全框实跑，逐时间步索引、最大概率float原始位、CTC文本与置信度、.85/.90门和标注字段变化全0；5步合成同值/重复/blank也通过。1280：593框、546批、8299步，621097160→99588 bytes；1600：623框、575批、8556步，640331040→102672 bytes。每步输出74840→12 bytes（约6237倍），非模型内部计算或端到端提速。
- 共享CPU高负载上11帧原native ORT→compact 56.26→55.66s、57.81→56.74s，Python CTC 396→145ms、370→39ms，不能当手机速度。全屏标注仍有未知，价格仅2/11或3/11；不将离线结果作为购买证据。独立workflow与Android CI待验。不部署紧凑模型，后续须处理非有限值证明和Android输出类型/实际性能，1350/1500ms不变。复现、固定 SHA、完整结果见 docs/OCR_COMPACT_CTC_REPLAY_ZH.md；指定包不变。

## 2027-01-01 — 移动棋子短轨迹离线回归
- 核对上一提交 a0030a7bc040c1277e796bd64f78afc92e86983a / CI 53148809279 / job 164583060962 SUCCESS：543 JVM（0失败/错误/跳过）、66 Python、固定签名通过；artifact 18404653870，52894645 bytes，未过期，Actions ZIP SHA256 62611e770d935d1dc40073e4dc0738356745e95e85d2b4a9215b1c54d78434ec.
- 独立 compact CTC run 53148809395 / job164583061162 SUCCESS，同样22帧1216框16855时间步，位/索引/文本/置信度/.85/.90/标注字段全0变化；4线程CPU 1280累计原生 11.076→10.891s、1600 10.903→11.019s，后处理58.41→10.10ms、74.61→13.58ms。不同宽度小幅正负，无端到端手机结论，不部署。同期原商店ROI回放53148809253/job164583061017 SUCCESS，1280固定39名称wide 37/39、价格39/39，未更改识别策略。
- 复用固定真实录像两归档 18359981046 / 18205172072，SHA均核验。新增 temporal_identity.py：仅未知候选允许同窗相邻双向唯一几何连接、原对齐特征双向>=.50、连续两个独立直接同名锚点，拒参考来源、缺帧、冲突、跨窗口及递归；直接识别不被覆盖，原 .50/.15 和原投票不变。离线纯Python4/4，正常与缺席压力完整实跑均成功。
- 1280静止24/24不变、移动4/7→因果5/7（含未来的离线复核6/7只作研究）、额外霞3/4；1600静止24/24、移动2/7不变、额外霞1/4→因果2/4（离线复核4/4）。每宽43+77视觉阴性与202次目标缺席图库替换均无误接收；640缺参考不评分。所有样本同局、参数仍开发选择，不能外推。不接入持有或操作。复现见 docs/TEMPORAL_IDENTITY_REPLAY_ZH.md，Android CI 待验，指定包不变。

## 2027-01-01 — 官方星级编码、阿卡丽消歧及图鉴费用完整核验
- 核对上一提交 6b0cb42f2b98d1650b08bb4140dab0fe81dc6607 / CI 53149269070 / job 164584512150 SUCCESS：543 JVM（0失败/错误/跳过）、70 Python、固定签名通过；artifact 18405028223，52894645 bytes，未过期，Actions ZIP SHA256 0913a05aea21effda55eb38e72224766af6758c9145d3550f335a076646eb52c.
- 按实际官网生产配置命名，mode19/S20 = 棱彩音乐盛典、mode16/S19 = 英雄联盟传奇；官网CN索引19.19.4 2026-12-23同名及三数据路径已核。用户目标S19/19.2d记录不变，不能自动将官网版本等同当前客户端。
- 固定七个公开源URL/SHA实际成功（前次索引503，重试完整）。SDK明确键前缀星级与后缀同组，94组376行；94个一星行九字段非负数，十项历史公告一星字段10/10吻合。官方 race/job 全羁绊、价格、名称严格唯一：raw price 90/94，两个阿卡丽2/2、已标注录像15个独立名称费锚点15/15。四个七费纳什男爵/史密奇/娑娜/洛原price=5而sellPrice=7；核对 Mode19S20 专属调用链与官网英雄列表费用显示，实际图鉴展示price由sellPrice生成，完整目录94/94唯一匹配。仍非真实客户端扣费证明，保留未确认19.2d变化、非正伤害特例及战斗机制。
- 568张原画质窗口2840名框、密集1933帧筛287开店候选70金色槽均未可靠检出四名或7费，低分辨率70仅9有高置信价格，不能断言未出现。新增审计脚本及11项测试已真实通过、独立workflow待验；不导入运行时数据、不改操作、指定包不变。详见 docs/POSITIONING_AI_ARCHITECTURE_ZH.md。

## 2027-01-01 — 三单位站位搜索与合法不确定敌阵的精确对照
- 核对上一提交 35d4e5f497b3757724869abbf08c717bb25a6652 / CI 53149728672 / job 164585966002 SUCCESS：543 JVM（0失败/错误/跳过）、81 Python、固定签名通过；artifact 18405273156，52894645 bytes，未过期，Actions ZIP SHA256 0fa7b2f3dc87ea65717b028defb981eb9edf1cecdae174ee24a31110c1323f01.
- 独立官网审计 53149728720 / job164585965976：11离线测试通过，config/index/SDK/UI固定SHA成功，hero CDN TLS handshake timeout，首次任务失败；一次有界rerun已启动，未将部分CI当完整官网验证。此前云端公网7源本地实跑成功保留。无绕过TLS/访问控制。
- 新增 test-only 两文件 SyntheticUncertainFormation 与 Test：从同一冻结敌方名单手工格位域完整枚举唯一合法占位，无解/超过假设数或节点上限则整体弃权，不能选择有利子集。完整3个敌方假设×两种同距顺序任一未结算则候选未知，最差单个胜负优先，均值仅用于并列。旧二单位例最差单对手均值0仍3负3胜，新分数最差−1。
- 三友方1锁定2可移动，3个敌位的纯合成测试，独立702=27×26合法布局全部得到分数，原4胜2负rank−0.958333，greedy103次、beam262次均为1.125（6次全胜），精确oracle702次同值；单一敌位胜满的另一布局对全域2胜4平，不能称鲁棒最优。实际Kotlin2.0.21+JUnit4.13.2跑14/14（新增6）。完全合成，非真实分布、概率、S19属性或训练/动作证据；详细文档及复现已保存，Android CI待验。指定真机包、1350/1500和门槛均不变。

## 2027-01-01 — 全屏识别截止时保留阶段耗时，八项周期核查
- 核对上一提交 e932efb40f646f8196ebf42767f825cf827cab89 / CI 53150177519 / job 164587368036 SUCCESS：549 JVM（0失败/错误/跳过）、81 Python、固定签名通过；artifact 18406212382，52894645 bytes，未过期，Actions ZIP SHA256 f80b1a2f56a406d7771a9cf9efb52d77af6ed7b3075f904b7e8757829abdeeda.
- 本轮 eee66e81..e932efb4 为8次快进、0落后、27文件，8个Android完整CI逐一核对均success；537→549 JVM，60→81 Python。实际运行时仅采集诊断与ORT拥有数组优化，模型资产、S19本地目录、动作/安全门无变化；离线实验和合成模型均隔离。既有独立Shop和compact回放CI通过；官网53149728720重试job164587203447，6源config/index/SDK/UI/hero/race摘要一致但job.js TLS超时再次失败，保留本地七源实际成功和CI失败区别，不继续重复请求。云端临时工作目录重启丢失，已保存代码和全部测试证据在GitHub无遗漏，不依赖临时文件；后续独立实验仍准备中。
- 旧报告全屏14帧皆过期，只有识字总时间与中止checkpoint。OcrWorkGuard 现在在检测返回及每个识字batch返回后、原after_detection/after_recognition截止检查前，累积已完成检测、recognition preprocess/inference/postprocess与批次计数；一旦中止，仅带不可变数字快照，绝不带部分识别文本或结果。原check点位、原1350/1500、重试和清理边界均不变。CaptureService在已有中止记录后输出有界匿名 `ocr_partial_d*_p*_i*_o*_b*`（d=x未完成检测），并在既有完成日志 PADDLE_META 附三区分时长，不新增每batch文件写入。before_parse外部 abort 无引擎计时，明确不伪造。
- 新增3项JVM回归，验证超时最后一次已返回batch计时、不继续推理、空/外部未知时长与reason code边界。完整CI待验。此为诊断而非提速，暂不安排真机、不更换79e401c2指定包。

## 2027-01-01 — 紧凑CTC头增加全张量有限值证据与畸形输出拒绝（离线）
- 核对上一提交 e86de231141f6c060cfaaddb54e8cce4b887fc30 / CI 53150574051 / job 164588595688 SUCCESS：552 JVM（0失败/错误/跳过）、81 Python、固定签名通过；artifact 18406058492，52900167 bytes，未过期，Actions ZIP SHA256 fd0f2ceb49e89b8f859ed05b04603e8a57d997527f8cee96599a2e8c4e88a29a.
- 当前实际旧CTCDecoder 严格 > 取首个最大值，非获胜NaN/-Inf可能被忽略，首位NaN可保留blank，+Inf胜出可给+Inf置信（旧低限非完整认证）。新增仅JVM test协议：明确图输出名/INT64索引、FLOAT概率、INT64[1]全批有限flag=1，核同形/请求batch/字典类别数/元素长度/所有获胜索引与[0,1]且有限的概率，整批检验后再按旧Double平均顺序解码。合法有限值逐位等价，畸形严格拒绝，不宣称旧/新畸形行为相同。Android AAR 1.21.1 INT64 getLongBuffer()字节码确认独立heap copy；实际接入仍须核TensorInfo。
- 独立Python图只附尾：显式IsNaN/IsInf/Or/Cast/ReduceMax与受限Softmax ReduceSum后有限判定，两者每种174个注入位置、混合Inf2、有效首同值2、有限超大溢出对照2通过，19个host形状/类型/flag/索引/概率畸形拒绝。求和对有限溢出亦保守拒绝，依赖具体CPU IEEE传播，未获胜有限越界不被单独证明，不部署。实际Kotlin2.0.21+JUnit4.13.2与旧decoder对照4/4（64个确定性有限随机Case逐位、重复/blank/Unicode），新代码在test目录。
- 两宽各6真实帧(4开2闭)，1280 310框/290批/4277步 dense320090680→含flag53644B；1600 329/304/4408 dense329894720→55328B。dense/plain/显式/sum全索引、概率位、CTC文本、置信度、.85/.90、字段统计变化0。共享CPU负载四方案时延有波动；固定2×40×18710单线程交错15次kernel中位 plain3.0367ms/显式5.44/sum3.1384，显式逻辑中间量约10.48MB，sum新增标量，不是实际峰值或手机速度。独立CI全11+11帧待验，复现 docs/OCR_COMPACT_CTC_FINITE_PROTOCOL_ZH.md。不改变APK模型、运行时置信/1350/1500及只读动作隔离；指定包不变。

## 2027-01-01 — 三帧中值身份实验负结果，防止重复开发
- 核对上一提交 ce8e1148289ca88318d855297f5337aa09c62f1a / CI 53151034557 / job 164590023925 SUCCESS：556 JVM（0失败/错误/跳过）、81 Python、固定签名通过；artifact 18406680752，52900167 bytes，未过期，Actions ZIP SHA256 327c852ab560f7dc5eb1ebbb152a4d1f99fe6c8eef6a30248e62898a7dd2e0d0.
- 独立有限值紧凑CTC回放 53151034666/job164590024400 SUCCESS，完整22帧1216框16855时间步，两个哨兵及无flag对照均无索引/概率位/CTC/阈值/标注差异；含flag1280输出103956B、1600 107272B，原dense分别621097160/640331040B。19个host畸形拒绝、每哨兵174注入通过。单线程kernel plain1.3535/显式2.4261/sum1.5102ms；两线程完整模型累计1280 5.157/5.328/5.318/5.251s与1600 5.393/5.420/5.604/5.533s（dense/plain/显式/sum），不证明原生推理加速，更不证明手机性能。同期shop回放53151034589 success。
- 移动身份以已固定图库和原归档，两过去相邻唯一连接的描述经固定±4/±2对齐取三帧中值，仅在direct/双锚都未知时比较，原门槛与投票不变。完整两宽及缺席压力实跑exit0，另四项NumPy局部回归（不进默认CI）通过。两宽静止24/24，1280移动因果5/7、1600移动2/7、额外霞3/4与2/4均无增益，120普通阴性0。1280图库缺席从因果0/202→中值1/202，集中1/42移动：11m07-11m13 frame11加里奥真实标签移除并替换t0598视觉控制首帧时，直接/因果均未知、中值错误接收control-1；重复复现；1600仍0/202。明确拒绝中值方法，保留可复现反例，不调整阈值或接入运行时。详见 docs/TEMPORAL_AGGREGATE_REPLAY_ZH.md；本次 CI 待验，指定真机包不变。
- 整理 PROJECT_HANDOFF_ZH 顶部，移除已经完成的过时待验提示，保留完整 WORKLOG 历史、真实设备缺口与下一步。

## 2027-01-01 — 单轮结果证据审计，保持训练标签未知
- 核对上一提交 64722519e70622fa7cf50267e753a589d04c5f18 / CI 53151400630 / job 164591182202 SUCCESS：556 JVM（0失败/错误/跳过）、81 Python、固定签名通过；artifact 18407100136，52900167 bytes，未过期，Actions ZIP SHA256 14e84ede4b68f827e19e5cc45dbaadde94a8360e0f0f688706e1d012393f7b2c.
- 固定Git blob核对113密集人工时间标签、242原画质半秒标签及22个启发式候选(s,c,e)索引。去未知及同时间冲突后233唯一可读黄环HP时间点；黄环数字未独立绑定账户/阵营。严格前[s−3,c−1]后[e+4,e+10]最近读数仅4/22：426 424s95→448s95、606 611s95→648s86、932 936s75→968s75、1732 1736s63→1768s63；宽松[c−17,c−1]/[e+4,e+20]仅10/22（1下降9持平）。拒跨其他已索引候选，不插值，不以HP不变当胜，也不以下降当已确认败。22/22 outcome=UNKNOWN，0新合格真实训练样本。
- 新增可复现标准库脚本及5项本地测试真实通过，不需要大视频归档。原132帧固定 ZIP重新物化SHA通过，但云电脑再掉线重置，未完成显式结算像素逐帧审阅。t1930全局胜利不用于单轮。下一步优先611–648秒连续画面及44个尾锚点人工核对阶段、身份及结算；仍不得把已有弱阵型/血量拼成训练标签。详见 docs/BATTLE_OUTCOME_EVIDENCE_AUDIT_ZH.md，完整CI待验。未改运行时、指定包、操作或门槛。

## 2027-01-01 — OCR同帧精确去重、全帧等宽分组反例
- 核对上一提交 34d4a0688939b12ac7f1e34523ff20f0ffe7d638 / CI 53151684878 / job 164592082075 SUCCESS：556 JVM（0失败/错误/跳过）、86 Python、固定签名通过；artifact 18406143095，52900167 bytes，未过期，Actions ZIP SHA256 b19b4293e923a9e4fb7b9dc47f91cc3ba7e813db082da8248479380d73310f08.
- 固定原模型及18359981046，同9开2闭×2分辨率22帧1216检测框真实实跑exit0；同帧同shape的归一化输入用SHA查候选后逐位核对，完全重复数量0。禁止跨帧cache、近似去重与丢框。合成测试确认负零/最小非零差异不别名、原ID与窗口边界、安全拒绝任一bit变化。
- 比较现有16看框/600k原像素/每批≤4，与有界7.2MB归一化逻辑窗口内同宽分组（不混宽、不改输入位、完整保留原ID）。1280 546→455批，1600 575→478批；两宽分别所有11帧均含差异，201+177=378个时间步最大概率bit不同，60+59=119行最终Float置信位不同，最大2.265/4.828ppm，赢家索引/文本/.85/.90/独立标注无变化。未通过严格位级要求，不采纳全帧分组；同帧去重无样本收益也不采纳。
- 本地共享CPU累计1280 9.47→9.85s、1600 11.26→10.97s，不是手机耗时，批数下降不保证提速。候选仅离线、逻辑窗口非峰值内存。新增脚本及独立CI，docs/OCR_SAME_FRAME_GROUPING_REPLAY_ZH.md，Android及独立CI待验；保持原16看框、1350/1500、置信度、指定包、只读隔离，不改运行时。

## 2027-01-01 — 官方数据CI瞬时读取失败：单源有限重试
- 核对上一提交 68d733a62f1e2aa5cbe949d454cec3d17de1501a / CI 53152031923 / job 164593199237 SUCCESS：556 JVM（0失败/错误/跳过）、86 Python、固定签名通过；artifact 18407220689，52900167 bytes，未过期，Actions ZIP SHA256 5fffd500d200f95c65711b32ee050adc1ee55034275abbc16774a773d3d54b49.
- 独立同帧调度 53152032119 / job 164593199903 SUCCESS，22帧1216框、exact duplicate 0，独立复现378概率位/119行置信位变化、全部22帧；索引/文本/门/标注字段同。2线程native累计2.133→2.055s、2.198→2.135s，仍不满足严格位级，不能部署。同期Shop回放53152031985成功。
- 前次官方七源独立CI两次分别在hero、job TLS timeout失败，本地七源完整成功。不是权限或源漂移错误。为减少整套重复网络请求，audit_jcc_official_schema.fetch 对当前唯一固定URL仅在timeout/connection reset或HTTP502/503/504时等待1秒重试一次，保持原超时25秒、SHA/路径/证书检查；403、证书验证错误、重定向和源漂移不重试，不兜底替换数据。补2项mock回归，实际本地13/13通过（同源有限次数、不绕失败/漂移），独立workflow待验。运行时数据、动作保护及指定手机包不变。

## 2027-01-01 — 原生ARM64架构独立回放，减少真机试错
- 核对上一提交 4670fc611b3387200c17f1bc81d6c31be1f7a4c9 / CI 53152426267 / job 164594396940 SUCCESS：556 JVM（0失败/错误/跳过）、88 Python、固定签名通过；artifact 18406838442，52900167 bytes，未过期，Actions ZIP SHA256 88fb75f573782ca600c9502928bb5dd8b03a5377af7c27e4bd224d37ae6450e8.
- 官方独立七源 53152426900/job164594398698 SUCCESS，13单测、索引一次瞬时失败后同源有限重试，全部7个固定摘要相符，94组376行、94个一星九数值、90/94原price、94/94官网展示价、15/15录像锚点、2/2阿卡丽、10/10历史一星属性完整复验。保留官网编号、用户客户端补丁、实际扣费与技能机制差别。
- 公开仓库可使用标准原生Linux ARM64 GitHub runner（官方GitHub文档确认 ubuntu-24.04-arm、标准公开仓库不收费）；检查固定PyPI 1.21.1 ORT/1.17.0 ONNX/4.10.0.84 OpenCV的arm64 wheel。新增单独ARM工作流，显式 aarch64 检查，--only-binary 约束无源编译，复用原固定模型/录屏归档、完整22帧有限值协议与合成非有限注入。只输出汇总，不部署，不改变现有x86工作流。独立ARM和Android CI待验。Linux ARM不是Android设备/ART/JNI/实际运行时，不可替代真机或放宽1350/1500ms。

## 2027-01-01 — 原生 ARM64 OCR 对照通过，小尺寸 CHW 拷贝优化
- 核对上一提交 4affca4118845f4d8ca6d98425b15691e8224be3 / CI 53152773019 / job 164595480120 SUCCESS：556 JVM（0失败/错误/跳过）、88 Python、固定签名通过；artifact 18405804564，52900167 bytes，未过期，Actions ZIP SHA256 55f0380b1c6c4810f1c4fb784472fe89e5ab950e45c3fab94923f61fb5b9210f.
- 独立ARM CI 53152773097/job164595480329 SUCCESS，aarch64、ORT1.21.1；两哨兵174注入/混合Inf/首同值/超大有限行为、19畸形host拒绝均复现。1280 ARM实际594框（x86 593）、546批8307步、621695880→flag104052B；1600 623框575批8556步、640331040→107272B。ARM内原dense/plain/显式/sum索引、概率bit、CTC文本/置信度、门槛、标注字段完全一致；跨架构框计数不同，不能称跨架构逐位一致。kernel plain0.6751/显式2.1066/sum0.8134ms，2线程全模型1280累计7.811/7.854/7.994/7.883s、1600 8.015/8.053/8.243/8.062s；未证明Android端到端收益，暂不部署紧凑图。
- 实际运行时代码仅改变归一化且已补零的RGB float Mat搬运到NCHW的最后布局复制：选择batch1且宽≤64，或batch2..4且宽≤320，复用一份本batch interleaved scratch（最大184320B），一次Mat.get核确切完整字节数，再逐值位保真搬到原批/通道偏移。其余保留OpenCV split + 原arraycopy；读取异常拒绝半张量，已分配padded/channel Mat finally释放。无颜色/缩放/归一化/padding/模型/阈值/调度更改。固定Quickbird OpenCV4.5.3.0 AAR SHA 5736e3c7a23153478b62c60937fd5224eee267c59e077c053957d90c6736469e 和JNI源码确认get返回字节数，不把元素数当字节。
- 实际桌面OpenCV4.5.3 JNI多轮特例 raw bits、真实normalize/padding、非连续ROI一致；实际旧/新Kotlin2.0.21完整预处理12例（7 direct/5 fallback，包括mixed、宽度/批量边界）1120752个浮点位/shape完全一致，纯JUnit4/4通过。小尺寸多批和超短单条两轮中位改善，较宽不稳定故保守回退。真实22帧原框实际尺寸1280符合165/546批212/593框、1600 179/575批227/623框，逻辑少channel heap scratch2275776/2487744B（各11帧累计）及native split通道7736832/8637120B，不等于峰值或手机时延。保存复现工具与 docs/OCR_CHW_COPY_AUDIT_ZH.md。完整Android CI待验，指定0.4.30 79e401c2 不变，1350/1500和只读隔离不变。

## 2027-01-01 — 十六项周期核查与CHW原生ARM64 JNI对照
- 核对上一提交 24acc4c5ece7caf037a23fb27370f6924f5491f4 / CI 53153166356 / job 164596749684 SUCCESS：560 JVM（0失败/错误/跳过）、88 Python、固定签名通过；artifact 18407470984，52902951 bytes，未过期，Actions ZIP SHA256 64dce81aaa026e6388664a2a5920cd176c602be6e3aeefd690f8a8fbdfa1a10b.
- eee66e81..24acc4c5 16次快进、0落后、55文件，16个Android完整CI逐个核对全部成功；537→560 JVM，60→88 Python。运行时代码9文件，仅Capture转换计时、全屏截止阶段诊断、ORT拥有数组、保守CHW布局，模型资产、目录、任何动作/购买/安全门不变，无图/录像/模型二进制进本轮Git。独立店铺/compact x86/compact ARM/扩批反例/官方七源均实际完成，官网早期网络失败保留并已完整复验。云端临时工作区多次重置但成果均入库或Git blob，未要求用户上传。
- 固定OpenPnP4.5.3-4 JAR原生ARMv8 lib经ELF/架构/摘要检查，加载器支持aarch64/arm64。新独立ARM64 workflow使用前一已验证标准公开仓库免费runner，固定11个Maven JAR SHA、legacy commit+blob、native Java/JNI benchmark与batch3、JUnit、实际新旧Kotlin对照。无原始录像或模型下载。YAML/shell语法检查通过，实际CI待验。目标是缩小x86→ARM风险，不能替代 Android 4.5.3.0/ART/JNI/真实设备体验。暂不更换指定包，保留1350/1500/置信度，只读隔离。重新梳理当前顶部交接，旧待验已回填。

## 2027-01-01 — Android紧凑模型接入前的输出读取独立验证准备
- 核对上一提交 d7081787b1c3fb9279462e0db9ab487497d5f5dd / CI 53153567830 / job 164598008319 SUCCESS：560 JVM（0失败/错误/跳过）、88 Python、固定签名通过；artifact 18406384480，52902951 bytes，未过期，Actions ZIP SHA256 567b7a0fe7181d09b7c8efbc629af5246f2649361d64edc726ebbbcfdf773092.
- 原生ARM CHW CI 53153567898/job164598009177 SUCCESS，实际Linux AArch64/OpenCV4.5.3固定ELF和依赖，JUnit4/4，82512归一化/补零位、27936非连续ROI位、5870592特例位（含NaN±0等）热化前后全同，batch3另304128位亦全同；完整原新Kotlin12例7直/5回退1120752位及shape一致。ARM中位µs 32×1 9.03→3.74，64×1 9.49→5.81，191×2 43.55→33.88，191×3 61.72→47.43，320×4 148.49→106.35，后者Java分配1476400→921632B。较大/部分p90波动，保守门不扩大，非手机ART/JNI/时延。
- 新增仅test-only OfflineCompactOrtReader：验证Session完整输出名集合及Result恰3项、精确名称、真实OnnxTensor/Java+native类型（拒FP16自动转换）、有界形状/元素数/请求字典；先核全批有限flag再获取独立buffer的完整长度并拷入小数组、检查索引和值、交原OfflineCompactCtcProtocol，关闭前无native资源外泄，整批失败。不得仅靠flag认证模型，未来必须验证原图SHA/18710类别及语义。新合成图27个，不使用真实模型/录像。
- 本地Python ORT1.21.1实际生成、checker/load/run 27个模型（有效图2种输入+26常量/序列）无错；只读执行器不能本地Kotlin编译与JNI测试，明确待独立CI。独立workflow固定官方desktop ORT JAR与Kotlin2.0.21编译器，生成临时synthetic fixtures，实跑26种畸形结果、3模型名、6非有限、6坏请求及两批原CTC逐位和关闭后生命周期，期望值不是已验证结果。docs/OCR_COMPACT_ORT_READER_ZH.md。Android CI待验。无运行时启用紧凑模型/安全门变化，指定包不变。

## 2027-01-01 — 紧凑ORT reader实际JNI生命周期成功，双架构验证
- 核对上一提交 93fcd80d1d2789bdb0507f11fb5bd1bc49a13686 / CI 53153950656 / job 164599228969 SUCCESS：560 JVM（0失败/错误/跳过）、88 Python、固定签名通过；artifact 18406304704，52902951 bytes，未过期，Actions ZIP SHA256 70af06464efec7ef0a95717159e8b6d5812f7c81af5c29d3514a0c765a80442a.
- 独立native JVM 53153950710/job164599227157 SUCCESS：固定JAR和Kotlin zip摘要，实际JDK17.0.21.1/Kotlin2.0.21编译与native ORT1.21.1加载27合成图；26畸形结果、3模型输出名、6非有限dense、6坏请求均严格拒绝，有效两批原CTC raw-bit parity；2已关闭Result拒读，关闭input/Result/Session或再推理后独立快照仍正确解码。同期原Shop回放53153950694成功。只在test目录，无运行时启用。
- 固定Maven JAR实际136888228字节、SHA已核，包含linux-aarch64两ELF64 native/JNI (e_machine=183)，各SHA与官方加载器aarch64映射证据见workflow。现在标准公开仓库native Linux ARM64+原x64的matrix分别验证uname/JVM架构/ELF头/两个native摘要，复用同一27个纯合成图和reader生命期，无原始录像/模型/隐私素材。ARM与x64独立CI待验，无手机ABI/ART/JNI或时延结论；不部署、不改1350/1500、置信度、操作或指定测试包。

## 2027-01-01 — 全屏识字分阶段协作截止（实际调度改进）
- 核对上一提交 04c195db5c345965be0872eee99f5374ac71c8bb / CI 53154342450 / job 164600459218 SUCCESS：560 JVM（0失败/错误/跳过）、88 Python、固定签名通过；artifact 18408071419，52902951 bytes，未过期，Actions ZIP SHA256 a17ba9f20435cf54455bafc32b0dd6482f1fee8fbea907b72d916681ef81ef7b.
- 04c195db独立compact ORT 双架构 53154342545 x64 job164600459599 与 AArch64 job164600459873 SUCCESS。两native库ELF/摘要、uname/JVM架构均核，27图实际运行，26畸形结果、3名字、6非有限、6参数拒绝，原CTC raw bits、2已关闭对象拒读、关闭Result/Session后的快照全部通过。仍非Android/真实模型，独立真实模型JNI对照准备中。
- 旧识字守卫仅在整个批预处理+ORT+CTC前后检查。如果前处理耗尽预算，仍启动native ORT；如果native返回时过期，仍做完整CTC 18710类扫描才丢弃。新RecognitionStages纯Kotlin顺序执行同一prepare/infer/decode，在预处理完成后、native之前和native返回后、CTC之前分别复核原guard，过期/上下文变化/时钟异常立即抛出原OcrWorkAborted，绝不返回半批；保持外层原check与资源清理。CompletedTiming逐阶段累积已完成时长，只有完成decode才加batch；新checkpoint白名单有界。各阶段采用单调nanoTime算耗时，不改模型、输入、结果、置信度、原1350/1500ms或read-only无guard路径，不强行中断native call。
- 新增四项直接测试纯stage runner：预处理过期不启动native/CTC；native后context失效不做CTC；decode后过期拒绝完整结果并记录batch；正常guarded与local无guard输出/顺序完全相同且不重复累计。Android完整CI待验；指定真机仍79e401c2，不宣称已见手机提速。

## 2027-01-01 — 候选606的原画质连续时间补窗（仍不猜单轮结果）
- 核对上一提交 99aab9c06cbafefc2f6346268be472cadc5c4102 / CI 53155288413 / job 164603428012 SUCCESS：564 JVM（0失败/错误/跳过）、88 Python、固定签名通过；artifact 18408171324，52909567 bytes，未过期，Actions ZIP SHA256 fd58ca868a6ea987c71275fff59fb9602117e5089aea3692c353ae59a07af390.
- 旧密集640×288的1Hz已完整覆盖611–648秒，但不能可靠复核结果像素；原画质18205172072既有608–623.5，18391756846仅603、611、612、613、638、643六个锚点，缺624–637等连续原画质。原44尾锚点已存在且逐帧核验，避免重复抽取。
- 新独立workflow只在对应文件路径变动触发/可手工触发，沿用户已授权github release固定原视频1951853732B与SHA a8b1bbccc009645feb87d8008ad8e34e2e36fd4c72cf3b48a28a71bb48b3479b。限制字节/时间/重试，单独提取611..648含端点38张1Hz原1600×720，ffmpeg逐秒seek按display matrix autorotate，不缩放、无音轨/字幕；manifest逐帧时间/尺寸/大小/SHA，outcome与identity均null，7天临时artifact，原视频或原图不commit。5项本地标准库回归通过，真实FFmpeg合成旋转烟测38/38且SHA一致、无display matrix尺寸错误正确拒绝。
- 实际原片补窗独立CI和人工结算复核待执行，当前不能宣称任何单轮胜负。只补必要时点，无需用户重传；即使有结算，缺双方完整状态/版本仍不入训练，保持只读离线隔离。最新Android源码CI及指定包边界不变。

## 2027-01-01 — 已固定真实识别模型与紧凑Java JNI桥接（离线）
- 核对上一提交 505c9aa8dfb1ec91f998275a54f4395243a3c605 / CI 53155792444 / job 164604968050 SUCCESS：564 JVM（0失败/错误/跳过）、93 Python、固定签名通过；artifact 18409090005，52909567 bytes，未过期，Actions ZIP SHA256 94357a560d40b77db4f7b937e08751c0251404db0d2042983ace5c37848e9a22.
- 原片补窗独立 run53155792506/job164604968924 SUCCESS，38张native候选图artifact18408212941未过期，ZIP 10,586,652 bytes SHA256 d0c4f9f72a3212a237fcc4ba46ab1376ffc08093bc1aede5c51b9a00817c6427，人工阶段/结算逐帧核验进行中，不预判胜负。
- 真实PP-OCRv6识别模型固定SHA 5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634、固定字典config与现有finite_model派生图，全部只放runner临时盘并清理。实际本地Python ORT1.21.1四确定性合成CHW输入 B/W1/48,2/95,3/160,4/320，原dense、explicit、sum三个模型共250时间步索引及max原始位全同，范围合法，flag均1。无用户素材或输出文字。
- 新test-only JNI harness实际原CTC、严格reader、winner位比较、.85/.90门、Result/Input/Session关闭及后续推理/覆写输入后的快照生命周期；固定x64+ARM64 desktop ORT及JDK17。只读本地执行器未执行Kotlin/JNI，独立双架构CI待验。新增method只在test不暴露数组。真实模型JNI架构对照仍非Android ABI/ART或手机实际耗时；不部署模型、不修改1350/1500及既有置信门与操作。复现 docs/OCR_COMPACT_REAL_MODEL_JNI_ZH.md，指定真机包不变。

## 2027-01-01 — 19.2d公告字段语义核验与证据目录修正
- 核对上一提交 af613527cb0439695404ebb34ac37cf858c3b2ca / CI 53156210945 / job 164606270296 SUCCESS：564 JVM（0失败/错误/跳过）、93 Python、固定签名通过；artifact 18408311913，52909567 bytes，未过期，Actions ZIP SHA256 a01de649c8483df6b959a802c925e65ff5eabf784689791ba6ff8ec1b23a16d9.
- 真实固定rec模型独立 x64/ARM64 Java JNI run53156211147 jobs164606270775/164606271210均SUCCESS，临时派生explicit SHA35175e79de77849c096b1c8cfaffde04aab83c3d0d30548fbba8265899368410、sum SHA19861a765c696e5600d77880d7a1ec339d2f7a53127f2c6c4169a7c00876f7a8 两架构相同。各架构4组合成输入10行250步dense18710000→3032B/派生图，索引/max概率位、CTC文本置信/门变化0，8已关闭Result拒绝、覆写输入及Session关闭后快照有效。旧27图reader矩阵53156210987与Shop53156210950同时成功。不部署模型，真实手机耗时待验。
- 再核官方19.2d公告英雄段，只5项明确单位、9项未明确。两固定官网CN mode19/S20棋子快照19.19.3、19.19.4各593877 bytes及既知SHA均实读吻合；完整JSON data对象完全相等，9英雄36星级行技能/brief/desc及九基础字段36/36同。14项按唯一字段标签、公式系数首值及brief原序互证，两快照均新exact10、公告两数prefix4、旧0、unknown0；非仅token匹配而是可取得的两份公开数据payload已相同，不可据此证明历史更新发生时间或客户端补丁。网站系数与公告分开，未明示不得猜测。
- 修正证据资产原9个不受公告明确支持的unit（包括艾希箭矢、两猛击、治疗/主次技能等）为“公告未明确”；所有17条before/after、其余5明确英雄单位及其他3条不改，未引入任何真实属性。新增JVM资产回归与8项本地标准库测试（含拒绝错误系数/brief/重复/证书失败），独立源审计workflow待验。详见 docs/JCC_PATCH_SEMANTIC_AUDIT_ZH.md。指定包、模型/置信/1350/1500及动作隔离不变。

## 2027-01-01 — 检测阶段也按原截止条件跳过过期工作
- 核对上一提交 d6e3608df199622daec4abdbda348cb75e8d9a09 / CI 53156576326 / job 164607422178 SUCCESS：565 JVM（0失败/错误/跳过）、101 Python、固定签名通过；artifact 18408985917，52909616 bytes，未过期，Actions ZIP SHA256 65c90a5a956f523fc4d0c58e091cdfc216191922cf0f1291a5d5340071cebb93.
- 独立官方patch语义53156576567/job164607423769 SUCCESS：8单测、两个固定官网SHA均符，OLD/NEW均10 new_exact /4 new_two_value_prefix、14/14同、36/36技能及9数值字段同、整个data对象完全相等。公告证据unit修正后5 same/9 unspecified，17项before/after未改，非客户端补丁映射、未导入战斗属性。
- 继续全屏协作截止：复用已测试单调时钟stage runner给detector，预处理完但当前帧已过期则不调用native detector；native返回过期/上下文失效则不做DBPostProcessor轮廓提取；后处理完成后仍复核原guard，不给部分检测框。保留原检测配置、原始尺寸传给DBProcessor、原外层check、资源释放和bitmap/native本地无guard入口。检测部分耗时累加实际已返回阶段，checkpoint区分是否完整；不重复记识字batch，不打断native调用。1350ms预算、1500ms独立发布、所有置信/操作隔离不变。
- 新增3项JVM纯stage测试：pre截止不启动detector/post；native返回截止不提取轮廓；正常检测保留前处理几何及完整累计且无识字计数。白名单补2 checkpoint，完整Android CI待验。指定包不换，无手机性能证明。

## 2027-01-01 — 独立无权限Android OCR诊断编译路径（不发布或安装）
- 核对上一提交 dc7cc913f648756624085668c8556f3a47fda589 / CI 53156900443 / job 164608443423 SUCCESS：568 JVM（0失败/错误/跳过）、101 Python、固定签名通过；artifact 18407499757，52908951 bytes，未过期，Actions ZIP SHA256 2497669fa4c6478d18c20b55180060e5f61d8cf5f65354cebfe55342b0798185.
- 为将Linux ARM64已验证的原模型/紧凑reader生命期推进到实际Android ABI与ART，构建独立临时Gradle项目 tools/android-compact-probe，AGP8.7.3/Kotlin2.0.21/Gradle8.9/JDK17/SDK35/arm64-v8a，与生产根settings/app目录/签名/版本不连接。包名com.chesscoach.ocrdiagnostic 1.0-diagnostic，默认临时debug签名，无网络/游戏查询/屏幕采集/悬浮窗/无障碍权限、service/receiver/provider；唯一launcher手动开始/复制匿名报告、防并发，不记录文字、账号、设备标识、文件路径或错误消息。
- 在独立runner临时目录固定官方Android ORT AAR 1.21.1及Android ARM64 JNI/ELF摘要、原识别模型和已验证的两个finite派生图准确SHA、字典与27合成fixture共32文件逐一SHA；仅手动执行时本地cache核对和清理。复用前两次desktop测试函数（desktop main输出维持），分别真实synthetic reader错误拒绝和原模型4组合成输入的位级/CTC/阈值/关闭后生命周期；只记录计数和整个阶段耗时，不代表游戏速度。
- 独立CI仅compile/验签/包名与零权限/唯一Activity/固定原生库ELF及文件hash；不使用真机、模拟器、生产签名secret、不上传APK或发布、不安装，结束删除临时构建。实际本地AAR下载与ELF/摘要检查通过，Android Gradle编译待CI。用户暂无时间，不交付或要求安装诊断，不替换生产0.4.30；即使将来诊断通过也不能自动部署紧凑识别、放宽1350/1500ms或联动购买。详情docs/OCR_COMPACT_ANDROID_DIAGNOSTIC_ZH.md。

## 2027-01-01 — 视觉身份严格分母、实际战斗补窗及独立Android编译结果
- 核对上一提交 7f3ddeb3d0e1c2660706e41387e04bfbe446b9b0 / CI 53157256652 / job 164609563276 SUCCESS：568 JVM（0失败/错误/跳过）、101 Python、固定签名通过；artifact 18408878169，52908951 bytes，未过期，Actions ZIP SHA256 c04947083a7068525b53e179397a5c0e610dc377c4564dd1ca752eabf58cec1f.
- 独立诊断 compile-only 53157256797/job164609563733 SUCCESS：assembleDebug、实际Manifest包名com.chesscoach.ocrdiagnostic code1 name1.0-diagnostic/SDK35、零权限/唯一launcher、32文件摘要/两ARM64 ELF摘要及临时debug验签通过；临时APK SHA256 0e7a23cd0439bfd0ab5ada10a63513553fe0eb598a41a0ccc1ba851c8371a7de，execution=NOT_RUN，已清理、不上传、不安装、不替代正式指定包。同期既有双架构真实模型53157256630、合成reader53157256619、Shop53157256715均成功。
- 候选606原片真实archive18408212941 ZIP SHA/体积/manifest及38JPEG逐张hash/1600×720核验全部成功，人工逐秒611..648：全部3-1，613长29开始交战，614..640持续交战；同黄环95可读29帧、面板不可读4帧、644..648黄环86共5。641末段可见橙条存活，642/643黄色小小英雄附近红3，644红9、95→86且随后传送，较原宽松HP差提供同一战斗弱LOSS候选；无明确本方战败文字、未核账户归属/标记语义及完整双方身份，仍正式UNKNOWN，训练准入0。文档升级证据、不入原图/标识或训练运行时。
- 身份按固定upper/torso/lower形色双cue，原.50/.15、躯干和邻段同名、冲突拒绝；不从查询或近邻制造新参考，不采用未来推断。两宽24/24静止、原单帧移动4/7与2/7、额外3/4与1/4不增益，120视觉阴性与202缺席无新增误接收。整窗口剔除后完整七类图库只静止8/24、移动5/7（Bard2同窗剔除）、额外0/4、阴性56/120，未评分不能当正确拒识。严格完整移动Galio 1280 2/5与1600 0/5；阴性0/56。压力严格保留目标78完整、缺席114完整，缺席0/114，不能外推。真回放正常exit0，4项标准库回归本地通过；局部分区无收益明确不采纳。详见 docs/PART_RETRIEVAL_REPLAY_ZH.md；独立新视角/标签不足为首要问题。完整Android CI待验，1350/1500与原置信门不变。

### CC 周期检查：全屏前置视觉截止 / 独立候选 / 中排（2027-01-01 中国时间）
- 核对上一提交 70767df9431a71efa59f73e7e5f8d37ac4897e95 / CI 53157759262 / job 164613670293 SUCCESS：568 JVM（0失败/错误/跳过）、105 Python、固定签名通过；artifact 18410035186，52908951 bytes，未过期，Actions ZIP SHA256 8c33f65172d8d92da9102e599bd7b6cacb1af6a96ab869e9d8738f65801b3749.
- 上述上一提交首次 Android run 53157759262 / job 164611144474 的 Python 105项完成；:app:checkDebugAarMetadata 因未变更 Maven Central 公共依赖 POM HTTP429 中止，未进入 JVM/签名/产物。保持正常依赖源，冷却后仅重试失败 job。本轮不降低预算、不绕过限流。
- 本次实际修改 CaptureService：常规全屏路径在预览/独立只读分支之后、HUD像素前、棋盘视觉各阶段复核现有 fullFrameAbortReason，过期跳过耗时扫描/诊断，原 OCR 截止与发布保护保持；异常穿透局部视觉 catch，独立探针/校准不改变；在实际ORT运行的输入Tensor创建后/native返回后也复核同一截止：过期不开始native、不读取大体积输出FloatBuffer，tensor/result仍由finally关闭，OcrWorkAborted不包装为推理失败；原阶段正常计时不重复计，native返回中止记录部分推理时间。新增匿名checkpoint allowlist与2项计时回归。没有真机性能断言。
- 复用1933帧原1Hz密集归档完成真实巴德/加里奥线索扫描，21组变化/扣费候选。新1194→1195第4格巴德、价3、金币51→48、牌暗且新血条/闪光；1057→1058同价多棋子、关店歧义；838→839斯维因牌消失而非巴德，排除。新增固定原录像SHA的8Hz短窗提取（24+20帧），实际独立CI、原画质逐帧复核尚待；不以弱样本为真值、实际购买或持有证据。脚本/无像素元数据和完整复查文档入库。
- 中排新增离线单录像粉色己方准备4×7地面投影，人工相机/清晰地面点/两侧格边硬门。D05 5/6、同窗留出D12 1/6（其余未知无错，非盲测/独立局）；132张战斗候选+38张结算补窗全部未满足放置网格前提而拒绝，无格推断。5 Python单测和完整固定归档重放已实际通过。中排不能靠血条或颜色推断为占位；不接运行时、动作、训练或实时对手追踪。
- 本轮共17个工程/审计文件+交接记录。Android CI和固定原生提取待验。原指定真机0.4.30(34) 79e401c2 / 53112173563 / 18389913366；用户暂无时间测试，保持不变。

### 2027-01-01（中国时间）OCR识字细分计时/新原生身份线索
- 核对上一提交 4ce24c28f32f29b180b1bab51fbd2d793f570030 / CI 53158962238 / job 164614937386 SUCCESS：570 JVM（0失败/错误/跳过）、110 Python、固定签名通过；artifact 18410115220，52908826 bytes，未过期，Actions ZIP SHA256 08dafc923b60217b6439241b2bc2f8cdc9b8e64dbe637c34b45721d533dc2c0a.
- 上次全屏前置视觉/ORT截止改动及地面投影五项Python回归全部CI通过。当前仍优先真实测量，不宣称全屏超时已修复。
- 实际识字ORT路径新增每次engine调用的匿名聚合子阶段：输入Tensor创建、session.run native返回、Java结果提取（含FloatBuffer和shape读取，各资源close及更上层开销仍由旧总阶段计时覆盖）；纳秒累计后才取整毫秒，三个返回次数单列；仅常规识字guard收集，局部只读无guard不变。不含OCR文字/价格/坐标，无每batch日志。当调用在native前或输出前中止，保留已返回的子阶段计时与次数；原1350/1500、置信门和完整结果发布保护不变。3项新增回归，Android CI待验。目的是从真机将来日志证实紧凑输出图是否值得部署，不是实测速度改善。
- 独立Native workflow 53158962137/job164614936676成功；artifact 18409124303、11,973,756 bytes，ZIP SHA256 7a381925955b2498ccd94ffa7e41d62dd6cbc9cf2c627ccdbb1c4cdc2e8220ff，源SHA/全部44张1600×720逐帧hash实核。只下载12MB派生产物。两组原画逐帧审核：1194窗17–19、51→48、槽4孤立暗及新第4备战格绿条一致，1057窗12–14、50→47、槽3巴德孤立暗且加里奥仍显示、新第7格外形；歧义明确不是加里奥。两组均只有弱身份溯源，无合格完整洁净参考（前者生成光污染、下一购买/合成，后者战斗俯视无条），1280部分原名未过.90。不强扩图库、不作训练真值、不联动运行时/购买。脚本实际重放30项抽样观察及44张完整校验成功。
- 指定手机测试包、用户暂不测试与实际购买/持有/整局及真实站位未验证边界不变。

### 2027-01-01（中国时间）OCR回退保护与负面优化记录
- 核对上一提交 4b7e59a4286f2dfb66348ffcf4115dd1c350387e / CI 53159622373 / job 164616992803 SUCCESS：573 JVM（0失败/错误/跳过）、110 Python、固定签名通过；artifact 18410016219，52908802 bytes，未过期，Actions ZIP SHA256 5087a9bf5dfa1c456c0b8b586849319f8d6789e99a9568d1b6f05250f113ceab.
- 上一个识字ORT实际输入/native/output细分计时改动 Android CI 已实核：573 JVM、110 Python、固定签名，产物18410016219；没有手机延迟结果。
- 常规全屏识别各回退分支（原分辨率二次放大、Paddle错误/缺回合回退、MLKit初始路径）在bitmap放大前、MLKit输入创建前、启动native task前及native返回后结果映射前/后检查同一现有预算和上下文。MLKit不强行中断native任务；已有低置信门不变，过期不映射或发布。独立本地只读、校准和实际操作授权不变。匿名checkpoint allowlist回归，Android CI待验。
- 独立融合CTC的负面优化记录：实际Kotlin源码对比，12,008合成/畸形/特殊浮点case、21,080合法输出，抽样异常类、文本、置信位、原.85/.90门一致。固定原22帧1216行实际dense 315,357,050 float，通过流式raw位输入两解码器对照，零文本/置信位/门差异、不保存文本/原画/张量。两次实际桌面JVM 15形状时间对照波动，B4T400均略慢，B1T16仅省312字节，相对dense1.20MB极小。明确不采纳生产替换，不把分配减少、合成性能或桌面结果当手机速度。加离线复现代码+文档；不改生产CTC，不重复启动昂贵录像CI。
- 指定真机0.4.30(34)仍保持，用户无需安装或参与；实际购买/持有、整局自动化、真实站位结果仍未验证。

### 2027-01-01（中国时间）国服战斗字段证据及独立Android ART实验
- 核对上一提交 3369ba61c7c849081ca76a1103edfcd1d210022b / CI 53160010060 / job 164618194814 SUCCESS：573 JVM（0失败/错误/跳过）、110 Python、固定签名通过；artifact 18408634835，52909070 bytes，未过期，Actions ZIP SHA256 1e09544171c5b164ad5df5ac1e9552742d34fd35fb14c5097ebf420083d56ed5.
- 上一个全屏MLKit回退截止、CTC负面性能记录的Android CI实核成功。当前用户不便测试。
- 官方详情页固定JS（15631 bytes，SHA 68f26daa21c2d0eeff11a933f7d8b48a3474613cab3d4c3e7383c8d3c94224bf）实读证实生命/物攻/攻击距离/攻速/护甲/魔抗/初始法力/法力值/暴击率9项字段直接标签及斜杠结构。它不证明实际攻击距离六角格、攻速每秒、暴击率单位、护甲减伤、施法或目标规则。原固定chess.js两次HTTP503，停止重试，不报告新全量属性/技能词聚合；上一轮94/94非负九字段、历史公告等有效证据单独保留。独立6项合成检查实过，新增2项mock限定503瞬态重试、403/证书失败不重试。只汇总明确显示及词证据，不导入生产属性、实时决策、真实战斗胜率或行为。
- 独立紧凑CTC Android诊断此前ARM64 compile-only通过但实际ART未跑。现拆分既有离线ProbeRunner并新增仅临时x86_64 Android SDK35默认系统镜像emulator app和Android平台instrumentation路径。实际核验ORT Android1.21.1 AAR固定SHA及x86_64 ELF机器号、两native SHA，官方SDK镜像rev2元数据，不下载原用户录像/不安装到用户手机；GitHub标准免费x64 runner、先实际KVM与空间验证，不可用即明确失败/未运行，禁慢软件和付费fallback。原ARM项目配置/产品未改；只在临时复制目录编译不同包名，无任何权限、无游戏、无外部App、不上传APK，不接生产。严格核32资产及APK签名、验证真实ART JNI 26/3/6/6畸形拒绝、4 cases 10 lines 250 steps两紧凑模式无偏差、关闭后8次拒绝、匿名9行和Android结果码。workflow YAML/bash/Python静态语法及1真10假合成报告解析检验已过；实际Android x86 CI、原ARM重编译及主项目CI待验。即使成功也仅x86 ART正确性，绝非ARM手机真机性能或部署证明。
- 1350/1500原边界、置信度、只读隔离、指定手机0.4.30(34) 79e401c2/18389913366不变。未证明实际购买、持有、整局和真实站位。

### 2027-01-01（中国时间）独立 ART 首次运行诊断
- 核对上一提交 1ad50933b4ba23c8597e934682e6e138588d88df / CI 53160909985 / job 164621014590 SUCCESS：573 JVM（0失败/错误/跳过）、118 Python、固定签名通过；artifact 18409892928，52909070 bytes，未过期，Actions ZIP SHA256 64b85e49d44c7623ffd5bdbe32d9c84d0bff6b2b99f22e0d9d816f14db7f4289.
- 上次9项官方字段/新增8项Python回归CI全过，573 JVM/118 Python，原指定真机不变。
- 独立ARM编译53160909929/job164621014414成功：签名、0权限、32资产及2个ARM64 ELF，APK SHA d15df5128f3f8519e6873dded282c401d7a56679aca8399d54953cf112330ca9；execution=NOT_RUN，不发布。
- 独立x86 ART首次53160910005/job164621014850：KVM device和空间预检通过，APK实际编译/签名/0权限/32资产/2x86_64 ELF通过，SHA dffd5b918d5f4f7ab641962d839ce743ba64c7ff0421218ca9127b5c8296a859；实际安装官方SDK35/default/x86_64/rev2镜像。宿主qemu版本命令动态链接libpulse.so.0缺失 exit127，ART未执行、-accel-check未到达；不是JNI或算法失败。官方Ubuntu目录确认唯一缺失库由libpulse0提供，新增有条件标准apt安装客户端库并验证加载缓存；不启动音频、不使用付费或软件回退、不触碰生产、权限或用户手机。修正后CI仍待验。

### 2027-01-01（中国时间）Android ART 独立诊断重要里程碑
- 核对上一提交 6056c27c9f730644ecb4690e003e1116eaf63992 / CI 53161312142 / job 164622288024 SUCCESS：573 JVM（0失败/错误/跳过）、118 Python、固定签名通过；artifact 18410850822，52909070 bytes，未过期，Actions ZIP SHA256 709a9c2f3113fb0fa24a4078126c982ecc365b21fb0d85039cd34782ff507d35.
- 修正后Android主项目573 JVM/118 Python、签名、artifact18410850822成功。主分支未引入紧凑CTC模型。
- 独立ART run53161312180/job164622288346实测SUCCESS：SDK35默认官方rev2，emulator37.3.10.0，KVM12可用，真实启动/ADB安装/Instrumentation result -1；APK SHA256 1a15d07407ffede9d0009dd5a366a411d4cb0ebeeb265ebb9cd6fc25f260e296。真实终端标记 ANDROID_ART_X86_64_SYNTHETIC_AND_REAL_PARITY PASS，严格9行验证。32资产、0权限；26 fixture+3 names+6 nonfinite+6 requests拒绝，双batch位一致、2关闭Result拒绝、session/result关闭后有效；固定真实rec模型合成输入4 cases/10 lines/250 steps、2 modes、dense18710000→每模式3032 bytes、winner/CTC/gate全零偏差、8关闭Result拒绝。34/1161/2282ms只表示该有限诊断阶段/整体耗时，非设备全屏性能；不得冒充ARM真机。无APK发布/真实游戏或用户手机参与。
- 指定真机0.4.30(34)79e401c2/18389913366继续不变。ARM Android还须独立手机诊断；用户暂时没时间，不要求其测试。继续在离线层推进，禁止实际操作未验证情况下启用紧凑模型。

### 2027-01-02（中国时间）CC阶段全面检查
- 核对上一提交 71993c8316a84b8614944ccf24a125bddf179eed / CI 53161798927 / job 164623807834 SUCCESS：573 JVM（0失败/错误/跳过）、118 Python、固定签名通过；artifact 18410518338，52909070 bytes，未过期，Actions ZIP SHA256 e5686a58df35c7691d2c4907c27b60c563214ce4bd0e66a0cb30fba936a3392a.
- 从用户交接的eee66e81到上次已核验71993c83，GitHub compare实际 ahead32/behind0、117文件。全部实际运行、负面实验、CI失败与恢复均在上述WORKLOG；已重写PROJECT_HANDOFF顶部简要可恢复当前事实，历史保留。指定真机0.4.30(34)源码79e401c2/artifact18389913366不变。
- ARM Android ART云端复验可行性：只实际读取Google官方5个SDK元数据XML（SHA/字节数存证）；新版repository2-3中15个Linux host emulator archive全部x64，无aarch64，含stable/preview；ARM API35 default guest rev2存在（约769MB）但不是host emulator。官方GitHub runner image说明标准ARM64 fleet目前不暴露nested KVM；源代码交叉编译不解决硬件限制。不启动新ARM CI、不下载系统镜像、不软件仿真或付费。当前独立x86 ART正确性证明与Linux ARM JNI仍不能代替Android ARM64实际运行，勿重复研究同一阻塞，等待官方支持变化或用户有空实际诊断。
- 最新全屏OCR保护/分阶段日志与离线身份、站位、国服数据证据已入库，仍保持1350/1500ms及可信度/只读隔离；实际购买、整局、真实站位与最新真机全屏速度均未经验证。当前下一项准备独立x86 Android OpenCV实际Bitmap/CHW验证，尚待静态复核；本次纯文档CI待验。

### 2027-01-02（中国时间）独立Android ART实际OpenCV验证准备
- 核对上一提交 b88b883a8e39a76b7e0ecc50d7ed11d833324afe / CI 53162836811 / job 164627067944 SUCCESS：573 JVM（0失败/错误/跳过）、118 Python、固定签名通过；artifact 18411112667，52909070 bytes，未过期，Actions ZIP SHA256 a7a5dd453e643213890e3b34076251697c2dbdd382446ec995cefc3eb7c5629a.
- 新的独立工具采用生产确切 Quickbird OpenCV 4.5.3.0 AAR 固定 SHA（5736e3c7…6469e）及两x86_64 native ELF哈希，已实查缓存AAR/class API。旧rec预处理固定4670fc61原blob，只拷当前生产BitmapUtils/RecPreprocessor/RecognitionWidthPlan/CHW Java helper到临时隔离项目；生产源码/模型/默认Gradle/既有compact ART流程不改。
- 独立x86_64官方SDK35 rev2/KVM/无权限无资产仪器测试，无用户手机、真实游戏、模型、视频、网络权限、截图或自动操作。预期严格7行/Android result -1：Bitmap opaque35、RGB565 15、alpha参考35、PNG35、roundtrip50，原始不透明sRGB软件Bitmap直接JNI所有权35像素（不透明限定，alpha/RGB565排除；即使通过也不加入生产捷径），原始CHW 4608值、18,432布局端点/右补零4608值、12个完整预处理对照（7直/5fallback）1,120,752位/shape合一致。失败仅打印匿名固定测试阶段/异常类别，无其他原始日志。
- 本地静态工作流/manifest、实际AAR类+合成Android桩Kotlin类型编译、报告1真10假检查通过；还没有实际Android SDK编译/ART执行（新CI待验）。这独立诊断确认Android x86 JNI正确性，不是ARM真机和全屏耗时，也不因此启用更改。用户无需参与，指定0.4.30(34)保持不变。

### 2027-01-02（中国时间）独立 Android OpenCV ART 真实通过
- 核对上一提交 09aa2e725fa8b7eadbb075613cc886b441180cfb / CI 53163200083 / job 164628225671 SUCCESS：573 JVM（0失败/错误/跳过）、118 Python、固定签名通过；artifact 18411038655，52909070 bytes，未过期，Actions ZIP SHA256 f9bd5d6c1c185460a67ef5d5d26374fbc0879e2e7920a533c9b4ff7cc3760888.
- 09aa2e72 主项目573 JVM/118 Python与固定签名均已核实。独立OpenCV x86 ART workflow 53163200231/job164628226060真实运行通过，APK SHA 0e832f456ebfcc19dc51ed3f5ce4d91f0e402411923944b00222593a68d91ab5，签名/0权限/0资产/两个x86固定ELF一致，实际KVM12/API35启动/ADB install/Instrumentation Android成功码-1和7行报告通过，终端 OPENCV_ANDROID_ART_X86_64_BITMAP_AND_CHW_PARITY PASS。
- 合成Bitmap opaque35/RGB565 15/alpha35/PNG35/roundtrip50完全通过，独立直读不透明sRGB35像素与旧copy一致、源bitmap recycle后Mat仍正确，alpha/RGB565不满足捷径条件。原始CHW 4608原始位等、独立Oracle 18432含4608补零、完整新旧预处理12组（7直/5fallback）1120752位/shape全部一致。这是Android x86 ART证据，不是ARM Android或真实帧耗时；不启用生产Bitmap捷径、不降低原置信/安全门、不上传/发布APK、不访问游戏。
- 用户确认继续；其暂不测试，指定真机0.4.30(34) 79e401c2/18389913366不变。下一步研究重复配对x86 ART dense vs compact各阶段性能对比，严格区分实际测量与真机速度。

### 2027-01-02（中国时间）严格 Android ART识字紧凑输出成本对照
- 核对上一提交 e265e73c90fdbd3c20b89d0554b7268df5a729d9 / CI 53163770746 / job 164630044053 SUCCESS：573 JVM（0失败/错误/跳过）、118 Python、固定签名通过；artifact 18410982571，52909070 bytes，未过期，Actions ZIP SHA256 a878531e3d3bcfe3b8716d6d12f75aa70148ab0d48086e20ed81c08680b2199e.
- 上一e265e73c主项目573 JVM/118 Python、固定签名及artifact18410982571确认。实际x86 ART OCR输出和OpenCV前处理两个独立诊断都已运行成功，ARM手机尚未实测。
- 不改现有生产或诊断 workflow：新增独立x86 ART benchmark，仅固定真实rec图与2种派生图、合成[-1,1]输入。六种代表性B/W（1/48、1/128、1/677、2/95、3/191、4/320）×2 block均衡交错模式顺序，216预热/432正式测量+6起始参考、完整安全与文本/置信位/.85/.90门每次重验；dense严格使用已优化当前生产OwnedFloatBuffer（144次实测拥有数组通路），不人为放大旧复制开销。计输入Tensor、session.run返回、严格输出提取、资源关闭、CTC解码、host与总耗时；只回匿名聚合中位/p90及配对胜出、节省、比值。先验两block筛选host比≤.8/中位节省≥0.2ms/≥10/12/p90不恶化；total比≤.9/≥9/12/p90≤1.05，噪声或混合不判断真机效果。预先固定而非选择好看结果。
- 只在独立workflow路径触发、无权限/游戏/录屏/用户设备，无APK发布、不改变1350/1500/置信界限。依既有已证实KVM与宿主缺库修正，官方API35 x86镜像，35min总限制及6min instrumentation，实际APK与结果70行Android成功码及固定计数严格校验。实际本地YAML、shell、嵌入Python、manifest静态检查和报告1真12假回归通过；尚未Kotlin/Android编译或运行，此处不能宣称性能提升。独立Android CI和主项目CI待验。
- 继续准备原始录屏少量隔离dense全OCR流程复验可行性，未重复下载1.95GB原录像；原真机包0.4.30(34)不换，用户暂无空不要求测试。

### 2027-01-02（中国时间）紧凑输出实测与商店回归
- 核对上一提交 e364d0ce54f40c94cd85733c059c0482ac01cd58 / CI 53164494485 / job 164632315159 SUCCESS：573 JVM（0失败/错误/跳过）、118 Python、固定签名通过；artifact 18411227646，52909070 bytes，未过期，Actions ZIP SHA256 499c983dbe328b8ac678e026ff9debace9068498abc3ba0d2f1abbfe4224de27.
- 顺带tools/shop原现有回归路径触发CI53164494506/job164632315596成功（派生档案，不重复下载1.95GB原录像）。1280宽名37/39、价格39/39、16阴性0误接受；价格抖动回退64标注52全抖动一致、0wrong；局部回合开店29/30、闭店2/6（4未知），同宽90行文本/两置信门0变化。未将离线数据当真实消费或操作。
- 独立Android x86 ART benchmark run53164494604/job164632315715 SUCCESS、APK SHA8da94735954b1e561bc06871fd7eaa70e8f787f0041a20af3323c4378492c5a5，匿名70行严格验证。真实432 measured+216 warmup+6初值，144/144 dense实用生产优化数组，363步一轮不同形状 dense27,166,920→compact4,404bytes逻辑输出，winner/CTC/gate mismatch=0。两候选重复host收益5/6组，显式重复总收益0/6，sum仅3/191与4/320稳定达两block先验host+total信号（2/6；总时间配对比0.880/0.776和0.775/0.717），小批未证实重复总耗时优点。完整70行匿名聚合与筛选、具体成本和相对差异记录。共享x86 emulator/JIT/cache/三会话常驻与native波动不可外推真机；不部署、不降低预算及置信。
- 原指定手机包不变。用户确认继续。准备独立Android x86全OCR真实录屏派生3张+重复首帧验证，仍不需要用户手机/重新上传；仅在归档固定哈希和输入白名单下，离线不发布，不触发任何操作。

### 2027-01-02（中国时间）独立全屏原OCR Android集成测试准备
- 核对上一提交 65c22bdb9fe66aa5b439b4596a7d5c16466c1297 / CI 53165321397 / job 164634920298 SUCCESS：573 JVM（0失败/错误/跳过）、118 Python、固定签名通过；artifact 18412292215，52909070 bytes，未过期，Actions ZIP SHA256 ba2a01da12b16b10cf39e36f7fc6bc06aecb2aaaa7fcce040c71ec6bf508d266.
- 上一65c22bdb主项目573 JVM/118 Python、固定签名、artifact18412292215成功；紧凑输出实测结果完整记录。此前独立x86 ART的OpenCV与ORT各确认过，但从未据此冒称整链正确。
- 新独立tools/android-full-ocr-probe及自身路径触发的CI：闭集29个原生产OCR引擎源与原始det+rec模型（3固定SHA），精确生产adapter配置1088 detector max/4线程/.20/.45/1.4/原rec门，原OpenCV/ORT Android AAR SHA+4个x86 ELF严格闭集，不复制CaptureService/PaddleOcrEngine/操作/发布路径；无游戏、用户设备、截图、手势、网络或额外权限。
- 用户已授权的原録屏衍生归档18359981046/run53036727124（40,706,318 bytes SHA固定、未过期），从现有本地缓存核实三个白名单原1600×720 JPEG（t0397/frame05,t0983/frame05,t0397/frame13；总814496B，逐帧尺寸/哈希明确），CI唯一授权actions:read下载该归档，校验元数据、ZIP与三成员，取后删原ZIP，只在临时包放3帧+3模型，不出版APK/raw/text/coordinates。明确Gradle cache只读且禁build cache；临时文件退出清理。不重新下载原1.95GB录像。输入Android软件sRGB JPEG后确定性nearest映射1280×576，非live capture/非Python JPEG逐位相等。
- 测试专用固定已过期原因prebitmap检查 + 同进程原dense OCREngine runGuarded(null)离线完整执行3独立帧及f0重复（线上1350/1500原门不改、不接发布）；对f0两次全内存文本/quad raw位/置信原位/识别门/shape完整比较；仅可输出严格固定匿名聚合计数、批数、各阶段实际时长，失配亦单独匿名报告并失败，不打印原始结果。不强求Python检测结果一致，不作手机速度或准确率判定。
- 本地归档三成员实核/拒写仓库raw断言、静态Workflow/manifest/Python、固定29源与fixture在Kotlin2.0.21+真实OpenCV classes和合成Android/ORT签名桩编译通过，合格1/失配1/错误12报告解析行为验证。未实际SDK/JNI运行，主项目和独立CI待验。指定真机0.4.30(34)继续保持。

### 2027-01-02（中国时间）Android 原全屏OCR独立实际成功
- 核对上一提交 0cda2799003e46bd60376cfbf51c9d3e4dd8157d / CI 53165658352 / job 164635966965 SUCCESS：573 JVM（0失败/错误/跳过）、118 Python、固定签名通过；artifact 18411657584，52909070 bytes，未过期，Actions ZIP SHA256 5e049ce81e8bb58f52e41d06d63384f982c6c690d5d6d452efd5ac57fbc72710.
- 上一0cda2799主项目573 JVM/118 Python/固定签名/artifact18411657584核对成功。
- 独立全OCR x86 Android ART 53165658446/job164635967872真实SUCCESS，3冻结原生JPEG 814496B SHA核、APK SHA0b886ba6398fed2fcc9925ac1a08fd5304907ba8eaa563ade336a4275d5b1d54、0权限/6资产/4原native库、实际KVM12/API35、Android code -1与严格11行匿名报告。过期prebitmap0native调用；3独立帧+重复f0实际完整dense OCREngine通：f0/f0_repeat54行、有序文字/quad原位/置信位/门/shape完全等价，f1 57行，f2 48行。实际批50/50/54/47、max2，.85 42/42/43/33、.90 40/40/42/33，不等于准确率。
- 实际隔离x86计时2052/1568/1723/1571ms（无手机屏幕采集），识字ORT native1308/961/988/966ms，output127/47/86/80ms，det native276/299/458/314ms；主要耗时为识字模型native，最大批仅2，重复同帧时延波动显著。之前sum紧凑大批2/6总收益不能外推至本次小批场景、单纯减少传输难以证明足够；1350/1500线上安全不改，离线完整执行不发布。不是手机性能或闭环验证。
- 用户无需测试。先记录客观证据，再探索识字native线程/配置精确性与耗时，不盲目替换模型、扩批、放宽置信。指定真机0.4.30(34)保持。

### 2027-01-02（中国时间）针对识字native瓶颈的两条独立线程方案
- 核对上一提交 38155f60631c09aa0e58e80785b686fab6988aab / CI 53166349875 / job 164638157005 SUCCESS：573 JVM（0失败/错误/跳过）、118 Python、固定签名通过；artifact 18412453071，52909070 bytes，未过期，Actions ZIP SHA256 47ce52ec03cf44694c359d3f11ca87e038b6b9d45445f8a5ef845dd2aee2c790.
- 上一38155f60 Android573 JVM/118 Python、固定签名和artifact18412453071核验。实际x86 full dense证明识字native主要耗时（961–1308ms，output47–127ms,maxbatch2），之前紧凑传输较大收益不代表小批整体速度。
- 独立Android ART x86线程实验：用原固定3帧、29原生产源和当前4线程作基准，隔离临时4,2,2,4顺序引擎块（每次释放前会话），4次f0预热+12实测（各profile6，平衡同帧顺序），13次共同基准+5次candidate自重复严格text/box/confidence bits/.85/.90/shape一致，再对比匿名native/ORT/总中位；每块4个过期guard检验，任何差异拒绝速度判断。只在其自身workflow路径触发，无用户手机/线上发布/原图上传，授权派生ZIP仍只取3帧、Gradle read-only+禁build cache。实际x86 emulator仅2核，不能推荐修改手机线程。静态Kotlin/脚本/parser通过（1真1失配9拒绝），实际CI待验。
- 另独立Linux ARM64标准free/native（非Android）脚本，已核官方固定1.21.1/NumPy/PyYAML wheel SHA及4CPU必要条件；运行时核真实ELF架构、affinity/cgroup配额，失败则无研究、不改软件/付费。原始rec图4代表性合成形状（1/48、1/128、1/677、2/95），每profile1/2/4独立会话释放及worker线程回归，六平衡顺序block、216预热/432正式+4基准，同图严格winner概率位/CTC/gate逐次核验，4线程自差异整个拒绝、候选偏差明确reject。先验重复block比例/节省/p90/漂移筛选只标followup或inconclusive，不作手机提速声明。实际本地静态/self-test以及缓存x86 B1/W48生命周期smoke一致，非ARM实测。专用tools/bench目录避免触发无关shop回归；独立CI待验。
- 已记录原录像派生归档18359981046有效期限（2027-01-07T20:54:42Z），做长期交接时务必核有效期，避免要求用户重传。用户暂无手机测试，真机指定包、1350/1500ms、可信度及只读动作隔离不变。

### 2027-01-02（中国时间）线程候选严格拒绝、身份污染反例、合成机制敏感性
- 核对上一提交 3a7db9934451732571e1478c562cb99b50d7a531 / CI 53167191163 / job 164640809723 SUCCESS：573 JVM（0失败/错误/跳过）、118 Python、固定签名通过；artifact 18412856286，52909070 bytes，未过期，Actions ZIP SHA256 e84087d0a6d9960c00174304b8eb7b27298de9acb03df94f5288b3d3db376cb0.
- 上一3a7db993主项目573 JVM/118 Python及固定签名、artifact18412856286全部核实通过。
- 独立ARM Linux线程试验53167191354/job164640810258在runner架构/4CPU预检直接exit1，未checkout/下载模型或wheel、未执行native研究，精确uname/nproc未打印，不能宣称知道具体CPU数；不降低前置、无软件/付费/盲重试。
- x86 Android真实线程试验53167191311/job164640809494：APK/0权限/6资产/4ELF/KVM/Instrumentation实际完成16调用、18比较、4个过期0native。4线程自重复及5候选自重复零差，但8次2线程对4基准的原置信位f0每2行×4、f1每3行×2、f2每1行×2共16行次，三帧固定复现，文字/框位/门/shape全部不变。严格报告按设计FAIL，不算对照中位数、不接生产。原始2线程616–732ms vs 4线程1573–2249ms仅该2核x86 emulator单次记录，未过预设一致性，不改变生产4线程、安全门、置信度或称手机提速。完整合法匿名52行入库。
- 棋子裁剪质量：人工开发/异窗保留质量标记（非身份真值），原3个缓存原生ZIP实跑三宽，无下载/原图。冻结暖非white阈≥.135在1600保留暖6仅3拒、误拒13/31普通；1280 5可裁剪仅2拒、误拒13/31；保守warm≥.4同漏拒且误拒8/31与6/31。3个紫青光/面板污染全漏，13缺条合成控制由既有结构拒绝；原120阴性质量未标，不能当误拒率。拒绝新颜色门、不扩图库，两巴德弱锚仍无clean reference。
- 站位纯合成新增test-only机制不确定性（固定敌阵和人工属性，变明示目标规则/射程边界/首击时序）。两站位仅改最近 vs 最低当前HP目标选择即偏好反转，逐规则CONFLICT不可用总分掩盖；一条规则未结算或未完备则联合UNKNOWN。固定a移动b 27格精确oracle、greedy53/beam27同合成rank1.125（4虚构结算均胜）。真实本地Kotlin2.0.21 JVM17 JUnit26/26含新增6均过，旧702布局不确定性回归不改；完整Android CI待验。禁止把手工合成规则用于真实客户端/真实胜率或训练/操作。
- 指定真机0.4.30(34)不变，用户暂无测试时间。不宣称实际购买/整局/真实站位已完成。

### 2027-01-02（中国时间）CC全面检查、同线程数独立配置候选及日志汇总
- 核对上一提交 e91b0116f965c9679bf80d582187f94554df8836 / CI 53167836589 / job 164642838716 SUCCESS：579 JVM（0失败/错误/跳过）、118 Python、固定签名通过；artifact 18412802680，52909070 bytes，未过期，Actions ZIP SHA256 42083b9d6f3896dd1cd62e5a4d8597bf3fbba698fe8bb452bc4fd90c52248afb.
- 从交接eee66e81到上次e91b0116 GitHub compare 实核 ahead41/behind0、159文件；完整主项目CI 579 JVM（新增6合成机制敏感性）、118 Python及签名、artifact18412802680通过。按周期重写PROJECT_HANDOFF顶部当前事实，历史保存。
- x86双线程实验严格负结果（置信度原位差），本次只研究原四线程等待自旋：ORT1.21.1官方原生/Java API支持session.intra_op.allow_spinning默认1、0空闲阻塞等待，inter-op默认sequential不改。仅对独立临时项目的原 ORTSessionManager 精确固定Git blob做一次特定hook插入，拒绝生产/其它路径、重复或源漂移；baseline empty config，候选仅1键值0，same4，其他源/数学/置信门原状。独立4块default/off/off/default原3帧（4预热+12测量、18严格重复/跨profile、4过期0native），CI将验证实际固定AAR bytecode及JNI键再测试；不产生手机或生产早期结论。实际本地注入/拒绝、YAML/bash/Python、报告1真1合法负11畸形静态检查成功；不是本地Kotlin/实际ART执行。
- 新增以后实际手机日志的隐私最小化离线汇总工具：严格schema1两类header及有限JSONL，按固定允许字段统计发布事件（年龄采样在决定后，不能据此独立判断超过1500是否违规）、已知拒绝/阶段、ORT返回子阶段、完全/不完全/三调用数同时上限截断平衡未知、稀疏正常/部分中止、只读局部检查、最近累计bitmap快照。无唯一frame ID不能串联/不能估算全局成功率；缺失/未计时/上限截断不当0，局部只读非实际购买，未回显未知code/原始时间/日志/账号/画面。初版7本地测试实际全过；独立审查发现三个999同时截断不能证明平衡，修正后三类及最终8项本地实际通过，CI待验。未读取任何用户新日志、不要求手机测试。
- 指定0.4.30(34)源码79e401c2/CI53112173563/artifact18389913366不变。紧凑、自旋或线程候选均未部署，禁止宣称真实时效/购买/持有/整局、真实站位已验证。保持1350/1500ms、原置信及只读隔离。

### 2027-01-02（中国时间）四线程关闭自旋的实际候选与身份追溯边界
- 核对上一提交 ca74e9b40c91614f35cfbeb197c9e2f2b3ee0655 / CI 53168656917 / job 164645444363 SUCCESS：579 JVM（0失败/错误/跳过）、126 Python、固定签名通过；artifact 18413546525，52909070 bytes，未过期，Actions ZIP SHA256 40b08de785b7fd37b1134e0dc3b85fbde6a17fd1c3b2217eabad83c61574112f.
- ca74e9b4主项目579 JVM/126 Python（含匿名汇总最终8）、固定签名、artifact18413546525核实；指定真机仍不变。
- 独立x86 Android ART自旋试验53168656933/job164645444440 SUCCESS：原manager精准单hook校验、APK SHA1208b7cb3823075844788a5f9f6ee51bd93e10e3fcd74fa9899a5981ea044fea、0权限/固定模型及三帧/实际Android SDK35，4块同4线程且config_verified、4过期guard 0native、16离线调用和18逐位比较全PASS文本/框/置信位/门/shape。6配对原始elapsed默认3416/3922/2654、2612/3100/2874 →off1330/1387/1175、1237/1372/1419ms，6/6同方向；默认中位2987→1351，配对节省中位1603.5ms，识字native中位2016.5→936.5ms。实际同2核x86 emulator的有限数据、非手机采集/线上发布/时效，默认本runner与此前也有大幅波动，不能据此部署。相较2线程置信位差，本候选保持同4与严格位等，是优先未来ARM手机诊断方向；生产默认不改。完整52行匿名聚合入库。
- 移动身份复核：只恢复已有99MB 1Hz衍生SHA与1933索引，不下载完整录像。1057旧Bard候选第7格至1091有近似顶部号角、但1092–94整排消失/黑屏/强化遮挡断点，1101–02干净外形不证明同实例且邻接旧1104窗；1194第4格在1196后续交易/同步光效到1197两外形消失，1198后多交易，至1247无连续隔离参考，不能猜合成或销售。未发现新洁净静态参考或加里奥；停止扩大原窗、不新增模板/训练/动作。缓存原生图本轮未重新读取，历史证据与新目视区分。
- 用户无真机时间，保持0.4.30(34)79e401c2/18389913366、1350/1500ms、置信门及只读隔离。后续独立ARM Linux同4线程spin位等筛查仅在实际可用原生架构上执行，不宣称Android ARM性能。

### 2027-01-02（中国时间）独立Linux ARM64同四线程spin位级核查准备
- 核对上一提交 4d4904f98b2decdebaefc0e0489a5f9100e31795 / CI 53169481646 / job 164648104656 SUCCESS：579 JVM（0失败/错误/跳过）、126 Python、固定签名通过；artifact 18413501867，52909070 bytes，未过期，Actions ZIP SHA256 1525f27e0ab41fbde7eb506dd9ecb03607946656d17e0a91e035e7b204afd198.
- 上一4d4904f9主项目579 JVM/126 Python、固定签名、artifact18413501867实核成功。x86 Android关闭自旋优先诊断候选已记录。
- 新独立Linux ARM64 correctness-only路径：不是上次失败的1/2/4性能预检重试，保持默认与关闭spin都4线程、相同原图/CPU EP/ALL_OPT/default sequential；真Linux aarch64+原生pybind ELF是强门、打印实际uname/nproc/affinity，CPU数不作性能指标，也不输出任何时间/吞吐。标准免费native runner、不Android宿主仿真、不付费、不下载视频、无APK发布。固定原det/rec/config及已核3个ARM wheel SHA。4个rec合成输入加1个det合成输入，D/O/O/D、模型会话逐次释放/worker还原、40调用、35冻结默认比较（20off/default）、30同配置重复，全dense原始位（含非winner）、winner/prob/CTC/置信门。任何差异/配置/shape/生命周期错误则失败，不能据此启用生产候选。
- 本地真实Python/YAML/bash静态和纯NumPy反例self-test过，模拟报告验证正常和非winner单bit差严格拒绝；云重置缺实际ORT依赖，未恢复大下载、未执行真ARM模型。本次独立ARM CI及主Android CI待验。即使通过只验证该Linux native有限合成样本，不证明Android ARM/手机时延。指定手机保持原版本，安全与置信/只读不变。

### 2027-01-02（中国时间）ARM原始输出范围异常定位与完整既有组保留的scope研究
- 核对上一提交 8c2d28f39f4af720094539a80d3001eb049ca2c4 / CI 53170226358 / job 164650425742 SUCCESS：579 JVM（0失败/错误/跳过）、126 Python、固定签名通过；artifact 18413806940，52909070 bytes，未过期，Actions ZIP SHA256 47e5755b73fbc778f8ae43c007c3086efd59ceb89c196c4f497dcd3b4d0d7d0b.
- 上一8c2d28f3主项目579 JVM/126 Python与固定签名/18413806940实核成功。独立ARM correctness-only 53170226474/job164650426029实际uname=aarch64、nproc=1（logical/affinity4），固定det+rec+config与三个ARM wheel SHA和ELF183均通过。第一个完整研究中在 snapshot finite/[0,1]严格原门退出Invalid output range，未到有效parity报告；不推断spin引起或已验证真实ARM，不计算任何速度。现仅在范围拒绝时新增匿名kind/profile/block/case/repeat/nonfinite/<0/>1计数及oneULP/subnormal子计数，不输出原值、不允许容差、不变化原失败门，不继续partial parity。合成7元素/fakeSession异常拒绝及无结果/正常无输出、本地静态通过。仅在原已审核workflow做一次针对性诊断重跑，不放宽原1/2/4性能门/不新增模型或其它ARM workflow。
- 识字native高耗时另一条独立scope证据：明确区别前次先滤框后重分组（数值/范围不等价）与当前完整原调度。全检测、全部裁剪、阅读顺序16原框/600k raw cap、等宽组最多4不变；只有组内无任何原固定诊断ROI成员才跳过整组，混合组全部原输入/order/shape/bytes完全保留并独立重新执行，额外外域输出明确弃用、未见域UNKNOWN，不发布完整帧、不作购买授权。8边界+1000合成随机调度实过，符号输入52,187 slots/38,298原组；保留所有scope ID且混组不裁，人工合成计数不代表真实节省。新增独立CPU-only真实22幅度回放（11×1280/1600），只取已授权40.7MB衍生ZIP固定SHA，不重传完整视频；8个原源码Git blob、模型/依赖固定，全原组vs保留组实际输入bytes/hash和winner/prob位/CTC/置信门严格对照，比较逐帧完整与限定领域注释字段；仅匿名计数JSON双报告验证，负例保留并失败。缓存丢失故本地真实native=0，静态/合成及1成功1负8畸形解析实过，独立CI待验。全部裁剪仍执行，不能将skipped crop pixels当实际裁剪时间节省。
- 所有研究不改生产/指定0.4.30(34)、1350/1500、置信与只读隔离。用户暂无手机时间，真实购买/持有、整局、站位与手机时效无新证明。

### 2027-01-02（中国时间）限定区域完整既有组真实CPU复验与ARM异常定位结果
- 核对上一提交 34d7a30fe4b2678fe435f5ca3e466b2b50f7faa9 / CI 53170722126 / job 164651990179 SUCCESS：579 JVM（0失败/错误/跳过）、126 Python、固定签名通过；artifact 18413643320，52909070 bytes，未过期，Actions ZIP SHA256 7912f51be731bb14d3a880397af3bf414ad7289c556d70f177e2dc8b6fadba4c.
- 34d7a30f 主Android 579 JVM/126 Python、签名、artifact18413643320成功。
- 第二次ARM correctness-only 53170722451/job164651991413真实范围诊断：block1/default/det/b1h480w1088/repeat1，522240输出元素中6个有限<0且非subnormal，0非finite、0>1。原检测模型、默认自旋在虚构输入范围门即失败，尚未得到default/off完整判定，不能将异常归于spin或真实设备；保持原严格拒绝，停止重复CI、不剪裁/不容差、不用于生产。实际native aarch64但nproc=1，无Android ARM或性能结论。
- 独立 whole-group scope CPU实际原22幅度回放53170722178/job164651990419 SUCCESS。1280原546批→431、593行→475保留、115/546约21.1%批/24.1%归一化识字像素跳过；1600原575→439批、623→477行、136/575约23.7%批/26.0%像素。共952个真正重跑保留行，原请求形状/ID/输入位SHA、winner/prob raw bits、CTC/confidence/gates全0差；scope可见461+472行，混组14+5额外行虽执行却拒进scope输出。逐帧既有注释字段full、full scoped、subset一致，1280回合9/11金币8/9经验9/9名称8/11价仅2/11，1600回合10/11金币7/9经验9/9名称8/11价仅3/11；未知仍未知。只证明此批有限范围CPU保留组，不省全检测/裁剪，不是实测时延或全帧覆盖/购买。实际两行匿名JSON存证。建议进一步isolated Android定向验证；不改生产、不把部分结果升格。
- 用户暂无手机时间。真机0.4.30(34)仍原指定，1350/1500ms、置信门与只读隔离不变。

### 2027-01-02（中国时间）实际Android范围原组对照准备
- 核对上一提交 113c6bf9bd703daae98a54993f4cd87218d83942 / CI 53171194906 / job 164653483148 SUCCESS：579 JVM（0失败/错误/跳过）、126 Python、固定签名通过；artifact 18414790339，52909070 bytes，未过期，Actions ZIP SHA256 a68542afe4d83e0ef23b6815bfe1f7d8a0f0cc3d530204fd9760b498880b0336.
- 上一113c6bf9主Android 579 JVM/126 Python、固定签名、artifact18414790339已核实。原22幅度CPU scope保留952行全部位等、批少21–24%，真实字段有限。
- 新独立Android x86 ART只读scope对照：仍原dense/4线程默认spin，不混入其他配置；复用原29源、3固定JPEG与原3模型，仅临时精确 OCREngine blob cc705eb0 与原manager/width/CTC SHA核验、三处可逆hook（原groups构造后按已有3 scope quad中心记录/整组无成员才skip；native后记实际shape；每执行行内存记录，只有scope candidate原域内行可返回）。原检测、裁剪、16 lookahead/600k/raw、等宽≤4、顺序均不改变；混组额外仍执行但不返回、其余UNKNOWN。所有计划ID/order/shape/raw crop geometry/quad bits/实际executed序列及所有执行行（含混组额外）的文字/置信原位/gate与完整基线比较；并不声称Android全dense raw winner位（此前Python证据）。每次3帧+f0预热、四块full/scope/scope/full16调用/12测量、18比较、4过期before_bitmap零native。匿名计划/执行/跳过/withheld/阶段计时；跟踪也有额外开销，不用来推算真机或完整帧性能。
- 临时原始授权40.7MB派生ZIP/三冻结成员SHA、cache-read-only+--no-build-cache、0权限/不发布APK、不输出任何原图/识别串/坐标、不触发操作。实际本地精确注入/重复和路径拒绝、YAML13/bash/Python静态与合格1/合法负2/畸形12解析实过，缓存重置未本地Kotlin/实际ART运行。主Android及独立CI待验；原1350/1500/置信门、指定真机0.4.30(34)不动，用户暂无测试时间。

### 2027-01-02（中国时间）Android范围原组验证真实成功及native主动终止核查
- 核对上一提交 69c47a8ddb942fb202786b6bcb7d003d612edac4 / CI 53171655079 / job 164654980243 SUCCESS：579 JVM（0失败/错误/跳过）、126 Python、固定签名通过；artifact 18414452154，52909070 bytes，未过期，Actions ZIP SHA256 a17aa8672fad1657ce8454ad3003bfdd4e07fc4ef5a0f9d74d27fe1ef5175a9c.
- 上一69c47a8d主Android 579 JVM/126 Python、固定签名、artifact18414452154真实核验通过。
- 独立Android x86 scope实际53171655119/job164654980252成功，APK SHAfa86718ecebe7987a1c2a952e6fe0b6b1963b9659ce2d8d38132c8eb2d3a7687，精确临时三hook及真实KVM/API35/0权限6资产、严格52行/Android成功码。16真实调用12测量、18逐位检查plan/execution/IDs完全正确、所有执行行（包括隐藏混组额外）的文本/框原位/置信原位/门mismatch均0；4过期before_bitmap零native。f0原50→39批，54→43scope，f1原54→45，57→48计算/45scope（3额外隐藏）；f2 47→37，48→38。8候选调用原402→320批、跳过82；原426行→344计算→338scope，6混组额外必不返回。6配对原始elapsed均缩短（scope1337–1782ms vs full1542–2375ms），仅固定x86两核数据，scope不等于完整帧，包含额外trace、仍全检测裁剪、无手机采集/发布、不能推断手机时效或真实操作，不得与spin时间合并。完整匿名52行入库；保留为明确范围的独立快速诊断研究，不生产发布。
- 另核对ORT1.21.1官方C API/Java/JNI及固定native源码：API广告可跨线程请求terminate，但实际普通bool直接赋值/const bool&执行步读未见共享同步，存在需上游确认的race风险，且仅逻辑步/部分子核检查，不是硬kernel中断时限；Java close不join activity run。不能把取消用作时限保证、部分结果或安全许可。保留原cooperative OcrWorkGuard、native之前/返回后保护，暂不创建取消harness/CI、无部署；源码风险核查不是复现崩溃。
- 原定0.4.30(34)仍不换，1350/1500ms、置信门、只读隔离不变；用户暂无手机测试，不宣称真实购买/持有/整局或站位结果。

### 2027-01-02（中国时间01:26）用户要求交还6.3，最终收尾
- 核对上一提交 49e1619b381c57de978571337c9fabe6cefcd898 / CI 53172351900 / job 164657153427 SUCCESS：579 JVM（0失败/错误/跳过）、126 Python、固定签名通过；artifact 18415007147，52909070 bytes，未过期，Actions ZIP SHA256 28abea63f0974a8412a29f89a5cbf09ba4e1877514b7a67c55c22c7f1ac0160f.
- 从指定基线eee66e81587bd9d031682f383b15482d361caad3到上一49e1619b，GitHub实际compare ahead48/behind0、186文件，分支实际HEAD与已验SHA一致。主Android最新成功579 JVM/126 Python、固定签名及artifact18415007147；无其它未保存实质开发。指定旧真机包79e401c2 / 0.4.30(34) / 18389913366 核对未过期（2027-04-01T08:19Z），不替换。重写PROJECT_HANDOFF顶部以便下一助手不重复读取过长日志和已失败路线。
- 保存最后一项独立设计：未来用户有空时，一个ARM64合成独立诊断上一个按钮串行Bitmap/CHW、compact原图与资源、同4spin原det/rec，三项各自strict parity/失败/未运行，匿名本地checkpoint、无权限/游戏/原图/操作/网络上传；复用ORM已核ARM ELF和现有x86 fixture，Quickbird ARM Android实际ELF两库需从固定AAR新核验，非Linux/Android x86哈希替代。33资产预计复用共享rec、真实设备内存/耗时未知；仅未来评审compile-only、不新建workflow/源码/发布/用户现在无操作。ARM实际default det合成负值严格拒绝边界也不放宽。只需设计供下一助手选择，不称已实现。
- 用户要求交接后停止新增开发或后台写分支。最后文档提交只等待自身Android CI核对；聊天交付最新验证结果及可复制交接段落。后续只保留已安排的派生归档临期只读核查（不修改分支、不启动CI、不与6.3并发开发），警报仅当仍依赖过期且无替代方案。仍不声称首格实际购买/整局/真实站位或手机时延通过，1350/1500ms、原置信与只读隔离不变。

## 2027-01-02 — 接回 CC，核对 ARM64 原生库与构建
- 实核 eee66e81..7f48c479 为 49 次快进、0 落后、187 文件。53173233479 / 164659920409 成功，579 JVM 无跳过、117+9 Python、签名通过，18414168664 未过期，ZIP 52909070 字节，SHA256 987bb66ea5b51567bcae2304cc9b473db0ca83f12488969c6b6377a05d7889fc 下载吻合。指定包 79e401c2 / 18389913366 未过期。工作区为独立副本，GitHub 为准。
- 解出 ARM64 两模型与四个相关共享库，大小和摘要固化于 tools/arm_spin/native_check.py。独立解析 ELF 后 ORT 两库最小 PT_LOAD 16384，OpenCV 两库 4096，不据此推断用户设备页大小或加载结论。本地两项测试通过，嵌入 APK 四库逐项一致。新增只读 CI 从固定原始 AAR 复核，结果待回填。
- 用户暂无手机时间。下一步优先设计中独立 same4 合成路径，无 OpenCV、无图像、无生产签名与发布。保留 Linux ARM 默认 det 范围失败的严格拒绝；不改线上策略。

## 2027-01-02 — 独立四线程自旋正确性与计时诊断
- 761f10a9 / 53174176612 / 164662859902 成功，579 JVM 无跳过、119+9 Python、签名成功，18415158031 未过期。53174176755 / 164662860429 通过，固定原始 AAR 四个 ARM64 ELF 与此前 APK 字节完全一致。依赖分离防止 OpenCV 加载影响本项。
- tools/arm_spin 独立工程，零权限、独立包名、无游戏画面或生产集成，串行四线程 default/off/off/default，原始 det 与 rec 交替顺序，各 5 输入重复两遍。输入 SHA 按此前 NumPy 基准逐个重建，本地 Java 5/5 一致，CI 脚本语法自检通过。所有 dense 位、一致性、置信门、输出范围严格检查，原生边界软中止，不终止正在运行的 JNI。第二遍推理计时只在完整校验后显示。不涉及正式程序或用户录像。
- 新 CI 待核。ARM 仅临时编译、验包后清理，KVM x86 仪器运行同一诊断内核，不能替代 ARM 设备或评估游戏延迟。请先核两项 CI，失配不得容差放宽、未通过不部署。

## 2027-01-02 — 分开识字与检测证据，保留真实负例
- 4cba53cf / 53174651788 / 164664378532，579 JVM 无跳过、119+9 Python、签名成功，18415618783 未过期。独立 53174651808 / 164664378371 FAILURE，ARM 编译验包通过（47025118 字节），x86 实测 b1_det_4_r1，3 个负值、0 非有限、0 高于 1，calls=9 cross=4 off=0 same=4。原默认失败，不能据此归因关闭自旋。
- 新增独立 REC_V1 先行 32 次，完整项仍使用独立会话 40 次且原校验不变。新增 tools/diagnostics/spin_report.py 和 5 测试，本地全过，YAML/bash -n 通过。仅逐项完整成功做配对，拒绝混合行、缺失、异常。x86 不计提速。在独立 CI 仅将完全匹配原失败且取消、无计时的结果记录为 FULL_REJECTED 负例回归，仍不具备完整正确性，其他异常继续报错。待新 CI。
- 两份原录像派生身份归档已重新下载并核 SHA，下一步对照 1280 与 1600 的同帧跨尺度可用性；无真机、无发布或线上变更。

## 2027-01-02 — 同场双尺度移动外观核验
- 从 18359981046 与 18205172072 两个实测 SHA 一致归档，复用现有检测、七参考外观及双过去直接锚点；只读回调不改基准。原 1600 图和取样 1280 同一候选双向唯一且中心对齐才纳入，禁止未来证据。新增 3 测试通过。
- 实跑 155 普通查询、404 在库/缺席配对，配对静止 24/24、移动 5/7、补充 4/4 合计 33/35，较 1280 只多一个霞，阴性误认 0/120，缺席误认 0/202，在库 187/202。没有新巴德参考或移动突破。原图不可由 1280 放大替代，耗时未验，留在研究。命令见 docs/PAIRED_SCALE_IDENTITY_ZH.md。
- ded6b5cd 的 53175261666 和 53175261679 启动，新检查点 CI 待核。下一步核独立诊断及敌方站位与规则同时不确定时的合成策略。

## 2027-01-02 — 独立识字实测、同帧回放与站位逐场对照
- ded6b5cd / 53175261666 / 164666317805，579 JVM 无跳过、124+9 Python、签名成功，18415028243 未过期。独立 53175261679 / 164666317267 成功，ARM 只编译验包 47025118 字节。x86_64 API35 识字 REC_V1 PASS calls=32 cross=28 off=16 same=24。完整项 FULL_REJECTED，原默认 det 仍严格拒绝 3 负值，无完整时长和部署结论。Android ARM 尚未运行。两者不能混用。
- 8bfaeb6c / 53175559660 / 164667241645 主构建 579 JVM 无跳过、127+9 Python 全过，固定签名通过，18415911818 未过期。
- 站位仅 test-only，在敌阵与机制同时不确定时保留逐场同距顺序。在本地独立 Python 枚举 27×8 虚构对照，原 (0,1)→(1,6) 综合分提升但 1 改善/3 退步/4 平；保守约束不选。另 (2,0) 出发有 4 个不退步且改善的布局，均 4 胜 4 同归。新增 4 JVM 回归待 CI，未改主程序或指定包。后续可核模型输出链、独立来源和战斗规则，不把合成数据用作真实胜率。

## 2027-01-02 — 合成站位验证通过，检测末节点分离定位
- 2625551e / 53175913715 / 164668365298 成功，583 JVM 无失败无跳过、127+9 Python、固定签名通过，18416610531 未过期。包含 4 个合成联合回归；当前仅 test-only，真实战斗未验证。
- 7f48c479 的 APK 实取原 det 固定 SHA，独立读取 ONNX 242 节点、IR10/opset14，唯一 fetch_name_0 为 Sigmoid(Add.221)。新增 x86_64 模拟器专用隔离定位（原图、移除末节点的前缀图、独立单 Sigmoid 图）。统计非法值和拆分与原图逐位差。不得修剪负值、替换线上计算或给完整项计时。ARM 工程及线上源码不变。
- 本地 Python 语法、YAML、bash -n、内嵌解析器语法通过。新 CI 待核。依据 X86_TAIL_LOCATION_ONLY 判断是否同位复现；实机仍需独立核对，不能外推。

## 2027-01-02 — 检测末节点复现与分支检查点
- 612246ab / 53176304563 / 164669607831，583 JVM 全过无跳过、127+9 Python、0.4.30 (34) 固定签名通过，artifact 18416805393 未过期。独立 53176304623 / 164669607481 构建 ARM 47025118 字节，未发布，未执行 ARM Android。x86_64 API35 REC_V1 32/28/16/24 严格核过，完整项仍严格拒绝，同负例，不计时。
- X86_TAIL_LOCATION_ONLY：522240 项，原始 det 与末节点单独 Sigmoid 均 3 负值且同位置，0 高值，0 位差，三个位置的双精度参考均为正。证据及派生图哈希见 docs/ARM_SPIN_SINGLE_PROBE_ZH.md。没有开启 off 才出现负值的证据，不改阈值。后续以单节点受控合成输入定位数值边界；不从 x86 推断 ARM。
- 自 7f48c479 至 612246ab 核对 6 个快进提交、29 文件，主源码无改动。工作日志仅追加，核远端摘要、关键代码与暂存文本一致；本地现有子集 29 Python 测试通过。旧指定包 18389913366 再核未过期。临时视频归档与 APK 副本清理。最后只补文档，按规范后续检查点回填其 CI。

## 2027-01-02 — 暂停开发并交接 Codex（仅两份文档）
- 接手基点 7f48c479 到 2f3e79091c2332f64b66f79791b97870d3a4662d，7 次快进、0 落后、29 文件，无 app/src/main 变更。交接前 CI 53176916829 / 164671551716 SUCCESS，583 JVM（失败/错误/跳过均 0）、Python 127+9，com.chesscoach 0.4.30 (34) 固定签名验证通过。未过期 artifact 18416433921，52909070 字节，Actions ZIP SHA256 804eebb748b2f8d6fa6ce9ec9f1c45e13039f294ed45315600fd71a20dbf83b9。指定真机包维持 79e401c2 / 53112173563 / 18389913366，已核未过期。两者勿混同。
- 工作区为无 .git 的临时副本。逐项核对 52 个非缓存文件，除末尾空白外 CaptureService.kt 对应 845862f5、s19_19_2d_balance_overrides_zh_cn.json 对应 9c4d92d4，均为旧副本，其余与当前远端一致。已完成修改已入库，无待保存的半成品代码或独立分支。待研究事项仅记录，不算已通过。
- 独立 53176304623 绿色包含 FULL_REJECTED 负例。x86 识字通过，完整检测严格拒绝，ARM 未运行；无关闭自旋提速结论。下一步先查单节点 Sigmoid 数值边界，再查独立移动样本及国服 S19 真实战斗证据。只读数据不得触发购买，保留 1350/1500 ms 及现有可信门。用户暂无真机时间，首格实购、整局自动化及真实站位均未验证。
- 本轮最后提交仅 WORKLOG.md 和 PROJECT_HANDOFF_ZH.md。提交后只读核对同 SHA CI、签名、测试和产物，不继续写分支。Codex 接手时先核远端最新 HEAD，补记本次交接提交的验证结果，再按摘要接续。

## Codex 接手检查点（基线 379d5175）

- 已核 CI 53177567541 / job 164673602444 成功，583 JVM、127+9 Python、固定签名通过，artifact 18416726710 未过期。指定真机包仍为 0.4.30 (34) 79e401c2 / 18389913366，未过期。保留 1350/1500 ms、可信门和只读隔离。
- Linux x86_64 CPU 四线程 ORT 1.21.1，onnx 1.17.0，运行 python tools/arm_spin/sigmoid_grid.py。单节点图哈希与 612246ab 实验相同。粗扫 [-31.875,31.875) 步长 1/8192 有 1 个上越界。另穷举绝对值 [14,20) 两侧各 4194304 个 float32，负值 0，上越界 20（含粗扫点，不叠加），输入极值 17.482065200805664 至 17.993553161621094，非连续，均输出 1.0000001192092896，双精度均在开区间。重复及循环移位 1/7 还原均逐位一致。严格拒绝，脚本退出成功仅代表测量完成。
- 未复现 Android 负值，不能推断 ARM。下一步在 Linux ARM64 同版本复跑并比较，再独立验证 Android。未改主程序，未验证实购、真机或站位。当前提交 CI 待核，单方继续开发。

## Linux 跨架构测量（基线 8eceeebd）

- 新增只读 Actions 双平台同版本矩阵，独立运行 sigmoid_grid.py，无 APK 或签名。YAML 本地解析成功，Intel Xeon 8573C 重跑输出完全一致。按 job 核对实际机器、图哈希、区间及越界，测量成功不表示正确性通过。未动生产逻辑。
- 8eceeebd 主构建 53178473852 和路径触发的独立 53178473992 在跑，新矩阵待核。下步核对两架构结果与 Android 证据，真机包及安全限制见下。

## 当前交接（Codex，基线 be4d8479）

- 已核 53178607623 / 164677025071 成功，583 JVM、136 Python、固定签名通过，artifact 18416394582 未过期。8eceeebd 主构建 53178473852 已取消，独立 53178473992 成功复核 Android x86_64 原图与拆分同位 3 负、522240 项零位差，完整仍拒绝。
- 53178607812 同图 Linux 双平台穷举 14 ≤ abs(x) < 20 的 float32，ARM64 负 1103391、上越界 281，x64 负 0、上越界 20。两者均拒绝。详见 docs/ARM_SPIN_SINGLE_PROBE_ZH.md。下步对 Android AAR 比较相同位模式。ARM 手机未运行。
- 本次仅文档，CI 待核。指定真机包保持 79e401c2 / 18389913366，1350/1500 ms、可信门及只读隔离不变。录像身份和国服 S19 站位未新增验证，见历史交接。

## 当前检查点（基线 6df799c8，Codex 单方写入）

- 已核 53179013821 / 164678195260 成功，583 JVM、127+9 Python、固定签名通过，artifact 18417656063 未过期。
- 只在临时 Android x86_64 API35 定位程序复刻 sigmoid_grid.py 两套输入，四线程，重复和移位 1/7 逐位核对。另取前缀产生负值的输入，移到全零张量开头重放。仅输出整数统计。工作流 YAML 和内嵌 Python 语法本地通过，编译和实跑待核。
- 若中断，CC 先确认单方接手，git fetch origin 后检查 origin/ppocrv6-android-experiment 和同 SHA 两项 push CI。核 X86_GRID_ONLY、X86_TAIL_LOCATION_ONLY、FULL_REJECTED 与主包测试签名，回填结果。与 53178607812 对照，不能当作 ARM 手机结果。指定 79e401c2 / 18389913366 不变，1350/1500 ms、可信门和只读隔离不变。

## 当前检查点（基线 782151c7）

- 53180070546 / 164681539927 已核成功，583 JVM、136 Python、固定签名通过，artifact 18418161160 未过期。独立 53180070518 / 164681539573 待核。模拟输入本地检查报告解析和重复项拒绝通过。
- 仅测试目录新增联合场景非支配集合和 3 项 JVM 测试，27 格对照、互有优劣及不完整拒绝。见 docs/JOINT_FORMATION_SYNTHETIC_ZH.md。合成战斗共用同一模型，不代表已核实国服 S19。当前 CI 待验。
- 若中断，CC 先核远端 HEAD 及上述独立实验 X86_GRID_ONLY 和本提交主构建。生产、指定包、可信门和时限不变。

## 当前交接给 CC（Codex 完成此文档提交后停止写入）

- 最近代码 d215d77a / 53180421495 / 164682645753 已核 586 JVM、136 Python、固定签名通过，未过期 artifact 18418675055。新增 3 项站位测试通过，27 格非支配集合与逐对比较一致，仍是合成，未核实国服移动 S19 的真实战斗规则或胜率。
- 782151c7 / 53180070518 实测 Android x86_64 粗扫负 114476、上越界 3，密扫负 1103391、上越界 281。与 Linux ARM64 计数相同，未核逐点一致。三处负值换位补零后 3/3 逐位复现，完整仍拒绝。详见 docs/ARM_SPIN_SINGLE_PROBE_ZH.md。未测 ARM 手机，未部署。
- CC 恢复：git fetch origin 后 git log -5 origin/ppocrv6-android-experiment，核对工作区和单方写入，快进同步。此提交仅文档，按实际 HEAD 查 push CI、签名、测试和产物，下个检查点补记。全部修改已在开发分支，无半成品分支。
- 下一步优先核国服移动 S19 真实机制与属性来源，禁止借用 PC 或其他赛季。身份按 docs/PAIRED_SCALE_IDENTITY_ZH.md 查独立遮挡/换位窗口，巴德仍缺参考。诊断可对比逐块输出与越界位置摘要。指定真机包 0.4.30 (34) 79e401c2 / 18389913366 不变，用户暂无空。保留 1350/1500 ms、可信门及只读隔离，不用于购买。未验证实购、整局自动、实战站位。

## 当前检查点（用户指示 Codex 续做，基线 16d55fe6）

- 远端仍为上次交接 SHA，核 53180886739 / 164684126194，586 JVM、136 Python、固定签名通过，18417527938 和指定 79e401c2 / 18389913366 均未过期。未见其他提交。
- 本地校验固定官网棋子 SHA，94 组 376 行九字段，三星生命值按二星 ×1.8 仅 49/94，三星攻击力按一星 ×2.25 为 85/93、二星 ×1.5 为 66/93，另 1 零基数。拒绝统一补值。新增 3 测试，相关 16 项本地通过。详见 docs/JCC_STAR_STATS_ZH.md。主构建和独立官网复核待验。
- 下一步查真实客户端星级属性锚点和具体结算证据，禁止官网版本自动映射或混入 PC。未改主程序、指定包、1350/1500 ms、可信门或只读隔离。若中断，CC 核远端同 SHA 两项 push CI 后再接手。

## 最新交接（Codex 完成 9f3d1e4e 复核，文档提交后停止写入）

- 主构建 53231834012 / 164846488024 成功，586 JVM、130+9 Python、固定签名通过，artifact 18438946002 未过期。腾讯官网独立 53231834098 前两次分别在 race 握手超时和 index 断连，第三次 job 164848482327 成功。16 项审计测试通过，不重复计入主构建。原脚本本地七源也完整通过，45 行 STAR_ 汇总与 CI 逐行一致，图鉴展示费用及身份 94/94，历史一星字段 10/10。
- 见 docs/JCC_STAR_STATS_ZH.md。四费按二星生命 ×1.8 推三星仅 1/22，五费 0/19，七费 0/4。不能用固定倍率补星级，官网模式与客户端 19.2d 对应关系仍待核实。下一步从原录像查有明确星级、棋子和属性面板的片段，先区分装备羁绊影响。缺证据保留未知，不导入线上。保持指定 79e401c2 / 18389913366、只读门和 1350/1500 ms。
- CC 恢复时先核远端分支和单方写入，再查此文档提交同 SHA 主 CI。未留未提交源码，无独立分支。

## 当前检查点（用户指示 Codex 续做，基线 bf2c2c57）

- 复核 53232668765 / 164849156733 通过，586 JVM、139 Python、固定签名成功，18439505448 未过期。原 1Hz 归档 18160810197 SHA 匹配，扫描 1933 帧，552、569、1745 秒看到右侧棋子详情。新增只读独立原视频 4Hz 面板筛查，限定原视频大小和 SHA，仅保留候选右侧裁切及逐帧摘要两天。本地 2 项测试通过，低分辨率回放 3 处命中、3 和 1367 秒排除。
- 本次主构建与独立 video-stat-panels 待验。若中断，CC 核远端同 SHA 两项 CI，复核 index.json、星级和装备修正，不能把面板直接当裸属性。无生产改动，指定包和所有安全门不变。

## 最新交接（基线 3bf9f333，Codex 完成本检查点后停止写入）

- 主 CI 53234892064 / 164856411403 成功，586 JVM、141 Python、固定签名通过，18438953689 未过期。独立 53234892210 / 164856412063 在完整原录像 7734 个采样筛出 13 帧，artifact 18439782514 留两天，逐帧哈希已核，可用 tools/board/extract_stat_panels.py 重提。
- 四段人工复核及固定官网同星对照见 docs/JCC_STAR_STATS_ZH.md。一星卡特琳娜、瑟提空装备栏各 8/8 同值，装备盖伦 7/8、蒙多二星 4/8。当前法力不与初始法力比较。新增离线复算脚本，相关 4 测试本地通过，本次 CI 待核。
- CC 先核远端 HEAD 和单方接手。下一步优先查同实例装备前后与无装备二星独立样本，单局不证明补丁或机制。未改线上、1350/1500 ms、只读门及指定真机包 79e401c2 / 18389913366。

## 当前检查点（用户指示 Codex 续做，基线 b58e47fe）

- 复核 53235561739 / 164858613503，586 JVM、143 Python、固定签名通过，18440870630 未过期。指定真机 79e401c2 / 18389913366 未过期，不变。
- 新增独立 video-native-panels 工作流。原视频逐帧检查 8 个属性图标，至少 5 个命中，摆脱绿色血条条件。按解码序号核对整数 PTS，拒绝缺失、倒序和短片。锚点来自 4Hz 已知窗口，13 张旧裁切均 8/8，不能据此推算召回。2 项单测、合成 15 帧 ffmpeg 时间戳解析本地通过。旧工具未改。
- 当前两项 CI 待验。若中断，CC 先确认单方接手，再核同 SHA 的 index.json、候选摘要和时间分组，优先核新窗口及装备变化。仅离线研究，未改生产或任何操作门。

## 最新交接（基线 ce45a196，Codex 完成本检查点后停止写入）

- 主 CI 53240985911 / 164875957096，586 JVM、145 Python、固定签名通过，18441339308 未过期。独立 53240985945 / 164875957173 成功，18442133209 留两天。全 109467 帧逐帧扫描得到 189 张裁切，SHA 逐张匹配，仍仅 4 段，未找到二星空槽或可确认换装配对。
- 新增回放统计，蒙多显示 72/80→79/80→80/80 的相邻帧已目视核实，两次显示更新相隔约 308–361 ms，不能推断回蓝来源、周期或施法。详见 docs/JCC_NATIVE_PANEL_DYNAMICS_ZH.md。本地 7 项相关测试通过，本次 CI 待核。
- CC 先确认单方接手并核远端同 SHA CI。无需重复同一面板扫描。下一步可对齐蒙多窗口与全屏战斗状态，或从已有独立站位窗研究逐场结算。未新增真实胜率、实购或自动化证据。指定 79e401c2 / 18389913366、1350/1500 ms、可信门和只读隔离不变。

## 最新交接及周期检查（基线 f021ea03，Codex 完成本检查点后停止写入）

- 53241671743 / 164878170152 成功，586 JVM、148 Python、固定签名通过，18442417629 未过期。379d5175 至 f021ea03 已复核快进 12 次、0 落后、25 文件，WORKLOG 原文保留，app/src/main 无变化。12 次主构建 11 成功，8eceeebd 的 53178473852 取消，6 项独立最终均成功。四个 workflow 只读，取远端变更子集本地 25 项 Python 回归通过，重放数值、面板和时序证据。工作区为临时副本，以 GitHub 为准。
- 本次另核 18160810197 原 1 Hz 归档哈希和 12 张全屏上下文。2-7 盖伦准备、卡特琳娜战斗，4-6 瑟提准备，5-5 蒙多战斗。空装备栏且准备阶段只有瑟提一例。新增人工标记、索引检查与 2 测试，面板相关 11 本地通过，见 docs/JCC_NATIVE_PANEL_DYNAMICS_ZH.md。当前提交 CI 待核。
- CC 若接手先确认单方写入并检查远端 HEAD、同 SHA CI。避免重复面板扫描。站位下一步优先研究已有战斗窗口的逐场结算证据，不把满蓝或战斗画面视作已放技能或胜负。未改运行时或指定 79e401c2 / 18389913366，保留 1350/1500 ms、可信门和只读隔离。

## 当前检查点（用户指示 Codex 继续，基线 8ec8bafa）

- 复核 53242012017 / 164879274975，586 JVM、150 Python、固定签名通过，18443285894 和指定 79e401c2 / 18389913366 均未过期。
- 新增回顾脚本和四项本地通过测试。校验 18160810197 原 1 Hz 包与 22 窗索引，人工核对阶段、黄圈数字和连胜败计数，程序复核历史标记与徽标。16 弱胜、4 弱负（333/606/863/1146），1864 特殊、1911 终局缺历史。正式 22 场仍未知，训练准入 0。见 docs/ROUND_MARKER_REPLAY_ZH.md。
- 当前 CI 待核。下一步核对与站位证据的时间关系，严格隔离未来结果与开战前输入，避免把同源弱方向当训练标签。生产、1350/1500 ms、可信门与指定包不变。

## 当前检查点（基线 88c1bd44）

- 主 CI 53243737397 / 164884764045 成功，586 JVM、154 Python、固定签名通过，18442884372 未过期。新增时序和站位覆盖审计，原 132 帧档与密集档实跑，7 项相关单测通过。
- 徽标在 19 场可定位变化，相对 e 为 −8 到 +8 秒。旧 e+4 两种分辨率均 15 个新值、5 个旧值，不能直接当已结算。20 个回顾窗口中 13 个有双边部分格位，6 个面板风险、1 个缺视角，筛选存在明显偏差。详见 docs/ROUND_MARKER_REPLAY_ZH.md。
- 当前 CI 待验。下一步复核变化后时点在原分辨率的表现；绝不使用后验画面预测开场。保持正式结果 UNKNOWN、训练 0、原应用与指定包不变。

## 当前检查点（基线 b3603f50）

- 主 CI 53244136807 / 164886036344 通过，586 JVM、157 Python、固定签名通过，18442659352 未过期。
- 新增时间顺序徽标变化定位，不用后验参考或 e。旧 1 Hz 档 18/22 触发，190/261/1864/1911 弃权。包括旧 e+4 仍未更新的 5 场。只选复核帧，不判断胜负。11 项相关本地测试、合成视频裁切通过。
- 本次主 CI 与原视频 4 Hz 独立工作流待核，查看 BADGE4 的 s 和相对 tick，按 docs/ROUND_MARKER_REPLAY_ZH.md 与 BADGE1 交叉验证。不要从同局重复采样推断泛化。未改生产、指定包或动作。

## 最新交接（基线 384ca194，Codex 完成本检查点后停止写入）

- 已核主 CI 53244479662 / 164887136331，586 JVM、161 Python、固定签名通过，18444071380 未过期。独立 4 Hz 53244479819 / 164887136237 成功，22 个窗口的纯时间日志已保存。
- 时间顺序探针 1 Hz 18/22，4 Hz 19/22，共同 18 场确认时间差不超过 0.5 秒。相同 18 场旧 e+4 徽标与后续一致 13，变化确认帧一致 18。606、1146 均有徽标先变化、黄圈后扣完的反例。此为同局界面回放，非胜率。详见 docs/ROUND_MARKER_REPLAY_ZH.md，本地 14 项测试及复算通过，本次 CI 待核。
- 交接后 CC 先核单方写入及远端同 SHA CI。下一步核 333/606/863/1146 同黄圈血量逐帧稳定时间与身份归属，不将后验数据作开场特征。20 场仅弱方向，22 场正式 UNKNOWN，0 训练。未改生产、1350/1500 ms、可信门、只读隔离或指定包 79e401c2 / 18389913366。

## 当前检查点（基线 402afa14，Codex 继续核验扣血可见时间）

- 主 CI 53244900991 / 164888506025 成功，586 JVM、164 Python、固定签名通过，18444740002 未过期。
- 新增四个血量下降窗口的 4 Hz 原片回顾脚本及独立只读工作流，按黄环形状、图标及数字外观对照前后参考，拒绝多匹配或遮挡。只输出时间和状态，不导出图像或账号信息。3 项本地测试通过，原档 4 个 c−1 锚点均有唯一候选。运行时无改动。
- 下步查本提交两项 CI。RING4 的 A/B/? 分别为前参考/后参考/未知，起始秒加相对 tick / 4；B 连续满一秒才报告确认。需与 BADGE4 对照，不能将黄环重现当成扣血的发生时刻，图标相似不证明账户归属。

## 当前检查点（基线 696c5046）

- 53245155653 / 164889347776 成功，586 JVM、167 Python、固定签名通过，18443623080 未过期。独立 53245155734 / 164889348116 首轮执行成功，但 333 后参考只断续出现、1146 参考拒绝，606 与 863 可连续匹配。
- 原画质黄环上部随血量缩短。旧五点在 63 血的多个样本只命中三点。改为下部及右侧四点全部通过，保留数字与头像校验。原档 1318/1387/1574/1803 开场前 63 血重获匹配，4 本地测试通过。仅本录像观察到的血量范围，不推断低血量泛化。
- 当前独立与主 CI 待验，按同 SHA 的 RING4 报告对照首次实验。后续画面不能向前填补不可见时间，不将回顾结果用作预测、自动买卖或训练。

## 最新交接给 CC（用户额度预警，Codex 停止开发，2027-01-02）

- **最后代码 4e7229ec8c123d4655155c0ceed9b04a35a21e2f**，开发分支 ppocrv6-android-experiment。本次交接仅追加日志和更新摘要。所有实质进展已在 GitHub，未留未提交源码或独立工作分支。临时云副本无 .git，不作为恢复源。用户要求交接，Codex 不再写入。
- **先核状态**：git fetch origin 后 git log -8 origin/ppocrv6-android-experiment，确认单方写入、工作区干净再 git merge --ff-only origin/ppocrv6-android-experiment。交接时 4e7229ec 主 CI 53245499337 / 164890434506 尚在构建，可能因后续文档推送取消。请核此任务及最新文档 HEAD 的 push CI、测试、固定签名和未过期 APK，下个检查点回填。前一已验 696c5046 / 53245155653，586 JVM、167 Python、固定签名通过，18443623080。指定真机包仍 0.4.30 (34) 79e401c2 / 18389913366，用户暂时无空。
- **本轮从 8ec8bafa 起 6 个代码检查点**：88c1bd44 历史标记、徽标和人工黄圈读数交叉审计；b3603f50 对齐原 132 帧档；384ca194 时间顺序检测；402afa14 两采样率核对；696c5046 和 4e7229ec 核查黄环。优先读 docs/ROUND_MARKER_REPLAY_ZH.md。20 场回顾方向 16 弱胜、4 弱负（333/606/863/1146），1864 特殊、1911 终局缺后续历史。13 场仅部分双边外排格位，缺完整阵型。正式 22 场均 UNKNOWN、可训练 0。旧 e+4 有 5 场徽标未更新。1 Hz 与 4 Hz 同时触发 18 场，确认时间差 ≤0.5 秒，同一批旧尾帧与后续一致 13/18、变化确认帧 18/18。均来自同局开发素材，非预测准确率。
- **最新独立实验已验**：4e7229ec / 53245499434 / 164890434264 SUCCESS，4 测试及原录像 4 Hz 回放。黄环随血量缩短，改查下方和右侧四点全部命中，保留图标和数字相似度门。1146 由参考拒绝恢复。定义 A 为旧数字外观、B 为后参考数字外观、? 为未知；连续 5 个 B 才确认。对照 docs/BADGE4_53244479819.txt，徽标确认秒 / 后参考连续确认秒为 606 组 641.75 / 644.75，863 组 890.50 / 900.25，1146 组 1182 / 1184.25。333 组徽标 365.25，后参考仅断续 3 帧和 2 帧，仍弃权。以上是近似可见时间，遮挡影响极大，差值绝不能当扣血耗时或结算延迟。图标相似未证明账户归属。
- **恢复入口**：固定原录像 GitHub Release video-test-2026-12-29，执行 python tools/board/replay_ring_lag.py 原录像.mp4 或查 .github/workflows/video-ring-lag.yml。独立日志可直接看 RING4，不必重复下载。下步先核 333 的伤害榜遮挡和黄圈换行（原档 18391756846 的 tail_after 黄圈在第 3 行），区分不可见与数值变化，再补独立身份、阵型及胜负证据。禁止以事后模板预测开场、插值不可见帧、用弱标签训练或驱动购买。未核实客户端补丁、真实站位收益、ARM 手机推理、实购和整局自动。保留 1350/1500 ms、可信门及只读隔离，不混入 PC 或异赛季。


## CC 接手与检查点（基线 60a5fc3f，2027-01-02）

- 核对远端与本地浅克隆同为 60a5fc3fb929e996e24eebf2df6a7f070c13b78f；379d5175 至今 20 次提交、39 文件，app/src/main 无变化。4e7229ec 主 CI 53245499337 取消；独立 53245499434 成功。最新主 CI 53245715981 / 164891214574 成功，586 JVM（0 失败/错误/跳过）、168 Python（159+9）、固定签名通过，artifact 18444113100 未过期。指定真机包 79e401c2 / 18389913366 仍未过期且不变。
- 新增 RING_TRACE4 分门槛的匿名行/连续 tick 诊断；6 本地单测，通过固定完整原片四窗口复算，四行 RING4 与上次 CI 完全一致。336 样本中 129 个无候选探针支持、3 个数字低相关，未更改任何接受规则。333 组人工复核伤害榜滑入/移出、第三行 95 与转场后第二行；两段 B 中间确有不连续，仍拒绝。详见 docs/ROUND_MARKER_REPLAY_ZH.md。
- 本次主 CI 与独立工作流待验。下一步独立研究每行四点支持分布及榜单重排/转场几何，不能将黄环不支持一律解释为遮挡，更不能据此推断精确扣血或自动操作。保留原 1350/1500 ms、可信门、只读隔离、正式 22 场 UNKNOWN、训练 0。


## CC 检查点（基线 cfedc984，2027-01-02）

- cfedc984 主 CI 53246352293 / 164893204853 成功，586 JVM（0 失败/错误/跳过）、170 Python（161+9）、固定签名通过，artifact 18444652142 未过期；独立 53246352357 / 164893204589 成功，6 测试、四组 RING4 与本地及旧记录一致，RING_TRACE4 首个拒绝原因分布亦一致。
- 新增独立 audit_ring_geometry.py 及三项测试，固定四点门不变，整数偏移 ±6/±8 仅作敏感性测量。固定原片 336 帧逐项对照固定行：207 唯一、15 仅偏移支持、114 所有偏移均不支持。333 的 14 帧均在第二行转场附近，不填补伤害榜缺口，后 12 帧最佳偏移达 y 边界；1146 唯一偏移 tick 57 人工见 70 而非最终 63，拒绝由几何恢复得出结算。相关 19 本地测试通过。见 docs/ROUND_MARKER_REPLAY_ZH.md。
- 当前主 CI 与独立工作流待验。指定 79e401c2 / 18389913366、1350/1500 ms、可信门、只读隔离均不变。后续切勿把同局后验几何、行移动、弱方向用于真实身份/胜负、训练或开战决策。正式22场 UNKNOWN、训练0，无线上改动。


## CC 检查点（基线 a5a0a050，2027-01-02）

- a5a0a050 主 CI 53246699974 / 164894317718 成功，586 JVM（0 失败/错误/跳过）、173 Python（164+9）、固定签名通过，artifact 18445580042 未过期；独立 53246699972 / 164894317333 成功，9 测试，4 个窗口几何统计及偏移逐项与本地吻合。正式训练0，真实结算仍 UNKNOWN。
- 按现有 ARM_SPIN 文档补独立 Sigmoid 合成输入逐块指纹协议：粗网格和双符号密网格19块，固定小端位模式/越界类别，输入不一致禁止跨平台对照。Linux x86_64 ORT1.21.1 实跑仍粗0负/1上越界、密0负/20上越界；Java 独立构造输入19/19摘要相同。3新协议测试、12相关本地测试、YAML与内嵌Python通过。详见 docs/ARM_SPIN_SINGLE_PROBE_ZH.md，未部署、更改生产或放宽任何接受条件。
- 当前主CI、sigmoid-grid Linux双架构、arm-spin-diagnostic Android独立CI待验。下一步核对应SHA的GRID_DIGEST_V1并比较输出与越界位置类别摘要；不得把相同计数当逐位一致，完整检测仍严格拒绝，ARM手机未测。指定真机包79e401c2 / 18389913366及1350/1500 ms/可信门/只读隔离不变。


## CC 检查点（基线 1dd93755，2027-01-02）

- 1dd93755 主 CI 53247049337 / 164895435161 成功，586 JVM（0失败/错误/跳过）、176 Python（167+9）、固定签名通过，artifact 18443814628 未过期。独立 Linux 双架构 53247049429 / 164895435236(ARM)、164895435478(x64) 成功；19块输入全同，输出指纹仅2/19、范围指纹9/19相同；Linux x64与本地19/19吻合。Android独立53247049315仍执行中，不重复启动。
- 新增纯合成稳定Sigmoid表达式实验及3独立测试；Linux x64实测8,911,888个采样，原越界21、候选0，但原范围内5,668,683位模式不同，.3掩码和额外.6数值邻界各1处改变，严格拒绝直接替换。详见 docs/ARM_SPIN_SINGLE_PROBE_ZH.md，已保存合成指纹与日志；无生产模型/代码改动。独立双架构候选CI待验。
- 下步复核 1dd93755 的Android 19块同输入摘要，和Linux ARM对照；另核本次稳定候选双架构，保留完整严格拒绝，禁止认作真机或端到端效果。指定包 79e401c2 / 18389913366、1350/1500 ms、可信门、只读隔离不变；实际实购、整局及真实站位未验。


## CC 检查点（基线 f5a95a3，2027-01-02）

- f5a95a3 主CI 53247428708 / 164896642832 成功，586 JVM、176 Python（167+9）、固定签名通过，artifact18445023735 未过期；独立53247428876 x64/ARM双平台成功，稳定全替换候选都零越界但原合法输出位模式差异及默认阈值差异，仍拒绝。1dd93755 的 Android 独立53247049315 / 164895434892 成功，32识字调用通过，完整检测仍拒绝；19块合成输出和范围类别指纹与 Linux ARM 19/19 全同，非ARM手机结果。
- 复核实际 Live 适配器为 .20/.45，补足两处生产阈值邻域，库默认 .3/.6 保留作诊断。新纯合成双输出条件假设保留原越界输出用于严格拒绝，另行测量原有限越界处替代值；Linux x64 8,912,914合成样本原21越界、候选0，合法位差0、原路径位差0、四类阈值差0；原仍拒绝。三冻结原画帧 Linux 近似预处理、原模型和前缀+候选1,566,720项全相同，但原无越界，不能据此宣布真实修复。8项独立本地测试。详见 docs/ARM_SPIN_SINGLE_PROBE_ZH.md。
- 当前主CI及双平台独立实跑待核（合成与三冻结帧）；原图范围拒绝、生产模型、指定79e401c2 / 18389913366、1350/1500ms、可信门、只读隔离均不变。下一步核ARM的原图/拆分一致性、候选范围及有效原值是否改变，再考虑独立Android实验，不运行真机操作或宣称全链路提速。


## CC 检查点（基线 238a12cb，2027-01-02）

- 238a12cb 主CI 53247952808 / 164898318434 成功，586 JVM（0失败/错误/跳过）、176 Python（167+9）、固定签名通过，artifact18445264145未过期。独立53247952816 双架构成功，x64 164898318211 / ARM64 164898318472，各8测试。Linux ARM64 3原画实跑原模型419/118/449越界，条件假设均0，原路径及其余正常位0差，.20掩码/.45逐点0差；原完整信号仍严格拒绝。ARM合成8,912,914样本原1,218,155越界，条件假设0，合法位/阈值0差。
- 新增独立 det-conditional-art Android x86_64 API35数值工作流，沿用精确冻结帧/原预处理源码/SpinInputs(4)合成反例，临时包三图固定SHA，无权限、游戏、识字、动作、输出图像、APK发布。完整/拆分/条件假设重复，原3负0高合成反例必须复现。三图SHA、YAML及bash/嵌入Python语法、3格式正负样例本地通过，Kotlin编译与实际模拟器待验。见 docs/ARM_SPIN_SINGLE_PROBE_ZH.md。
- 当前主CI及独立Android工作流待核。若原图/拆分不同、合法值变化或候选越界，严格标拒绝；测量成功不意味着原信号通过。不采用候选到生产，不将 Linux ARM 或 x86 模拟器当ARM手机。指定真机包79e401c2 / 18389913366、1350/1500ms、现有可信门与只读隔离均不变。下一步核同SHA独立运行与主CI。


## CC 检查点（基线 8f2ba978，2027-01-02）

- 8f2ba978 主CI 53248466737 / 164899967123 成功，586 JVM（0失败/错误/跳过）、176 Python（167+9）、固定签名，artifact18445801636未过期。独立53248466821 / 164899967194 已编译但验包退出1；回查工作流发现临时Manifest替换为同名操作，旧入口未替换。明确生成最小Manifest并预解析类及包名，未降低验包守门。模拟器仍未运行；新SHA独立CI待核。
- 新增反事实身份切换压力试验，固定过去两直接锚点和当前唯一位置几何，替换当前外观（别窗已知、目标缺席、陌生阴性）并保持原直接/因果门。两固定归档SHA复核，1280/1600合计5530组合（相关、非真实换位），737正确直接、4793未知，错误直接/错误因果0；合成单测同时演示相似度足够的未知目标仍可能被旧锚继承的理论风险，未宣称完全解决。10局部单测，原归档两次实跑相同，见 docs/PAIRED_SCALE_IDENTITY_ZH.md。巴德洁净独立参考仍缺。
- 当前主CI、修正后det-conditional-art与独立身份切换工作流待核。先核Android数值条件，结合原3帧及合成，禁止推断真机/提速或实购，不部署候选。1350/1500ms、原可信门、只读隔离与指定79e401c2 / 18389913366不变。


## CC 检查点（基线 23af7d04，2027-01-02）

- 23af7d04 主CI 53248872110 / 164901251710 成功，586 JVM（0失败/错误/跳过）、179 Python（170+9）、固定签名，artifact18445663923未过期；独立身份切换53248872168 / 164901251030成功，10测试、5530个反事实组合与本地完全一致。Android独立53248872127 / 164901251729成功，合成3负、原画423/130/463负，候选0越界，原/拆分位差0、合法位差0、.20/.45逐点差0，原仍严格拒绝。未测完整候选检测图/真ARM/完整OCR速度。
- 官网三固定源（hero、SDK、详情UI）成功核验，94组376行；每星brief221段/detail230段、217可解析尾部，严格顺序一致82/94；89/94全部明确3→4向量延伸，2组空/异常拒绝。57/94一星描述有站位词证据、16多线索，不能转为真实机制或引擎参数。新增5测试、相关29本地通过，见 docs/OFFICIAL_COMBAT_FIELD_INVENTORY_ZH.md。独立官网CI待核。
- 周期前核：60a5fc3f至23af7d04共7次快进、35文件、原WORKLOG前缀495379字节完整保留，app/src/main无变化，下一提交为第8检查点。当前主CI与官网独立CI待核。下一步独立完整候选检测图及原始OCR盒/文本/置信/时延对照，严守原1350/1500ms、可信门、只读隔离、指定79e401c2 / 18389913366，禁止将诊断当实际购买、真机或整局成效。


## CC 周期检查及检查点（基线 69462be1，2027-01-02）

- 69462be1 主CI 53249320703 / 164902683770 成功，586 JVM（0失败/错误/跳过）、184 Python（175+9）、固定签名通过，artifact18446300982未过期；独立官网53249320751 / 164902683787成功，固定三源、5测试、各星分段/向量/位置词计数与本地完全一致，仍ENGINE_READY=0。指定79e401c2 / 18389913366不变。
- 周期复核60a5fc3f至69462be1共8次快进，39文件，原WORKLOG前缀495379字节完整，当前505712字节；8次主构建均成功，独立Android首轮8f2ba978验包拒绝已修正并在23af7d04实跑成功。app/src/main无变化，真实ARM、实购、整局及实战站位均未验证。
- 新独立完整检测候选图SHA 929c56…，保留241原前缀节点/原权重/输出契约，Linux x64三冻结原画原与候选全同（原无越界）。新增full-det-parity-art：实际Android预处理和固定3帧+合成，先严格原/拆分/候选全图数值门，后仅离线原OCR参考与候选ABBA对比坐标、文本、置信位和门、批次形状，原异常信号不被放行。候选SHA、Linux对照、语法/XML及4格式样例通过；主CI与独立Android实跑待核。保留指定包、1350/1500ms、可信门/只读隔离，不宣称端到端效果或手机时延。


## CC 检查点（基线 ee347bad，2027-01-02）

- ee347bad 主 CI 53249805099 / 164904228357 成功，586 JVM（0失败/错误/跳过）、184 Python（175+9）、固定签名，artifact18445363593未过期；独立53249805124 / 164904228421成功，完整候选检测图与原条件拆分0位差，原3原画1016负值全部在候选范围内，原正常值0变化。完整OCR A/B/B/A 共12次、159行151批，盒坐标、文本、置信位/门、分批完全一致；原信号仍拒绝。六个候选模拟器耗时1574–1951ms，均超过1500，不能宣称提速或ARM手机结论。
- 新增Linux完整候选与拆分图对照验证器，原3冻结帧本地1,566,720项全同、4相关测试通过，原本无越界。双架构工作流追加，当前CI待核。详见 docs/ARM_SPIN_SINGLE_PROBE_ZH.md。
- 高分辨率原录像1600×720逐秒巴德/加里奥候选扫描正在离线运行，已独立保存脚本及恢复说明：cc/checkpoint-native-target-20270102-0448 / 7f9174d05ee6f11e710d54145ec0687a75fb293c（未完成，不在开发分支）。不得用未经核验的候选补身份/购买。收尾须核全1933帧、人工复核新有效线索。
- 生产图、指定79e401c2 / 18389913366、1350/1500ms、可信门、只读隔离不变。下一步核Linux ARM完整图与独立真机数值证据；当前性能瓶颈仍为识字，不能用检测范围修复冒充整体超时解决。无实际实购及整局验证。


## CC 检查点（基线 810e448，2027-01-02）

- 810e448 主CI 53250327814 / 164905888220成功，586 JVM（0失败/错误/跳过）、184 Python（175+9）、固定签名，artifact18446491433未过期。独立53250327821 Linux ARM64 164905887948/x64 164905888237均成功，10测试，完整候选图与拆分0位差；ARM三原画986原越界、候选0、正常位/阈值0差，原严格拒绝；x64原无越界。不可把Linux ARM当手机。
- 回收独立分支cc/checkpoint-native-target-20270102-0448 / 7f9174d0未完成脚本：全原1600×720固定录像1933帧扫描成功，284弱开店/1196槽、40目标字面命中（30≥.90），21候选键与旧低清21/21相同，6等额扣费均已审阅，无新严格目标线索；人工近时点复核7候补未形成新身份/洁净参考，3单测通过。见 docs/TARGET_PURCHASE_CANDIDATES_ZH.md / NATIVE_TARGET_LEADS_20270102.json，已从独立检查点回收实质源，不需要重复扫描找相同候选。
- 为继续解决识字超时，新增独立ocr-scope-candidate-android-art：A/B固定完整候选图（已原数值及全OCR参考同值），只改变先前整组只读范围，不混入spin或compact；本地可逆注入/SHA替换与语法通过，Android实跑待核。主CI、原画独立扫描和scope独立CI待验。原生产模型、1350/1500ms、可信门、只读隔离、指定79e401c2 / 18389913366均未改变，实购/真机/整局未证。


## CC 检查点（基线 8dec5850，2027-01-02）

- 8dec5850 主CI 53250737662 / 164907188265 成功，586 JVM（0失败/错误/跳过）、184 Python（175+9）、固定签名，artifact18447270086未过期；独立原画扫描53250737737及候选scope 53250737755仍执行中，不重复启动。
- 站位增加两个明确虚构的测试规则（射程内最远目标、目标阵营相邻格半伤），原默认单体不改。最近优先前排保护2胜→最远优先2负；射程不可达正确拒选；邻格半伤聚集双同归而分散双胜，双方换边对照一致。2敌情景×3规则×2同距顺序，27合法位置非支配25，与逐对精确对照一致；规则集合不完整拒绝。详见 docs/JOINT_FORMATION_SYNTHETIC_ZH.md。新增3 JVM 测试，Kotlin2.0.21/JUnit4.13.2 本地实际33项回归通过；新主CI待验。
- 仅测试目录合成，不导入S19或PC技能假设，不把合成优胜视为真实站位效果。后续核同SHA主CI及前述两独立实跑；继续推进实际识别时限/真实机制证据。指定79e401c2 / 18389913366、1350/1500ms、可信门、只读隔离不变。真实22场结果UNKNOWN、训练0、实际购买与整局未验。


## CC 检查点（基线 711c1748，2027-01-02）

- 711c1748 主CI 53251086317 / 164908304057 成功，589 JVM（0失败/错误/跳过）、184 Python（175+9）、固定签名，artifact18446916213未过期。8dec5850独立原画53250737737 /164907188347成功，21/21候选JSON全部字段与本地逐项完全相同，未有洁净独立新参考。
- 8dec5850 独立候选scope 53250737755 / 164907188439 SUCCESS，16调用、12测量、18严格计划/ID/文本/框/置信位/门对照全通过。原候选图固定，f0/1/2保留39/45/37批，6组scope离线elapsed935–1355ms，6/6低于1500、5/6低于1350；不是实际帧龄、全屏或手机达标，范围外UNKNOWN。见 docs/OCR_SCOPE_ANDROID_ART_ZH.md。
- 新增固定候选Linux整组复用wrapper，原脚本不变，2单测；本地22变体/952保留行逐项严格一致、聚合报告与旧原图完全相等，价字段仍2/11、3/11。双架构独立CI待核（旧环境、源码闭包固定）。主CI待核。生产候选未部署、原1350/1500ms、可信门、只读隔离、指定79e401c2 /18389913366均不变，须继续实际ARM测试/完整状态证据，实购、整局和真实站位未证。


## CC 一小时检查点（基线 117239bd，2027-01-02）

- 117239bd 主CI 53251585098 / 164909861506 成功，589 JVM（0失败/错误/跳过）、186 Python（177+9）、固定签名，artifact18447166460未过期。独立53251585165双Linux架构成功：ARM64 job164909861593 22变体953保留行严格同组位/文本/门/字段全部一致，x64 job164909861897 952行同值；ARM1280多1识别行，不称跨架构完全相同。价字段仍2/11、3/11，详见 docs/OCR_WHOLE_GROUP_SCOPE_ZH.md。
- 自Codex交接60a5fc3f至117239bd已13次快进、60文件、原WORKLOG495379字节前缀完整，当前512298字节，app/src/main无变化，13次主CI均成功。独立Android首轮Manifest验包拒绝已修复，后续完整OCR、候选scope及原画扫描均获实测记录；独立native-target检查点脚本已回收。
- 为后续用户方便时快速核真实ARM Android，新增独立包com.chesscoach.armconditional只含公模四图及合成整数输入，原/拆分/候选严格重复与匿名报告、无权限、不采集或读取游戏。3解析测试/语法本地通过，CI仅编译验包，保存可选独立APK（21天），真机尚未运行，不替换指定79e401c2 / 18389913366，也不要求当前用户测试。详见 docs/ARM_SPIN_SINGLE_PROBE_ZH.md。
- 本次主CI、ARM独立编译验包待核。继续遵守原1350/1500ms、可信门、只读隔离，条件修复未部署，scope仅只读，实际购买、整局、真实站位/真机时延仍未证。


## CC 检查点（基线 bdb1d300，2027-01-02）

- bdb1d300 主CI 53251973981 / 164911100089 成功，589 JVM、189 Python（180+9）、固定签名验证，artifact18446633418未过期。独立ARM64诊断编译CI 53251974007 / 164911099604 成功，3解析测试、APK资产/ARM ELF/签名/0权限验包通过；可选诊断artifact18447715378（21天），APK SHA256 b807fe930b3e9296156cd85b26e99d14a3b4508cf056635e1d0a174574699c15。仅编译，未运行ARM手机，非指定真机包。
- 补强匿名诊断报告解析：原越界但位不变必仍越界，候选越界计数不得超过不变越界+变化位数，两个阈值变化计数均不得超过变化位数；正常的完整拒绝报告仍能解析并明确标为拒绝。新增3回归，6项本地通过。新主CI和独立编译待验。
- 已完成本轮14次已验快进、主代码未改；本检查点为第15次。指定0.4.30(34) / 79e401c2 / 18389913366不变；1350/1500ms及可信门不变。后续需真实ARM设备证据和更大范围真机时延验证，离线scope不能用于购买。用户暂无空，不要求立即测试。实际购买、整局自动化及真实站位未验证。


## CC 检查点（基线 5e2bf5a8，2027-01-02）

- 5e2bf5a8 已快进；主CI 53252330334 和独立ARM64编译53252330359仍运行，前次bdb1d300的589 JVM/189 Python及可选独立ARM诊断验包成功为已验依据。
- 新增独立 Android 固定候选图+固定只读整组范围 spin A/B：同3冻结原画、4线程、原密集识字、相同整组范围与候选模型，仅改变 ORT intra-op spinning 默认/关闭。独立加载及ABBA 16调用（12测量），18次计划/批次/全部保留ID/文本/框/置信位/门对照，严格确认配置实际注入；范围外仍UNKNOWN。两临时生产副本精确SHA/可逆注入通过；新增3合成报告拒绝测试通过，YAML/bash/嵌入Python语法通过，新的独立Android实跑待核。不得把之前单项研究当这次组合结果，不能宣称手机加速。
- 本轮第16检查点，生产不改，指定包0.4.30(34) / 79e401c2 / 18389913366，1350/1500ms、可信门、只读隔离均保持；实际购买、整局、ARM手机耗时未验证。


## CC 检查点（基线 df5837fc，2027-01-02）

- df5837fc 主CI 53252521428 / 164912905301 SUCCESS，589 JVM（0失败/错误/跳过）、195 Python（186+9）、固定签名，artifact18447097835未过期。5e2bf5a8 主CI被后续提交取消，不冒充通过；独立ARM诊断53252330359 / 164912254008成功，6解析测试、验包，artifact18445974506，APK SHA256 ea240bad15b01892b2046bbab92f9bc7ca46ac50179d7684b465db0ad19a8b90（未实际运行ARM手机）。
- df5837fc 独立固定候选/只读范围spin 53252521415 / 164912849833 SUCCESS，16调用、12测量、18次计划/批次/ID/有序文本/框/置信位/门对照全部一致。默认6测量1372–2592ms，关闭595–1061ms，6/6配对降低、6/6低于1350。两核x86 Android模拟器仅只读离线elapsed；不是完整全屏或ARM真机、安全帧龄、真实购买。
- 新增固定完整候选图的全屏spin A/B独立工作流，复用已验证的全OCR原始spin夹具及其严格报告解析，校验29文件闭包关键blob、固定4个试验源码blob、候选检测图SHA及原dense识字、三原画。只改变spin；不注入scope、不改变生产；保持16调用/18位级对照和过期guard。14项现有报告解析回归本地通过，YAML/bash/内嵌Python静态核验通过。独立CI待验，不能将只读scope结果升级成全屏成功。
- 指定0.4.30(34) / 79e401c2 / 18389913366、1350ms推理预算、1500ms安全限制、可信门/只读隔离不变。实际购买、整局、真实站位、ARM真机耗时尚未证；用户暂不需测试。


## CC 检查点（基线 468a8ffe，2027-01-02）

- 468a8ffe 主CI 53258404580 / 164931540536 SUCCESS，589 JVM（0失败/错误/跳过）、195 Python（186+9），固定签名，artifact18448569376未过期。全屏候选spin独立CI 53258404717仍运行，不重复启动。
- 实际诊断代码修复：BoardUnitTemporalTracker只校验中心及高度，倒置横向框、越界框或非法置信度历史条可以支持之后的合法当前条；负elapsed时钟也可能因差值溢出保留错误历史。现在任一条归一化框越界/倒置/非有限或置信非法、负时钟即清空历史并拒绝该帧，不能作为下一帧的支持。有效检测和时间窗口、原有阈值不变；对单帧混入非法条保守拒绝，不晋升身份或操作授权。
- 实际Kotlin 2.0.21/JUnit4.13.2原源码与新增3回归复现3失败，修复后13/13通过；含真实BoardUnitVision源码及15项原测试共28/28通过。新主CI待核。生产改动仅只读棋子几何历史保护，不部署候选OCR或新测试包，不改变1350/1500ms或购买安全门。指定0.4.30(34)/79e401c2/18389913366不变，真机、实际购买和整局未验。


## CC 检查点（基线 ef8c11ca，2027-01-02）

- ef8c11ca 主CI 53258671727 / 164932409597 SUCCESS，592 JVM（0失败/错误/跳过）、195 Python（186+9），固定签名，artifact18449688290未过期。历史几何保护已获主构建验证。
- 468a8ffe 独立完整候选全屏spin 53258404717 / 164931540601 SUCCESS；同3原画、4线程、固定候选图、原dense识字、不注入范围门。16调用12测量、18次有序文本/框/置信位/门/形状全部一致；六配对默认→关闭spin为1926→567、1524→616、1218→719、1179→530、1528→580、1670→557ms，6/6配对降低且关闭组均低于1350ms。独立APK签名/0权限/资产/ELF验包、KVM模拟器执行通过，未发布APK或部署生产，未含真实采集、排队、帧龄和ARM手机环境。匿名计数见 docs/OCR_FULL_CANDIDATE_SPIN_ANDROID_53258404717.txt。
- 新修 UnitGroundPointMapper：底部血条合法但某区域偏移后y>1，原直接构造NormalizedPoint抛IllegalArgumentException，连独立可用的备战席映射也会中断。对每个区域独立拒绝越界投影（不夹紧、不调低门槛），继续其他区域，无匹配就UNKNOWN。原源码2新增回归均实际抛异常，修复后6/6通过；加入装配层验证独立合法证据不受另一越界条影响，四相关纯JVM测试类共42/42通过。新主CI待验。
- 保持只读几何诊断、1350/1500ms、可信门，指定0.4.30(34)/79e401c2/18389913366不变。全屏优化仍未部署、真实ARM手机、实际购买、整局及真实站位未验。


## CC 检查点（基线 7e089334，2027-01-02）

- 7e089334 主CI 53258970503 / 164933348123 SUCCESS，595 JVM（0失败/错误/跳过）、195 Python（186+9）、固定签名及artifact18450211277未过期。两处棋子只读历史/地面映射防异常修复获完整主构建；指定真机测试版仍0.4.30(34)/79e401c2/18389913366。
- 为打通实ARM验证而不要求用户重新上传录像，新增完全独立可选前台诊断包 com.chesscoach.armocrbench（ARM64，min/target35，0权限）。通过Android本地图片选择器由用户自选20:9横屏PNG/JPEG/WebP，20MB和像素上限、ARGB/SRGB、不透明及固定1280×576采样；不索取游戏、屏幕、无障碍权限；不存图片、路径、哈希、文字、坐标或联网，不含录像资产。固定公开候选det/原dense rec/字典，四独立会话ABBA default/off/off/default，每会话1预热2测量，共12调用/8测量/16位级检查；120秒调用边界停止，不把未完成报告算成功。可复制匿名计数报告，3个解析回归通过、临时注入/语法检查通过，实际公开AAR SHA及4个ARM库路径本地核验。CI仅构建静态验包（待验），不运行手机。说明见 docs/ARM_FULL_OCR_BENCHMARK_ZH.md。
- 主生产OCR候选未部署，诊断包并非正式包、不能代替实际采集/排队/帧龄/购买验证，1350/1500ms及可信门/只读隔离保持；用户目前无需测试。实际购买、整局、真实站位仍未验证。


## CC 检查点（基线 1d971c79，2027-01-02）

- 1d971c79 主CI 53259340476 / 164934530395 SUCCESS，595 JVM（0失败/错误/跳过）、198 Python（189+9）、固定签名，artifact18450695902未过期。独立ARM本地截图全屏基准 CI 53259340630 / 164934530651 SUCCESS，3解析测试，APK签名/唯一Activity/0权限/3公模资产/4个ARM ELF及AAR原库哈希核验；可选artifact18450066373（21天），APK SHA256 f4b22c83404f8aec4b6f312a769afbe9290f1cdec51498e5f0915c3a128ba056。仅编译验包，未实际在ARM手机运行，不替换用户主测试版。
- 新修静态棋盘标定：原BoardGridGeometryVerifier只要求每个语义索引的检测点落在其容差矩形，当两个矩形重叠时，即使相邻索引交换或落在同距中点仍可能错误验证。现在每个点除原容差外，必须在所有可匹配棋盘/备战席锚点中拥有唯一最近的自身语义索引（归一化距离；仅1e-6浮点等距保护）；拒绝近邻交换/同距，不自动改变索引或放宽容差。原源码2新增回归均实际错误接受，修复11/11通过；棋盘标定+映射+识别+历史+证据装配五类53/53本地纯JVM回归通过。新主CI待验。
- 本轮持续保存至第21检查点，实际生产改动仅棋子/标定只读证据的拒绝性保护。候选OCR和spin、独立诊断均不部署主应用，指定0.4.30(34)/79e401c2/18389913366、1350/1500ms、可信门与只读隔离不变。真实ARM时延、购买、整局、实际站位尚未验证；不要求用户立即测试。


## CC 检查点（基线 28446cfb，2027-01-02）

- 28446cfb 主CI 53259623550 / 164935404128 SUCCESS，597 JVM（0失败/错误/跳过）、198 Python（189+9）、固定签名，artifact18449764483未过期。静态棋盘索引歧义保护已通过完整主构建，指定真机包不变。
- 国服官网技能结构继续推进：在先前94实体/376行及顺序、多重集合审计基础上实现保守的逐字段唯一文字关联：brief严格数字文字向量在双方均恰好出现一次、detail尾部有非空原前缀才候选；四星都要求同一brief/detail索引和完全相同前缀，分别统计稳定重排与1–3星保持、4星严格3→4向量延伸。重复、异常、裸数或后星索引/前缀漂移一律不建立稳定关联，不求公式或推断真实战斗机制；只输出匿名计数。新增4合成回归，9个技能审计及相关33项本地通过。固定官网棋子源本地连续503两次，停止重复请求；独立GitHub审计待验，不编造新统计。
- 第22检查点，保持国服项目目标、真实客户端版本映射未验、无engine-ready字段，不混用PC或其他赛季。原指定0.4.30(34)/79e401c2/18389913366、1350/1500ms、可信门、只读隔离不变；独立ARM诊断验包成功但未真机运行，实际购买、整局及真实站位效果未验。


## CC 阶段交接（2027-01-02，已验证基线 508f29ff）

- 本轮自 Codex 交接 60a5fc3f 至 508f29ff 共22次快进，97文件（7315增/32删），上一全面检查117239bd后9次、45文件。远端与本地HEAD一致、工作区清洁；原WORKLOG 495379字节完整前缀保留至524661字节。生产源码仅 BoardGridGeometryCalibration、BoardUnitTemporalTracker、UnitGroundPointMapper 三处只读证据保护，其余候选OCR、诊断、离线身份和站位研究未接入实际操作。
- 508f29ff 主CI 53259966381 / job164936498536 SUCCESS：597 JVM、202 Python（193+9），固定签名 SHA256 0937ce0288d28f5eafa810390b2548c6f78d796851ba8a12c79b7d26985df1a5，artifact18449453772 未过期，ZIP SHA256 7050590bed9b23114be2dae53a8731a59068efa449c91e650afb404ebb0cf746。独立国服技能审计53259966393 / job164936498356 SUCCESS，9项测试；一星214分段/211唯一候选，仅24个四星索引与前缀严格稳定且3→4向量延伸，0稳定重排、0 engine-ready。仅是字面关联，不能断言真实技能机制或战斗预测。此次交接为纯文档提交，后续独立主CI结果待接手者补记。
- 重点成果：条件修复固定候选检测图（SHA256 929c56a377baf3c1980a6bdcbf6d5ac0beece38cde287e2823543237e830d4f3）在Android x86三个原画原图1016非法值→0，保留原合法位及阈值；候选全屏关闭ORT线程空转，独立53258404717实际12次测量、6组关闭均530–719ms、18位级对照通过，均低于1350ms。仅模拟器，无真机采集/排队/发出时帧龄证明，禁止直接部署或授权购买。独立ARM64合成诊断artifact18445974506和本地截图全屏基准asset/artifact18450066373均编译验包成功、未在ARM手机执行；详见 docs/ARM_SPIN_SINGLE_PROBE_ZH.md、docs/ARM_FULL_OCR_BENCHMARK_ZH.md、docs/OCR_FULL_CANDIDATE_SPIN_ANDROID_53258404717.txt。指定真机包仍0.4.30(34)/79e401c2/artifact18389913366。
- 后续优先：利用已保存独立实验和公开模型，进一步验证候选数值及线程空转配置在ARM上的适用边界；有真机证据后再决定保守集成，未获得用户测试时继续离线诊断、移动/遮挡身份识别及国服版本/真实技能机制核验；站位仍重中之重，合成搜索与真实战斗证据分离。保留原1350/1500ms限制、可信门、只读隔离；实际购买、整局自动化、真实站位效果未验证。用户暂时无需测试或重复上传录像。
- 用户指定接手后使用Codex时以“中”推理强度、常速为默认。普通代码、测试、CI、日志继续自主执行；遇关键复杂算法、跨平台数值异常、重要架构或重复实验不能收敛，先根据证据判断是否值得提高推理强度，主动用通俗中文告诉用户建议具体档位（高/极高，Max/Ultra仅在确有必要）、原因、当前阻塞与待完成目标。不假定可以自己改界面或读取剩余额度，不要求用户自行判断技术难度。提醒前先保存已完成成果、更新交接及回归/CI状态，在等待时推进不依赖该难点的事项；难点解除后主动建议恢复“中”，避免浪费额度。每实质改动或约10分钟保存、每60–90分钟或8–12项全面检查；遇额度预警优先交接，避免长时间无可恢复记录。遵循AGENTS.md、以实际开发与证据为准。
- CC 此纯文档交接快进后停止修改开发分支，等待用户后续交回，不与Codex双写。

## Codex 接手检查点（基线 b3e51cf0）

- 已核 CC 23 次快进，0 落后。交接纯文档 53264217679 / 164949882445 和 508f29ff 主构建均成功，597 JVM、193+9 Python、固定签名通过，18451198728 与 18449453772 未过期。指定 79e401c2 / 18389913366 未过期。
- 仅测试目录新增双方固定同距优先级独立全排列及最坏结果评分，独立 Python 在 27×4 合成对局中找到同步正反两次皆胜但混排会输的反例，详见 docs/SYNTHETIC_PRIORITY_ZH.md。新增 3 项 JVM 测试待同 SHA CI 核验。未修改原评分入口或生产代码。
- 下步对照更多规则下的退步保护。未核实国服实际同距机制或胜率，禁止混用 PC。保持 1350/1500 ms、只读隔离、可信门及指定真机包。OCR 候选未部署，ARM 手机、实购、整局自动未验证。

## 最新检查点（Codex，基线 8fe5471e）

- 53264916918 / 164952079461 通过 600 JVM、202 Python、固定签名，18451844729 未过期。重核 CC 独立 53258404717 为模拟器 18 次对照通过，18445974506 / 18450066373 未过期，未推断 ARM 手机性能。
- 联合站位研究显式启用双方独立优先级，保留默认对照。独立 Python 对两敌阵、最近及最远规则找出原 8 场无退步、16 场出现 1 场胜转负的换位。新增 2 项 JVM 回归待同 SHA CI 核对，详见 docs/SYNTHETIC_PRIORITY_ZH.md。仅测试目录与文档。
- 后续优先核实同距选敌真实录像证据，固定全排列并不涵盖每次攻击重抽。真实胜率、ARM 性能与实购均未验，指定 79e401c2 / 18389913366、安全时限和只读隔离不变。

## Codex 录像前排复查（基线 a6b193a0）

- 已核 53265356556 / 164953462443 成功，602 JVM、193+9 Python、固定签名通过，18453190365 未过期。
- 新增离线双向同距候选筛选。轴坐标穷举发现并纠正初稿错位方向标反，本地 4 项通过，重跑 18391756846，22 窗中 5 窗保留 13 个三帧候选。详见 docs/REPLAY_FRONT_TIES_ZH.md。本提交 CI 待验。
- 下一步查 932 橙3 的首次攻击及脚点，缺证据保持未知。未验证国服机制、真机或购买，1350/1500 ms、可信门、只读隔离和指定 79e401c2 / 18389913366 不变。

## Codex 站位方向对照（基线 ceb53401）

- 53268259524 / 164962638791 已核成功，602 JVM、197+9 Python、固定签名通过，18453976561 未过期。
- 复查 932 窗，938–939 秒不能确认首击。仅测试目录增加可选偶行右移，射程及溅射共用投影，原默认不变。Python 独立核算 98 种前排距离和 8 种双方溅射邻接；新增 3 项 JVM 含换位优劣翻转回归，待同 SHA CI。见 docs/REPLAY_FRONT_TIES_ZH.md。
- 下一步查能否提取 938–939 秒连续帧；证据不足时保留双方向对照。未验证真实战斗、真机性能或购买。指定 79e401c2 / 18389913366、1350/1500 ms、可信门和只读隔离不变。

## Codex 原片复查（源码 38582bd6）

- 已核 53268579076 / 164963643203 成功，605 JVM、197+9 Python、固定签名通过，18453424864 未过期。双方向对照成功拦截合成换位退步。
- 分段读取原片 932、1146、1387 窗，后两处绿5 均见向右上出手，绿6 附近动作叠加，三处首击目标仍未知。未重算整片哈希。复现命令见 docs/REPLAY_FRONT_TIES_ZH.md，下一步找绿6 不重叠对照或分离攻击轨迹。此提交纯文档，CI 待核。
- 无真实胜率、ARM 性能或购买结论，保持指定 79e401c2 / 18389913366、1350/1500 ms、可信门及只读隔离。

## Codex 首击来源复核（基线 b3879495）

- 已核 53268858286 / 164964539218 成功，605 JVM、197+9 Python、固定签名通过，18453617926 未过期。
- 新增离线同目标其他攻击者筛查。重跑 18391756846，19 项方向对照中有警示的从 13 增到 17。另两处 333、699 分段复查仍不能唯一归因。本地 8 测通过（新增 4），本提交 CI 待核。详见 docs/REPLAY_FRONT_TIES_ZH.md。
- 下一步查 699 窗绿1 附近 31 与橙5 动作时序，不从单个伤害数字推断目标。未验证国服机制、真机或购买。指定包 79e401c2 / 18389913366、1350/1500 ms、可信门和只读隔离不变。

## Codex 699 受击时序（基线 1dfe6486）

- 已核 53270541390 / 164969896822 成功，605 JVM、201+9 Python、固定签名通过，18454631904 未过期。
- 699 原片战斗区两次分段解码摘要一致。新增离线双血条末端探针，约 705.77 秒绿1 末端变黄、局部闪光和 31 同步，绿0 末端稳定。遮挡两帧保留未知。相关 12 测通过（新增 4），本提交 CI 待核。复现见 docs/REPLAY_FRONT_TIES_ZH.md。
- 绿1 仅为受击候选。下一步扩大画面检查远程来弹和技能，禁止据此确认橙5 首击。未验真实胜率、真机或购买。保持指定包 79e401c2 / 18389913366、1350/1500 ms、可信门和只读隔离。

## Codex 699 宽画面对照（基线 18c9c379）

- 53274459233 / 164982525772 已核成功，605 JVM、205+9 Python、固定签名通过，18456755308 未过期。
- 宽裁片还原 48 帧窄裁片摘要一致。红色轨迹三档均仅 tick 37–41 过带，比绿1 末端变化晚 8 个间隔，不作首击依据。相关 16 项本地测试通过（新增 4），本提交 CI 待核。见 docs/REPLAY_FRONT_TIES_ZH.md。
- 后续跨窗口复核动作和伤害显示时差。未确认橙5 目标、真实机制、真机或购买。保持 1350/1500 ms、可信门、只读隔离和指定 79e401c2 / 18389913366。

## Codex 双窗口受击显示对照（基线 fb18ebe0）

- 已核 53274770384 / 164983525930 成功，605 JVM、209+9 Python、固定签名通过，18455768606 未过期。
- 新增 333/699 双窗口末端颜色测量，修正固定宽度和分隔线干扰。发现 4 次持续变色，333 的 67、699 的 31 各与一次起点同帧，43、41 不作配对。相关本地 21 测通过（新增 5），本提交 CI 待核。见 docs/REPLAY_FRONT_TIES_ZH.md。
- 下一步冻结条件在其他窗口检验。未确认攻击者、实际前摇或胜率，未验真机和购买。指定 79e401c2 / 18389913366、1350/1500 ms、可信门与只读隔离不变。

## Codex 第三窗口遮挡对照（基线 98512cdd）

- 已核 53277227420 / 164991422013 成功，605 JVM、214+9 Python、固定签名通过，18457237496 未过期。
- 932 固定颜色规则复查发现绿2 变黄时绿3 条带受遮挡，不能把 35 自动配给绿2。新增相邻血条检查，三个窗口 5 次变色中 3 次存在其他候选末端不确定。相关本地 24 项通过（新增 3），本提交 CI 待核。见 docs/REPLAY_FRONT_TIES_ZH.md。
- 下一步研究浮字跨帧位置与多目标归属，保留未知。未验真实机制、真机或购买。指定包 79e401c2 / 18389913366、1350/1500 ms、可信门与只读隔离不变。

## Codex 浮字漂移复查（基线 198731cd）

- 核验 53277700953 / 164992967141 成功，605 JVM、217+9 Python、固定签名通过，18457127717 未过期。
- 离线跟踪三段 144 帧，得到 4 条浮字候选。932 两条轨迹的最近绿条列号随漂移改变，不据此绑定受击者。333 未形成轨迹。相关本地 30 测通过（新增 6），本提交 CI 待核。见 docs/REPLAY_FRONT_TIES_ZH.md。
- 下一步检查 333 亮背景粘连与分裂。未验证真实机制、真机或购买，指定 79e401c2 / 18389913366、1350/1500 ms、可信门与只读隔离不变。

## Codex 浮字阈值复核（基线 b1a19772）

- 53279381860 / 164998331587 已核成功，605 JVM、223+9 Python、固定签名通过，18457798410 未过期。
- 三窗各跑 12 组颜色条件，仅 (210,90) 支持 333 的 67，却失去原有四处中的三处。保留默认与单独对照。相关本地 33 测通过（新增 3），本提交 CI 待核。见 docs/REPLAY_FRONT_TIES_ZH.md。
- 后续检查暗描边能否拆分亮底文字。无识别准确率、真实机制、真机或购买结论。指定包 79e401c2 / 18389913366、1350/1500 ms、可信门与只读隔离不变。

## Codex 暗边标记对照（基线 8b37ba71）

- 53279729887 / 164999426739 成功，605 JVM、226+9 Python、固定签名通过，18457773788 未过期。
- 新增独立暗边图形定位，三窗 144 帧轮换 333 的三个参考，6 种非自身组合支持 4 种。旧颜色四条轨迹重跑不变。相关 37 项本地测试通过（新增 4），本提交 CI 待核。见 docs/REPLAY_FRONT_TIES_ZH.md。
- 下步固定 43 单参考跨窗口验证。未确认数字、攻击者、真实机制、真机或购买，保持指定包 79e401c2 / 18389913366、1350/1500 ms、可信门和只读隔离。

## Codex 暗边跨窗对照（基线 f8e21229）

- 核验 53285787109 / 165018802196 成功，605 JVM、230+9 Python、固定签名通过，18460733458 未过期。
- 冻结 43 单参考后新增八窗 384 帧对照。暗边轨迹为零，漏掉 766 的 36、47。独立旧颜色法 3 条候选。相关本地 39 测通过（新增 2），本提交 CI 待核，见 docs/REPLAY_FRONT_TIES_ZH.md。
- 下步减少背景干扰，保留冻结失败。未验证真实机制、真机或购买。保持 1350/1500 ms、可信门、只读隔离及 79e401c2 / 18389913366。

## Codex 战斗标记前景定位（基线 fbf33818）

- 53286141302 / 165019931122 已核成功，605 JVM、232+9 Python、固定签名通过，18461775150 未过期。
- 新增离线前景 RGB 对照，开发窗 766 两处均找回。冻结后另 8 段 384 帧人工选点，原 3/14、新 11/14，新增 9、退步 1、另 3 条未配对。相关本地 44 测通过（新增 5），1654 个合成位置通过数值对照。本提交 CI 待核。详见 docs/REPLAY_FRONT_TIES_ZH.md。
- 下一步重点查 340.40 第 34 帧退步和 773.40 浮字重叠。仅同局标记定位，未验证伤害归属、真机或购买。保持指定 79e401c2 / 18389913366、1350/1500 ms、可信门与只读隔离。

## Codex 浮字重叠复查（基线 f2869f4e）

- 53286693615 / 165021662952 成功，605 JVM、237+9 Python、固定签名通过，18460109241 未过期。
- 新增离线两帧截断提示，重跑八段仅 340.40 第 34 帧与 773.40 第 28 帧触发。三帧门槛不变，仍为 11/14 和 3 条未配对。相关本地 47 测通过（新增 3），本提交 CI 待核。复现见 docs/REPLAY_FRONT_TIES_ZH.md。
- 下一步对照第三帧抑制前的候选与遮挡区域，不能补算命中。未验攻击归属、真机或购买。指定 79e401c2 / 18389913366、1350/1500 ms、可信门与只读隔离不变。

## Codex 正式交接给 CC / 6.3（源码 ce69049e，本提交仅文档）

- Codex 已停止开发分支写入。接手方先读 AGENTS.md、此摘要和 WORKLOG.md 末尾，核对 GitHub 分支 ppocrv6-android-experiment 最新 HEAD、同 SHA Actions 与产物。交接提交哈希用 git log -1 查询，其 CI 请按 SHA 独立复核。接手后保持单方写入、逐项或约 10 分钟快进保存、每 60–90 分钟或 8–12 项全面复核。
- 已核源码 ce69049e52746f07ef0e8bb26d3b0a6e3f10b10b，CI 53289999741 / job 165032052962 成功，605 JVM、240+9 Python、固定签名通过，artifact 18462916606 未过期。最后改动四个文件已与远端逐一比对一致。无待合并检查点。指定真机测试仍用 0.4.30（34）源码 79e401c2 / 18389913366，不以新构建替换。
- 站位优先。双方独立同距优先级与双方向棋盘仅合成对照。录像前排 22 窗筛出 5 窗 13 个三帧候选，展开 19 项中 17 项存在其他潜在攻击源。699、932 等首击均未确证。浮字最近血条可能随漂移换列，不得直接绑定受击者。
- f2869f4e 的前景 RGB 标记法在同局后续 8 段 384 帧人工选点中从 3/14 到 11/14，新增 9 处、退步 1 处、另 3 条未配对。只定位标记，不读伤害。ce69049e 增加两帧截断提示，没有放宽三帧条件。复现从 docs/REPLAY_FRONT_TIES_ZH.md 的 Release 原片地址及 FFmpeg 命令生成 333.rgb 与 late 文件，运行 python tools/board/audit_marker_overlap.py /tmp 和 python -m unittest tools.tests.test_marker_overlap。不依赖当前云端缓存。
- 首个待办是比较 340.40 第 34–36 帧和 773.40 第 28–30 帧在 rgb_candidates 内局部极小值筛选、跨尺度去重前后的候选及遮挡区域。两例均从边长 24 到 18 后出现新的 24 框，尚不能区分图像遮挡与检测损失。保留原评分、分开报告退步与未配对。后续优先核验国服移动 S19 真实战斗资料，禁止混用 PC 或错季。
- 保持 1350 ms 推理预算、1500 ms 安全限制、可信门和只读隔离。OCR 关闭空转的模拟器结果未部署，ARM 真机性能、购买、整局自动化与真实胜率均未验证。用户暂不便真机测试。常规工作建议中档，不假定可读取额度。


## CC 接手检查点（基线 e4227ece，2027-01-02）

- 核验 Codex 纯文档交接 e4227ece：主CI 53291502008 / job165036757831 SUCCESS，605 JVM、249 Python（240+9），固定签名，artifact18463865236 未过期。前一源码 ce69049e 不变；工作区清洁快进后开展本次离线研究。
- 新增浮字第三帧候选损失独立审计（tools/board/audit_marker_candidate_loss.py）。原片三个固定裁片SHA均一致，340.40/36 与773.40/30两处续接尺度18/16/14的最低RMS分别58.0158/58.7438/51.4019和53.6049/56.2289/50.6194，均超过40；门后、极小值后、去重后三阶段均0兼容。原全片检测与单帧去重结果逐项一致。视觉有新大标记重叠，不能分离旧标记残余，尚不能断言真实遮挡原因；排除两处去重丢失解释，不改变检测规则、三帧门、原11/14、退步1及未配对3。新增2项测试，本地工具全套242项通过（扩展稀疏检出后），待同SHA主CI。详见 docs/REPLAY_FRONT_TIES_ZH.md。
- 下一步转向更广泛战斗证据、国服真实技能数据及移动身份，不继续针对两例放宽门槛。指定真机包0.4.30(34)/79e401c2/18389913366、1350/1500ms、可信门、只读隔离保持。真实ARM、实际购买、整局与真实站位效果未验。


## CC 检查点（基线 4f4e36a，2027-01-02）

- 4f4e36a 主CI 53292327198 / 165039359704 SUCCESS，605 JVM、251 Python（242+9）、固定签名，artifact18463462305未过期。第三帧分层审计已获主构建验证。
- 国服技能结构审计：508f29ff独立CI 53259966393已经核实211个首星唯一关联仅24个满足四星严格一致。新增首个不一致原因互斥统计（后续第几星首次无唯一关联、detail索引漂移或原字面前缀变化），不把187个失败解释为错误技能数据；不修改严格关联或推导战斗机制。强制统计总和及旧严格稳定数一致。2新增测试，技能11项及工具全套244项本地通过，官方固定三源独立CI待验。详见 docs/OFFICIAL_COMBAT_FIELD_INVENTORY_ZH.md。
- 真机和实际战斗效果未验，指定包79e401c2/18389913366、1350/1500ms、可信门与只读隔离保持。下一步核验真实录像尾部的显示证据，不将结果图标或数值直接作为真实战斗标签。


## CC 检查点（基线 b34c59dd，2027-01-02）

- b34c59dd 主CI 53292703034 / 165040544057 SUCCESS，605 JVM、253 Python（244+9）、固定签名，artifact18463224720未过期。独立技能数据审计53292702987首次11测试通过、hero源两次TLS握手超时未取得统计，已仅重试一次（待结果），不编造类别。
- 使用既有固定ZIP 18391756846逐一核132帧摘要和尺寸，人工看44尾锚及顶部栏，新增无头像/账号的可见元数据和严格覆盖校验：tail_before 19/22计时0–5、3组>5；tail_after20同阶段、1跨阶段、1终局；13组计时0–2、7组>2、1叠加未知、1终局。7例顶部展开记录相应序号的6勾1叉，仅图形证据。新增4测试，本地工具248通过。
- 两个9帧原片补窗606与863，以及既有1645/1732尾锚：606和863黄环读数95→86、86→75，阶段记录对应槽和黄环旁红叉；1645/1732黄环63保持且蓝勾，另一榜单条目58→40、40→22、红叉，1732相应槽也蓝勾。仅按同局可见图形、数字和时序作对照，不确认用户账户身份、图标语义或真实输赢；22正式结果仍UNKNOWN、训练0。原片片段SHA及复现见 docs/BATTLE_OUTCOME_EVIDENCE_AUDIT_ZH.md。无生产改动。
- 继续优先核实国服移动端真实规则与身份，避免单窗口局部调参。指定79e401c2/18389913366、1350/1500ms、可信门及只读隔离保持。真实ARM、实际购买、整局与真实胜率未验。


## CC 检查点（基线 d2e2ef50，2027-01-02）

- d2e2ef50 主CI 53293018135 / 165041529019 SUCCESS，605 JVM、257 Python（248+9）、固定签名，artifact18463951036未过期。国服技能独立审计53292702987仅一次网络重试后job165041357114 SUCCESS，11测试、三个固定源SHA一致。211个首星唯一关联的首次失败187个全部是原文字前缀变化（第2星186、第3星1），24严格稳定，无首次索引/唯一链接失败；这不等于数据错误，后续应区分前缀格式/数值变化与真实语义，不能剥离后当引擎公式。0 engine-ready。
- 新复现棋盘只读空格标定错配：BoardCellEmptyAppearanceProfile创建只要求ROI中心落入指定格容差矩形，重叠时相邻ROI交换仍获得可信空外观；已存在同ID/同版本但位置交换的几何时，BoardCellScanPipeline亦未核对profile实际ROI索引而接受完整37格。现在单帧和稳定多帧创建均要求声明索引在原容差内且在全部合格棋盘/备战席中心中唯一最近（同现有归一化距离及1e-6等距保护）；扫描组合复核存储profile实际ROI索引。原源码2新增回归实际错误接受；修复51/51本地Kotlin/JUnit验证通过，包括正常近邻ROI、交换拒绝、同ID旧profile拒绝和原分类/工厂/标定回归。不自动重排、不降低阈值、旧几何不匹配时37格UNKNOWN，主CI待验。
- 本次仅只读识别保护，指定0.4.30(34)/79e401c2/18389913366、安全1350/1500ms、可信门、只读隔离不变。真实ARM、购买、整局、真实胜率与战斗机制未证。


## CC 检查点（基线 0c5d6206，2027-01-02）

- 0c5d6206 主CI 53293416601 / 165042764138 SUCCESS，607 JVM、257 Python（248+9）、固定签名，artifact18463982793未过期。空格ROI索引及同ID几何错配保护已通过完整主构建。
- 国服官方技能前缀漂移细分：本地成功重新取得固定chess.js/SDK/detail UI，SHA全匹配。211首星唯一关联中24个原前缀完全一致，187个仅ASCII数字/小数token变化，非数字文字、符号、单位、空白及标点保持；178个恰一非恒定前缀token四星逐项等于各星向量的原字面值，2多个位置，7无匹配，0后来链接缺失/变位，0非数字结构变化，0缺向量。分层覆盖和计数总和校验；不重新绑定原前缀、不执行公式，严格24不变，0 engine-ready。新增3合成回归，技能14项/工具全套251项本地通过，新主CI和独立三源CI待核。详见 docs/OFFICIAL_COMBAT_FIELD_INVENTORY_ZH.md。
- 本轮从Codex交接e4227ece起第5次实质检查点。后续优先利用已获更广结算线索、实际棋子身份与国服补丁核验，避免针对局部漏检放宽门。指定79e401c2/18389913366、1350/1500ms、可信门、只读隔离保持；真实ARM、实际购买、整局及真实站位效果未验。


## CC 正式交接（2027-01-02，已验证源码 ad3e5798）

- CC 本轮自 Codex 交接 e4227ece 至 ad3e5798 5次快进保存全部通过，15文件（605增/16删）且原WORKLOG 541034字节完整前缀保留至547710字节，远端与本地HEAD一致、工作区清洁，无待合并检查点。生产改动仅BoardCellPixelClassifier.kt、BoardCellScanPipeline.kt的只读空格索引绑定保护。此次交接提交仅更新两份文档，按新SHA查询CI并补记；交接快进后CC停止修改开发分支。
- 最新已核源码 ad3e579804553892139c9cb2932433c33d92e40d：主CI53293723096 / job165043723701 SUCCESS，607 JVM、260 Python（251+9）、固定签名SHA256 0937ce0288d28f5eafa810390b2548c6f78d796851ba8a12c79b7d26985df1a5，artifact18463204607未过期，ZIP SHA256 59accd116af197fdfe111502e2fdad0696cb62f1c299a4cab142174c68b28306。独立国服技能审计53293723164 / job165043723626 SUCCESS，14项测试，固定三源及全部聚合与本地一致：211首星唯一关联，24严格稳定、187仅数字前缀变化，其中178恰一、2多个、7无逐星字面吻合，0 engine-ready。非数字文字与符号/单位保持不变，但不推断真实技能机制/客户端版本；详见 docs/OFFICIAL_COMBAT_FIELD_INVENTORY_ZH.md。
- 战斗录像：两处第三帧漏续接在原RMS40门与几何交集之前便无合格候选（最低51.4019及50.6194），非局部去重导致；三帧门、原11/14、退步1、未配对3保持。22战斗候选44尾锚全面人工复核，7例展开记录6勾1叉；606/863黄环95→86、86→75且红叉，1645/1732黄环63保持且蓝勾、另一榜单条目下降且红叉。仍为同局局部证据，22正式单轮结果UNKNOWN、训练0，未验证图标语义、用户身份或真实站位胜率。详见 docs/REPLAY_FRONT_TIES_ZH.md、docs/BATTLE_OUTCOME_EVIDENCE_AUDIT_ZH.md。
- 优先下一阶段：从上述更广结算证据入手核验结果归属与国服真实战斗规则，避免只围绕局部浮字调参；利用固定官方结构和录像核实技能、棋子属性、战斗机制和站位策略，提高移动身份及遮挡还原。合成模拟与真实回测分开；不混用PC/错季。全屏OCR模拟器关闭空转530–719ms/18次严格对照已经通过，独立ARM诊断编译验包而未实测手机，候选未部署。指定真机包0.4.30(34)/79e401c2/18389913366、1350/1500ms、可信门、只读隔离不变；实际购买、整局、真实胜率均未验证。用户目前无时间真机测试。
- 推理默认中档、常速；复杂识别/跨平台数值/关键架构或证据充分的重复阻塞时，先保存再用通俗中文主动提醒推荐高/极高（Max/Ultra仅确有必要）、原因和待解决目标，等待时继续不依赖该问题的工作，解决后提醒恢复中档。不得假定可读额度或自行变更界面。逐项或约10分钟保存，60–90分钟或8–12项全面复核；未完成独立检查点分支并记录哈希。出现额度告警优先保存交接，严禁双写。循AGENTS.md，以实际开发、测试、CI为准。

## Codex 接手与官网技能显示标签（基线 d741f95d）

- 交接主 CI 53299016940 / 165060381947 已核成功，607 JVM、251+9 Python、固定签名通过，18466805046 未过期。另核 ad3e5798 主 CI 53293723096、18463204607 和独立 53293723164 的 14 测通过。
- 固定官网棋子文件 SHA 与独立日志相符。178 条逐星唯一数字关联中 71 条满足严格单值标签和加成格式，38 多数字、67 其他措辞、2 四星向量改写前三项中的内容。本地 18 测通过，本提交主 CI 和独立审计待核。见 docs/OFFICIAL_COMBAT_FIELD_INVENTORY_ZH.md。
- 下步核查两条四星改写及其他措辞的限定条件。仅官网显示语义，未核客户端补丁、真实战斗、真机及购买。保持 1350/1500 ms、可信门、只读隔离和指定 79e401c2 / 18389913366。

## Codex 技能选敌距离字面核验（基线 fdac2d69）

- 主 CI 53299364527 / 165061464729 已核成功，607 JVM、255+9 Python、固定签名通过，18466009626 未过期。独立 53299364476 / 165061464130 成功，18 测及 71 条标签汇总一致。
- 两条四星向量改写均只涉及第一项。94 组官网技能描述中 12 组有最近或最远措辞，发现最近目标数字逐星 3/3/10/10 一组，最远另有 3 格、4 格和排除条件。新增 5 测，本地 23 项通过，主 CI 与独立复算待核。详见 docs/OFFICIAL_COMBAT_FIELD_INVENTORY_ZH.md。
- 下步区分首个命中、瞄准对象和伤害分摊。未验证客户端补丁、实际选敌、真机和购买，1350/1500 ms、可信门、只读隔离和指定 79e401c2 / 18389913366 不变。

## Codex 距离短语用途审计（基线 5ad76331）

- 前次主 CI 53299892363 / 165063133948 成功，607 JVM、260+9 Python、固定签名通过，18466493416 未过期。独立 53299892291 / 165063133369 成功，23 测和距离统计一致。
- 官网四星上下文核验：1 组引导向最远敌人但描述首个命中，2 组最近敌人分摊，5 组发射方向。单独保存原数量和范围统计。新增 4 测，本地 27 项通过，本提交 CI 待核。见 docs/OFFICIAL_COMBAT_FIELD_INVENTORY_ZH.md。
- 下一步用合成场景检验瞄准与拦截分离时的站位退步。未验真实客户端机制、真机或购买，保留 1350/1500 ms、可信门、只读隔离及指定 79e401c2 / 18389913366。

## Codex 合成首击拦截（基线 24c3284d）

- 53301703543 / 165068777381 已核成功，607 JVM、264+9 Python、固定签名通过，18468045013 未过期。独立 53301703479 / 165068776794 的 27 项测试及用途统计通过。
- 仅测试目录新增可选 interceptCenters，默认关闭。选定瞄准目标后按轴坐标精确共线判定最近活敌中心，使用同时结算前的存活状态。Python 用双倍水平坐标交叉核对两种错位各两种站位。新增 3 项 JVM 待同 SHA CI。复现见 SyntheticInterceptionTest。
- 合成反例中直击后排预期胜，前排拦截预期同归于尽，横移一列解除拦截。未模拟弹道宽度、移动或客户端机制，不能据此给真实站位建议。下一步联合审计直击与拦截下的换位退步。1350/1500 ms、只读隔离、可信门和指定 79e401c2 / 18389913366 不变。

## Codex 直击与拦截联合站位退步保护（基线 3ae00cd0）

- 已核主 CI 53302212166 / 165070366455 成功，610 JVM、264+9 Python、固定签名通过，18467807111 未过期。
- 独立 Python 双倍坐标枚举 28 格 × 16 情形。合成前排 0→5 列直击对照改善 2、持平 6；加入拦截后改善 4、持平 10、退步 2。新增 2 项 JVM 测试核验逐格分数与精确搜索，待本 SHA CI。见 docs/INTERCEPTION_SEARCH_ZH.md。
- 下一步检验多名挡路单位与非中心偏移敏感性。只在测试目录，未验证国服战斗、真机和购买，保持 1350/1500 ms、可信门、只读隔离和指定 79e401c2 / 18389913366。

## Codex 多重拦截与水平偏移敏感性（基线 dc197f4c）

- 主 CI 53304175689 / 165076542872 已核成功，612 JVM、264+9 Python、固定签名通过，18467414488 未过期。
- 仅合成测试新增可选四分之一列水平容差。双倍坐标 Python 对照 28×24 种情形，原 5 个全胜格中 3 个有退步风险。新增多重拦截、精确搜索与无效配置共 3 项 JVM 回归待本 SHA CI。详见 docs/INTERCEPTION_SEARCH_ZH.md。
- 下步对照有限射程及其他阵型，独立核验实际碰撞资料。仍无真实战斗或胜率结论，未验真机及购买，保留 1350/1500 ms、可信门、只读隔离、79e401c2 / 18389913366。

## Codex 基础半自动准备 · 单目标限制（基线 72d6bea9）

- 核主 CI 53307586769 / 165087232609 成功，615 JVM、264+9 Python、固定签名通过，18468234906 未过期。
- 主界面从现有国服目录选一个首格试购目标，默认关闭。报价 ID、名称和价格必须全部相符，重选清除旧确认，派发前复查选择。保留手动二次确认、独立新帧和单次锁。新增 3 项 JVM 回归待本提交 CI。
- 仅开发检查点，未验证手机、购买或持有，不开放连续操作。下一步核对回执及异常停手，保留 1350/1500 ms、只读隔离、指定真机包 79e401c2 / 18389913366。

## Codex 单次试购后双帧备战席复核（基线 a1f0300f）

- 上次 CI 53321396610 / 165130768754 成功，618 JVM、264+9 Python、固定签名通过，18475825427 未过期。
- 修正只比较最后一帧备战席的问题。新增占用须绑定原帧和时间，连续两帧同格新增且扣款、商店一致。多格变化或原标签持续存在时明确提示结果未知。4 项回归待本提交 CI，见 docs/SINGLE_SHOP_TRIAL_TEST_ZH.md。
- 仍需双确认，严禁据此认定持有或解锁重试。1350/1500 ms、只读隔离和指定包 79e401c2 / 18389913366 不变。下一步核查手势超时与迟到回调，尚无真机购买证据。

## Codex 单次试购迟到回调隔离（基线 a42bffa7）

- 已核 53323550959 / 165137607348 成功，622 JVM、264+9 Python、固定签名通过，18476357095 未过期。
- Android 延时任务可能晚于实际期限执行。手势派发和回调均用 elapsedRealtime 复核 2000 ms 时限。旧会话、校准或选项下的反馈不得进入新上下文，后续观察亦复核。新增 2 项 JVM 回归，待本提交 CI。
- 保留双确认、单次锁、1350/1500 ms、只读隔离和指定 79e401c2 / 18389913366。未验证真机、购买、持有。下一步核对普通完整报价的新鲜帧和目标可见性，诊断通道仍不可派发。

## Codex 首格目标实时提示（基线 d29a219f）

- 已核 CI 53323927490 / 165138787407 成功，624 JVM、264+9 Python、固定签名通过，18475817508 未过期。
- 仅对普通已发布的匹配目标报价显示首格名称、费用、待复核或可再次确认。原六秒静态复核提示改为按报价时效更新。预览与实际按键共用时间和独立帧判定，预览不消耗确认。新增 3 项 JVM 测试待本提交 CI。
- 保留双确认、单次锁、1350/1500 ms、只读隔离和指定包 79e401c2 / 18389913366。真机悬浮窗显示时效、购买及持有未验。下一步核对遮挡和完整报价采集节奏。

## Codex 首格遮挡检查与手势像素对齐（基线 12999303）

- 上次 53329770121 / 165157355466 成功，627 JVM、264+9 Python、固定签名通过，18479280383 未过期。
- 原 x×宽度 投影与实际 round(x×(宽度−1)) 可能相差一像素。保留原边距，增加实际触点复核，拒绝无尺寸面板。提示与派发共用窗口检查，派发前在窗口查询后再次检查报价帧龄及身份。新增 2 项 JVM 测试待 CI。
- 保留 1350/1500 ms、首格双确认、只读隔离和指定 79e401c2 / 18389913366。未实测 Android 悬浮窗、购买及持有。后续核普通报价新鲜率、手动遮挡移开和复核提示时长，见 docs/SINGLE_SHOP_TRIAL_TEST_ZH.md。

## Codex 静止商店首格目标加采（基线 61c0f692）

- 已核 53330125007 / 165158471401 成功，629 JVM、264+9 Python、固定签名通过，18479241405 未过期。
- 静止画面以往可能等两次 5 秒兜底才凑齐 3 帧。仅已发布普通画面的已校准五格精确、首格目标匹配且回合余额可靠足够时，行未稳定可逐帧申请加采。5 秒内最多 3 次，不续期，保留忙碌跳过和 1200 ms 最小间隔。加采本身无报价、确认或派发权限。
- 理想静态时序推算，持续供图且处理不超过 1200 ms 时第 3 帧最早从约 10 秒提前到 2.4 秒开始采集。新增 3 项 JVM 回归待 CI。保留双确认、1350/1500 ms、只读隔离和指定 79e401c2 / 18389913366。真机供帧、性能及购买均未验。下一步核对实际完整报价频率与耗时。

## Codex 普通报价与复核时效统计（基线 1568291f）

- 上次 53330785690 / 165160608314 成功，632 JVM、264+9 Python、固定签名通过，18478439993 未过期。
- 复用周期和暂停时的诊断记录，新增 shop_live_eN_qN_hN_msN，分别计独立加采、完整报价候选、可提示目标帧和首次准备提示时平均剩余毫秒。同帧重绘去重，不保存内容，不逐帧写盘。新增 2 项 JVM 测试待 CI。
- 保留双确认、单次锁、1350/1500 ms、只读隔离和指定 79e401c2 / 18389913366。暂无手机实测。后续结合 frame_published 和最新累计快照定位瓶颈，见 docs/SINGLE_SHOP_TRIAL_TEST_ZH.md。

## Codex 首格自动买一次（基线 47657b12）

- 已核 53331116419 / 165161659783 成功，634 JVM、264+9 Python、固定签名通过，18478388208 未过期。
- 用户授权开发自主购买。新增默认关闭的 30 秒长按授权，首格双新帧自动复核后最多派发一次，共用原手势、安全门及回执。手动双确认保留，诊断数据仍隔离。新增 5 项测试待 CI。见 docs/SINGLE_SHOP_TRIAL_TEST_ZH.md。
- 尚无真机购买及持有证据，禁止连续重试。保留 1350/1500 ms，原指定包 79e401c2 / 18389913366 不含本功能。后续核验 CI、不同槽位价格几何及回执。

## Codex 五格自动买一次（基线 35eecf07）

- 已核 53338059545 / 165183834131 成功，639 JVM、264+9 Python、固定签名通过，18482246020 未过期。
- 长按授权后按最左匹配选择目标，使用对应格的正式标价、校准坐标和独立新帧。购买后检查目标格及其余四格，原手动流程限定第一格。诊断候选不参与决策。增加 3 项测试覆盖五格几何、重复目标和回执，待本提交 CI。
- 保留 1350/1500 ms、30 秒授权及一次派发锁，原指定包 79e401c2 / 18389913366 无新功能。五格标价几何仅合成平移回归，未验证手机、购买或持有。下一步核 CI 及各格实测，仍不得据扣款或新增占用开启连续购买。见 docs/SINGLE_SHOP_TRIAL_TEST_ZH.md。
