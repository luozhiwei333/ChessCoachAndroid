# Automation Architecture Reuse Audit

Date: 2026-12-28
Target: JCC CN S19 Android client. Do not substitute PC TFT data or assets.

## Decision summary

Build an on-device Android automation shell around the existing ChessCoach app, then connect it to a verified perception/decision loop. Reuse proven lifecycle and gesture patterns, but do not blindly add a second capture service or import an entire bot whose target game/platform differs.

## Mature projects inspected

### 1. steve1316/android-cv-automation-library

- Repository: https://github.com/steve1316/android-cv-automation-library
- Latest inspected release: 3.2.6 (2026-12-21).
- License: GPL-3.0 (confirmed from repository README and LICENSE).
- Relevant implementation: `MyAccessibilityService.kt` exposes tap, swipe and scroll via Android `dispatchGesture`; `MediaProjectionService.kt` manages capture; `BotService.kt` and overlay classes manage lifecycle and control UI; `ImageUtils.kt` contains OpenCV/OCR helpers.
- Its sample app targets SDK 30, while the current ChessCoach app targets SDK 35. The library source currently compiles against SDK 36 and Java 17, but Android 14+ MediaProjection behavior must be checked in the consuming app. Its own documentation warns that its MediaProjection implementation has target-SDK caveats. Do not assume an AAR dependency is drop-in compatible.
- The current ChessCoach app already owns a MediaProjection foreground service and registers a MediaProjection.Callback before creating its VirtualDisplay. Importing the library's capture service would duplicate ownership and risk breaking the existing capture path.
- Preferred reuse: isolate and adapt the gesture/lifecycle patterns, or integrate only the minimum required service code after confirming the GPL-3.0 obligations and API-35 behavior. Preserve license notices and make corresponding source available if distributing a combined GPL work.

### 2. TeamFightTacticsBots/Alune

- Repository: https://github.com/TeamFightTacticsBots/Alune
- License: AGPL-3.0.
- It is a Python bot that controls a connected Android phone/emulator through ADB over USB/TCP, captures frames and searches UI templates.
- Its README explicitly says it farms pass XP/events, will not support ranked, and users should not learn from its decisions. The README identifies TFT Set 17.
- It is not an Android in-app library and is not a competitive strategy engine. Do not transplant its TFT package names, game assets, coordinates, Set 17 data, or gameplay decisions into JCC CN S19.
- Reuse only general ideas for an action state machine, ADB/device command sequencing, screen-state checks and post-action verification. AGPL obligations apply to copied/modified code; prefer independent implementation of generic concepts unless an explicit AGPL integration is chosen.

### 3. zhansan379/jcc_s18

- Repository: https://github.com/zhansan379/jcc_s18
- License: MIT.
- Relevant methods: tight OCR crops with field validators, dual-read gold validation, five independent shop slots, green-health-bar board-unit detection, explicit provenance and warnings.
- It is a PC emulator S18 project with fixed 16:9 calibration; it is not a mobile S19 data source. Reuse architecture only, then recalibrate for the actual JCC CN mobile client and current aspect ratio.

## Existing ChessCoach integration facts

- `app/src/main/AndroidManifest.xml` currently declares the MediaProjection foreground service but no AccessibilityService.
- `CaptureService.kt` already owns MediaProjection, VirtualDisplay, ImageReader and overlay lifecycle.
- `app/build.gradle.kts` targets SDK 35, min SDK 26, Java/Kotlin 17; it currently depends on ML Kit Chinese OCR, ONNX Runtime, OpenCV 4.5.3 and coroutines.
- Therefore the first automation milestone should add a separately gated gesture executor, not replace capture.
- No game action may be issued unless the game package is confirmed in foreground, a fresh frame has been analyzed, the action is within screen bounds, and a post-action frame confirms the expected state transition.
- If the state is uncertain, stop and request user intervention. Never chain actions based only on a successful dispatch return value.

## Implementation gates

1. Confirm the exact installed JCC CN package name and whether the user accepts enabling Android Accessibility Service.
2. Implement a gesture executor with explicit allowlist, normalized coordinates, action timeout, cancellation/pause, foreground-app guard and one-action-at-a-time queue.
3. Add instrumentation/unit tests for coordinate transforms, gesture validation, cancellation and state-transition verification.
4. Verify Android API 35/Android 16 capture + accessibility coexistence on device before enabling any game action.
5. Keep automatic play disabled by default; first test with a harmless non-game target or no-op preview. Enable in-game automation only after explicit user opt-in and compatibility/rules review.
6. Integrate JCC CN S19 vision and strategy only after their inputs pass provenance and confidence checks.

## Known limitations

- A successful `dispatchGesture` means Android accepted the gesture request; it does not prove the game accepted the intended purchase, drag, augment or equip action.
- Accessibility permission is a sensitive user-granted capability. The app must explain the scope and provide an immediate stop control.
- Full hands-free ranked play is not yet demonstrated. No APK should be described as an auto-player until end-to-end in-game tests establish that claim.
