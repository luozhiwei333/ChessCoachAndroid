# Mainland China Cloud Connectivity and Fail-Closed Policy

Status: design specification with partial Android client safeguards implemented; not end-to-end integrated or device-validated.

## Product requirement

The Android game client must not require a VPN as a product prerequisite. The phone connects only to the project's HTTPS gateway. The gateway connects to a model provider that is lawfully available to the operator in the deployment region. Do not route around provider geographic restrictions or assume that a VPN makes a provider supported.

## Network topology

- Android client -> project HTTPS gateway: TLS only, short-lived session token, no model-provider key in the APK.
- Gateway -> configured model provider: server-side credentials, provider adapter interface, explicit deployment-region and provider availability checks.
- Keep provider-specific request/response formats behind a ModelProvider interface. Android contracts remain provider-neutral.
- The current server/app.py is an OpenAI-specific prototype and is not a mainland-ready production deployment. No production gateway endpoint or credentials are configured.

## Client state machine

1. ONLINE: gateway health check and authenticated request succeed within configured latency budget.
2. DEGRADED: packet loss, timeout, elevated latency, HTTP 429/5xx, or transient DNS/TLS failure. Do not queue game actions; back off inference requests.
3. OFFLINE: no validated gateway connection. Stop issuing actions immediately. Keep only confirmed match memory locally.
4. RESYNC: after connectivity returns, capture a brand-new frame, rebuild observation, compare it with the last confirmed state, and request a new decision. Never replay queued actions.

## Action safety invariants

- Each decision is bound to requestId, frameId, and a short server/client freshness window.
- Each action is single-step and idempotency-keyed. The gateway must reject duplicate requestIds.
- If a request times out after upload, its execution status is UNKNOWN; the client must capture a new frame before considering any retry.
- Never retry a tap, swipe, purchase, reroll, sell, equip, or augment selection automatically.
- Any missing response, stale frame, context mismatch, unknown execution result, or failed post-action verification fails closed to NO_OP / pause.
- Connectivity recovery does not authorize execution of stale commands.
- The user can always stop automation locally, independent of network state.

## Retry and timeout policy

- Health probes may use bounded exponential backoff with jitter.
- Inference calls may be retried only when the gateway explicitly confirms that no decision/action was produced for that requestId. Otherwise transition to RESYNC.
- Do not retry non-idempotent game actions.
- Set finite connect/read timeouts; cancel in-flight inference when automation is disabled or the game leaves foreground.
- Avoid aggressive polling. Trigger inference on meaningful state changes and decision points rather than every captured frame.

## Privacy and operational controls

- Send only the current game frame and the minimum structured state required for a decision.
- Do not upload unrelated screen content; only publish frames while the official target game is foreground and user recognition is enabled.
- Use short-lived per-session tokens, rate limits, request size limits, TLS, and server-side secret storage.
- Provide a clear connection state and pause reason in the overlay; do not expose raw credentials or verbose server errors.

## Required validation before claiming readiness

- Mainland Wi-Fi with no VPN.
- Mainland mobile data with no VPN.
- Wi-Fi <-> mobile data handover during an active match.
- VPN on/off transition as a stress test, not a dependency.
- DNS failure, TLS failure, high latency, packet loss, gateway 429/5xx, and model timeout.
- Timeout after request upload, followed by resync; verify no duplicate game action.
- App background/foreground, screen capture revocation, and target game losing foreground.
- Real-device latency and data-usage measurements.

## Current implementation gap

Implemented in the Android codebase:

- `AgentNetworkMonitor` uses `ConnectivityManager` and reports only a validated internet route (`INTERNET` + `VALIDATED` capabilities). `ACCESS_NETWORK_STATE` is declared.
- `SingleStepAgentCoordinator` now accepts an injected network-availability check and fails closed before capture/cloud decision and again immediately before dispatch. Unit tests cover offline-at-start and network loss after a cloud response.
- The Kotlin HTTPS provider has finite connect/read timeouts and disables redirects.

Still not integrated or validated:

- The monitor is not yet owned by the Android service lifecycle or injected into a live coordinator instance; the coordinator itself is not wired to a concrete action executor.
- A validated internet route does not prove the configured gateway/model provider is reachable; gateway health checks and ONLINE/DEGRADED/OFFLINE/RESYNC state transitions remain unimplemented.
- No production gateway deployment, mainland model provider selection, durable match-memory store, or real-device network validation exists.

Treat this document as requirements plus a partial implementation record, not evidence of end-to-end readiness.


## Shop-region calibration gate (2026-12-28)

Added `ShopRegionCalibration` as a fail-closed boundary between screen-wide champion-name hypotheses and shop-slot observations. It requires an explicitly device-verified calibration ID, game-build identifier, aspect ratio, normalized shop ROI, and five measured slot centers. It rejects unverified calibration, orientation/aspect-ratio mismatch, invalid geometry, low-confidence candidates, and candidates outside their measured slot windows.

The accompanying unit tests use synthetic geometry fixtures only; they do not claim to represent the live game layout. The gate is not yet wired into `CaptureService` or the decision coordinator, and no real-device calibration has been performed. Shop observations therefore remain diagnostic-only and must not authorize taps.
