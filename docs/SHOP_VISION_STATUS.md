# Shop vision status — S19 CN mobile

## Current implementation

- Full-screen OCR lines are matched against the S19 CN champion-name candidate catalog; each candidate retains normalized position, text-box size, OCR confidence and exact/fuzzy identity provenance.
- Five horizontally aligned labels are grouped into row hypotheses using vertical spread, horizontal span and spacing consistency.
- `ShopRowStabilityTracker` requires repeated geometric support across recent frames and records which of the five slot identities changed between supporting frames.
- `FrameChangeMonitor` tracks broad upper and lower candidate bands independently and now exposes the names of regions whose visual difference hash changed.
- `CaptureService` correlates a stable text row's upper/lower band with same-band visual change evidence. This is a supporting signal only.

## Explicitly not complete

- The actual shop panel has not been independently localized.
- Five card borders and per-card image/name crops are not confirmed.
- A stable row plus a same-band visual change can still be another changing UI region; it is not proof of the shop.
- `ShopChampionParser.parseStableCandidateRow` remains diagnostic-only.
- No `ShopSight` is sent to the decision engine, and no buy/refresh recommendation is based on these candidates.

## Next acceptance steps

1. Detect repeated card-frame geometry or another independent shop-panel boundary cue in the actual frame.
2. Derive five per-slot crops from the detected panel, not from guessed fixed coordinates.
3. Run OCR on each name crop and visual matching on each card crop; require both to agree or fail closed.
4. Verify behavior across top/bottom layouts, game scaling, refreshes, purchases, popups and non-shop screens.
5. Only after validation, emit a structured five-slot shop observation to the strategy engine.

## Safety rule

Until these conditions pass, the coach must label results as candidates and must not tell the player to buy a specific card based on an unconfirmed shop row.
