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
