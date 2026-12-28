# Sunflower Porting Notes

Source: https://github.com/Carey8175/Sunflower
Audited upstream revision: current default branch at 2026-12-28.
License: MIT, copyright 2024 Wang Wenjie. Any copied substantial source must retain the copyright and license notice.

## Source files inspected

- `sunflower/adb.py`: ADB TCP connection, screenshot acquisition, PaddleOCR wrapper, crop OCR, click/swipe/back.
- `sunflower/datatype.py`: game screen-state enum, `BoundingBox`, static regions/buttons, `BasicGameInfo`, `Chess`.
- `sunflower/sunflower_catcher.py`: OCR reads coin, level, stage, five shop slots, augments, board/candidate unit details.
- `sunflower/sunflower_control.py`: actions for buy XP, roll, sell, move, choose augment, buy shop slot, evolve.

## Reuse assessment

### Reuse after adaptation
- Typed game state concepts: `GameState`, `BasicGameInfo`, and `Chess` are useful domain models.
- Action vocabulary and separation: `buy_chess`, `buy_xp`, `roll`, `sell_chess`, `move_chess`, `choose_augment`.
- OCR crop/result abstraction: bounding-box plus text and confidence, provided coordinate offsets are normalized and validated.
- Screen classification as a prerequisite to allowing in-game actions.

### Do not copy unchanged
- All `SpecificArea` and `SpecificButton` constants: fixed 1024x720 coordinates from an older Double Up era.
- ADB TCP connection assumptions, `wm size` / `wm density` manipulation, and `input` shell commands: our Android app should use its existing MediaProjection and AccessibilityService, not start a second control channel.
- `SunflowerUtils.is_hero` / `is_augments` fuzzy matching: current implementation picks a maximum similarity candidate without a safe unknown threshold; this can silently turn uncertainty into a wrong champion or augment.
- OCR calls that click UI merely to reveal data (e.g. player HP/equipment inspection): the new agent must not perform exploratory clicks without a planned and reversible action.
- Old season champion, augment, item, shop odds, and pool data.

## Important implementation gaps upstream

- The README says gameplay logic and LLM strategy integration are TODO; this is an SDK rather than a finished autonomous ranked agent.
- `sunflower_main.py` leaves `init_game()` and `main()` unfinished.
- Screen regions and action coordinates are coupled to a single emulator layout.
- The project does not provide a robust post-action verification loop. The new implementation must capture a fresh frame and validate the expected state delta after every action.

## Target architecture for this project

1. Android capture: current MediaProjection pipeline, one immutable frame per observation.
2. Local preprocessing: frame dimensions/orientation, image quality, lightweight screen-state checks only.
3. Cloud multimodal reasoning: send selected full-frame and detail crops with structured history; request a typed observation and a bounded next action.
4. Deterministic guard: validate S19 CN data provenance, action preconditions, gold/slot/board constraints, and confidence/uncertainty.
5. Android execution: existing AccessibilityService gesture layer; no ADB server inside the phone.
6. Verification: capture a new frame, compare state delta, mark action confirmed/failed/unknown; stop on unknown rather than chaining blind actions.

## Migration sequence

- Port domain models first, without old coordinates.
- Define normalized coordinate and frame metadata contracts.
- Define typed cloud request/response schema and action enum.
- Add action precondition and postcondition tests.
- Connect only a single safe action at a time until visual verification is proven.
- Expand to shop, economy, board placement, items, and augments after each action family passes tests.

## Data admission

All game rules and assets must be verified for mainland-China 金铲铲之战 S19. PC 云顶之弈 / international TFT data is not a substitute. Unverified shop odds, shared-pool counts, XP curves, champion identities, or augment effects must remain unknown and must not authorize irreversible actions.