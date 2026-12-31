# Mobile HUD replay

The scorer compiles the Android pixel reader directly on a desktop JDK (17+).
It does not run MediaProjection, Paddle, ML Kit or the agent. It needs no signing key.
No frames, player names or champion artwork are included in the source tree.

## Label conventions

The 242 JPEGs in GitHub Actions run 52664281571, artifact 18205172072,
are labelled in inclusive one-based ranges in `labels.csv`. The runner checks
the archive SHA-256 and label coverage. Use the unmodified ZIP.

- A number is the value visually legible in that region. XP includes both
  sides of the fraction. Zero is a valid value.
- A dash means no usable counter in that layout, including a covered, faded
  or flashing control, a full-level caption, or a replaced leaderboard.
  Any output for this field is counted as a false read.
- A question mark means ambiguous and is omitted from that field's score.
- Health here refers to digits next to the large yellow ring on the normal
  leaderboard. The avatar and account identity are never matched.
- Complete economy requires all three of gold, level and the whole XP fraction
  on the same frame. Health and stage are separate.

From the repository root run

```sh
mkdir -p /tmp/hud-replay
javac -d /tmp/hud-replay app/src/main/java/com/chesscoach/MobileHud*.java tools/hud/*.java
java -Xmx384m -cp /tmp/hud-replay com.chesscoach.HudReplay /path/to/windows.zip --verbose
```

Use `--model` to print the eleven quantized density vectors from the 16
specified prototype frames. Each class pools digit or separator strokes
across roles and both resolutions. Distances and margins reject bad shapes.
They are not probabilistic confidence. The other 226 frames include adjacent
images from the same windows and are not independent games.

## Wider coverage

The separate HUD workflow checks the original Release SHA-256, decodes one
sample per second at 1280×576 and pipes BGRA directly to the same reader.
It logs only counts and numeric mismatches. A frame with no reading is normal
during transitions. Coverage over all 1,933 samples is not accuracy.

`timeline.csv` was transcribed using the 640×288 visible regions of the dense
contact sheets (run 52556527926, artifact 18160810197) before running the
sweep. Sample at seconds 8, 24, 40, …, 1928, omitting the eight timestamps
inside the ten original windows. All 113 points are from the same match.
Verify questionable labels against the original video before changing them.
The test fails on a wrong number, any emission in a negative region, a partial
decode, or coverage below 85% of readable labels per field or complete economy.

## Targeted PP-OCRv6 check

For the 113 labelled timestamps, the sweep can write small, temporary counter
regions on the runner. The optional directory argument enables this. The
coordinates are shared with Android in MobileHudCrop. The follow-up step uses
the existing model verification script and a desktop ONNX Runtime session.
Only counts are logged. No crop is uploaded. The scorer uses the Android
RGB normalization, height 48, greedy CTC and 0.90 threshold. A joint match
requires a legible purchase-button caption plus every visible economy value.
This separate experiment does not exercise full-screen text detection, stage,
frame freshness or Android device performance.
