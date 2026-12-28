# Visual system — Chess Coach

## Product intent
A focused, calm, premium-feeling companion for JinChanChan S19 CN matches. This is a personal non-commercial project; quality targets mature consumer Android software.

## Brand
- Original chess-strategy mark: warm gold crown/board motif on deep navy.
- No game character art, publisher logos, or unlicensed third-party assets.
- Adaptive icon foreground is kept within the central safe region; dark navy background supports launcher masks.
- Reuse the navy/gold/blue palette across launch experience, home screen, and compact overlay.

## Tokens
| Token | Value | Use |
|---|---|---|
| Ink | #0B1220 | App canvas / system bars |
| Surface | #121D2E | Primary cards |
| Elevated | #1A2940 | Secondary surfaces |
| Accent | #78AFFF | Primary actions / focus |
| Gold | #E7BD70 | Brand highlight only |
| Primary text | #F3F6FC | Main content |
| Secondary text | #AAB8CC | Supporting content |

## Interaction and content rules
- Recognition start/pause and overlay show/hide remain independent.
- Minimize remains a draggable circular entry point; it must not pause recognition.
- Show actionable instructions and confidence/status, not raw OCR logs.
- Uncertain or incomplete game state must be shown as unavailable; never imply a verified recommendation.
- Diagnostics remain an explicit troubleshooting action.
- Preserve readable touch targets and user-adjustable overlay alpha/font size.

## Required screen inventory
1. Home / current recognition state
2. Overlay permission and screen-capture authorization
3. Recognition running, paused, unavailable, and failure states
4. Overlay expanded, minimized, hidden, locked, and draggable states
5. Appearance settings
6. Diagnostics copy / clear confirmation
7. Empty-data and low-confidence coach states

## Validation still required
- Build and unit tests on each visual resource change.
- Launcher mask and scaling checks on actual Android launchers.
- Main screen overflow/readability checks on target phone sizes.
- Overlay contrast and tap/drag regression checks over the game.
- System contrast and font scaling checks.
