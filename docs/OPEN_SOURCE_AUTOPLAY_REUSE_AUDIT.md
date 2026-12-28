# Open-source Autoplay Reuse Audit (2026-12-28)

## Goal

Build a hands-off Android agent for the official mainland-China 金铲铲之战 client, targeting the user's required S19 ruleset. Prefer copying/reusing working open-source code over recreating it. Do not treat PC 云顶之弈 or international TFT assets/rules as interchangeable with 金铲铲.

## Findings

### 1. Carey8175/Sunflower — best direct game-domain SDK candidate
- Repository: https://github.com/Carey8175/Sunflower
- License: MIT (verified in repository LICENSE; copyright Wang Wenjie, 2024).
- README explicitly identifies 金铲铲之战 and describes an ADB-based Android/emulator automation SDK.
- Implemented SDK scope claimed by README: read game information (champion/shop/gold/level/XP) and automate shop purchases and champion sales.
- README explicitly says gameplay logic and LLM strategy integration are TODO; project is abandoned.
- Inspected source at commit c4d6b3bc7dce2108dc79c01e57e71c740ae9fa71:
  - sunflower/adb.py: ADB TCP connection, screenshot via screencap -p, PaddleOCR, crop OCR, click/swipe/back.
  - sunflower/datatype.py: game-state enum, screen bounding boxes, buttons, shop slots, board/candidate positions, game info and chess data models.
  - sunflower/sunflower_catcher.py: reads stage, coin, level, shop, augments, board/candidate details using OCR.
  - sunflower/sunflower_control.py: click/swipe actions for shop buy, XP, refresh, sell, move, augment selection.
  - sunflower/sunflower_main.py: emulator setup, but init_game() and main() are TODO.
- Critical limitations:
  - Built for Double Up / 双城之战 era; fixed 1024x720 coordinate map and static data are not S19-ready.
  - Uses local ADB TCP port (default 16384) and wm size/wm density changes; not directly suitable for a retail physical phone without deliberate connection and coordinate strategy.
  - is_hero and augment matching use simplistic character-set Jaccard similarity and always select the max candidate; can silently misclassify. Do not copy unchanged.
  - SDK, not a completed autonomous agent. Reuse MIT-licensed capture/OCR/action/data abstractions after adapting; replace old coordinate/data/decision layers.
- Reuse conditions: retain MIT copyright and license notice in copied substantial portions and include license in distributions.

### 2. XJYdemons/JinChanChanTool — useful shop interaction, not a full agent
- Repository: https://github.com/XJYdemons/JinChanChanTool
- License: GPL-3.0 (verified in LICENSE).
- README says it supports both 金铲铲 and PC 云顶 in separate S19 data variants, but is Windows-only and does not support mobile directly (emulator use is possible).
- Automates shop-card OCR, target-card buying, and refresh; README explicitly says it does not make autonomous decisions, place units, or combine items.
- Useful reference for shop interaction/data separation. Reusing code in a distributed combined work triggers GPL-3.0 obligations; assess compatibility before copying into Android app.

### 3. WJZ-P/TFT-Hextech-Helper — closest full PC auto-player, but not reusable as-is
- Repository: https://github.com/WJZ-P/TFT-Hextech-Helper
- README and changelog describe full match automation, auto-buying and arranging units, and S19 PC TFT support.
- Explicitly for the separate PC 云顶之弈 client (Electron desktop, Windows/macOS), not Android 金铲铲.
- Repository LICENSE is CC BY-NC-ND 4.0. It permits non-commercial sharing of the unmodified work, but does not grant permission to distribute modified/derivative versions. Do not copy implementation into public Android repository without explicit author permission. Contact author for written permission if a code port is desired.
- Its S19 content is PC TFT data and must not be imported as 金铲铲 S19 data.

### 4. TeamFightTacticsBots/Alune — mobile automation patterns only
- Repository: https://github.com/TeamFightTacticsBots/Alune
- License: AGPL-3.0 (verified in LICENSE).
- README says it automates TFT Mobile through ADB for pass XP/event-token farming; explicitly does not support ranked and discourages learning its decisions.
- Not a full ranked strategy agent and not 金铲铲-specific. Reuse only after reviewing AGPL-3.0 obligations; not the primary base.

## Engineering decision
1. Preserve existing Android app as host (MediaProjection + AccessibilityService already exist in current branch); do not restart the whole project.
2. Use Sunflower as first legally reusable source for 金铲铲-specific SDK concepts and, where practical, MIT-licensed implementation. Port selectively to Kotlin or isolate a Python runtime only if dependency and lifecycle tests justify it.
3. Do not copy Sunflower fixed 1024x720 coordinates, old season datasets, or unsafe fuzzy matching. Rebuild coordinates from current device capture dimensions and verify each action with a new frame/state delta.
4. Keep agent fail-closed: no repeated buy/roll/sell actions unless preconditions are recognized and post-action evidence confirms expected result.
5. Implement finite-state loop: capture -> classify screen/state -> build structured observation -> plan one bounded action -> execute -> capture again -> verify -> continue/stop.
6. Strategy and data are separate workstreams. All champion/trait/item/augment/shop-odds/pool rules must be validated for 金铲铲国服 S19. PC TFT data is not a substitute.
7. Before claiming autonomous play, test a full game in a non-ranked/safe environment where available, then validate each action family and failure recovery.

## Immediate next implementation targets
- Port and unit-test Sunflower BoundingBox, OcrResult, and typed observation models, without carrying over old coordinate constants.
- Reuse existing Android capture and AccessibilityService action implementation rather than adding a second ADB server inside the phone.
- Build screen-state and action-verification contracts first; only then wire in game-specific observations and strategy.
- Request author permission before using TFT-Hextech-Helper code.