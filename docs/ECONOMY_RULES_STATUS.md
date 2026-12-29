# Economy rules admission status — JCC CN S19

## Current status

The Android planner previously inherited default level timings and economy thresholds from the MIT-licensed `zhansan379/jcc_s18` reference implementation. Those values are useful as research candidates, but they are not evidence that the same thresholds are valid for the independent JCC CN S19 game.

As of this revision, the planner refuses to emit actions unless the caller supplies rules explicitly pinned to all of:

- `gameSetId=19`
- `gamePatch=19.2d`
- `locale=zh_CN`
- `region=CN`
- a non-empty source reference
- an explicit verified-for-target flag

No production S19 CN economy rule pack is currently admitted. Therefore the live capture path, which does not yet load such a pack, intentionally emits no economy actions. This is a correctness guard, not a completed strategy feature.

## Admission requirements

1. Verify each rule against official JCC CN S19 sources or repeatable in-client observations.
2. Record source URL / patch / locale / region and the exact rule fields.
3. Keep PC TFT and other-region data out of the production rule pack.
4. Add positive and negative tests for every admitted threshold.
5. Only then construct a verified `EconomyPlanner.Rules` instance in the runtime.

## Still missing

- Patch-pinned level timing / experience thresholds.
- Verified interest breakpoints and cap.
- Verified health/stabilization thresholds.
- Verified refresh thresholds and composition-dependent roll conditions.
- Runtime loader and schema validation for the future S19 CN rule pack.

## Source audit (2026-12-28)

- The official JCC CN 19.2d patch announcement is valid evidence for the listed champion/trait/item balance changes, but it does not publish the standard economy schedule or level-up thresholds: https://weibo.com/ttarticle/p/show?id=2309405379363272523837
- The AITFT JCC probability page explicitly says its base rules and shop probabilities reference PC TFT S19 19.2, and its champion pool counts are sourced separately from JCC; that page is therefore not admissible as proof of JCC CN economy or shop odds: https://www.aitft.com/jcc/rate
- Until an official JCC CN source or reproducible in-client evidence establishes the economy rules, the S18-derived defaults remain blocked from the live coach.


## 2026-12-29 latest official patch review

- The official JCC CN 19.2d announcement states that the update took effect on 2026-12-24 and lists champion, trait, item and mode adjustments. It does not publish a complete standard-match income, interest, experience or shop-odds table: https://weibo.com/ttarticle/p/show?id=2309405379363272523837
- A third-party JCC probability page explicitly labels its base rules and shop probabilities as references to PC TFT S19 19.2, with some JCC pool quantities separately estimated. Those figures remain inadmissible for JCC CN production rules: https://jcc.aitft.com/jcc/rate
- Therefore 19.2d patch identity can be recorded, but no new standard economy rule pack is admitted by this source review. Continue to require repeatable in-client validation or an authoritative JCC CN source for each economy field.
