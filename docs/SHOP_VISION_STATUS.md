# Shop vision status — S19 CN mobile

## Current implementation

- Full-screen OCR lines are matched against the S19 CN champion-name candidate catalog; each candidate retains normalized position, text-box size, OCR confidence and exact/fuzzy identity provenance.
- Five horizontally aligned labels are grouped into row hypotheses using vertical spread, horizontal span and spacing consistency.
- `ShopRowStabilityTracker` requires repeated geometric support across recent frames and records which of the five slot identities changed between supporting frames.
- `CaptureService` loads the locally saved `shop_region_calibration` when present. With a profile, candidate rows must geometrically match its five measured slot centers and calibrated vertical band before they enter temporal stability scoring. This prevents stable lower-board text from outranking the upper mobile shop.
- A stable candidate row is validated against the current game package version, calibrated geometry, five slot identities/costs and the source frame dimensions. `ShopSlotVisualQuality` also checks that all five calibrated slot regions appear rendered.
- Only accepted validation with all five slot regions rendered is wrapped as exact-frame `FrameShopEvidence`. `AgentFrameEncoder` passes this through `CalibratedShopObservationAdapter` into `GameObservation.shop`; frame ID, calibration ID, game build, slot indices, identity and cost are checked again. If any gate fails, the shop observation is empty.
- The five calibration points are purchase-center targets, consistent with the upper shop layout on the mobile client. The actual saved profile and current game-build match still require confirmation from fresh on-device diagnostics.
- The production shop observation path is therefore no longer purely diagnostic, but it remains conditional and is not proof that the current device is producing accepted shop frames.

## Explicitly not complete

- The actual shop panel is not independently localized from card borders or another independent visual boundary.
- Per-card image/name crops are not independently recognized; the current path still depends on calibrated geometry plus OCR row hypotheses.
- A stable row can still be another changing UI region if the calibration/profile is wrong or the screen is atypical; visual quality checks do not establish semantic card identity by themselves.
- Popup, refresh, purchase animation, partial occlusion, low brightness and transitions need real-device acceptance.
- Purchase result verification (0.4.22) requires exact gold delta against observed slot cost plus a frame-bound increase in the purchased champion's owned count. It additionally requires explicit complete board+bench coverage on both frames. The current live capture adapter does not set that coverage flag, so the verifier correctly returns INCONCLUSIVE and automatic purchase remains blocked.
- The action coordinator and shop gesture executor are not yet wired into the production runtime. Shop observations do not currently cause automatic purchases.

## Next acceptance steps

1. Use fresh 0.4.20+ device diagnostics to confirm the saved calibration ID, current game build, five rendered slots and repeated `shop_analysis_accepted` events.
2. Validate identity and cost stability over several fresh frames, including a shop refresh and a popup/transition case.
3. Implement and validate complete calibrated board+bench coverage in the live observation pipeline. Until that evidence is available on both frames, purchase verification must return INCONCLUSIVE and stop.
4. Wire the purchase executor only after the runtime, consent, accessibility connection, network, foreground and frame-freshness gates are lifecycle-integrated.
5. Add other shop actions only after each has independent preconditions and a visual-specific verifier.

## Safety rule

Uncalibrated or uncertain shop rows must remain empty/unknown to the agent. A candidate champion name is not sufficient evidence to authorize a tap.
