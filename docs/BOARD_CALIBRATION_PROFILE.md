# JCC CN S19 board calibration profile

Schema version: `1`.

The profile stores normalized coordinates measured from actual captured frames. It is deliberately independent of a particular screen resolution, but it is pinned to both the exact game build and frame aspect ratio. A profile must never be populated with guessed/default coordinates.

## Trust boundary

- A profile exported from a calibration session starts with `verifiedOnDevice: false`.
- The app must only mark it verified after an explicit on-device confirmation step and a successful repeat-frame validation.
- `BoardLayoutCalibrationCodec.decode()` strips the verified flag by default. A caller must explicitly opt in with `allowVerifiedProfile = true` only after the profile has passed the app's trusted local confirmation flow.
- Even a verified profile is rejected by `BoardLayoutCalibration.isValidFor()` when the active game build or captured frame aspect ratio differs.
- No profile is bundled in the APK until a real JCC CN S19 device capture has been measured and checked.

## JSON shape

```json
{
  "schemaVersion": 1,
  "calibrationId": "device-profile-id",
  "gameBuild": "exact-jcc-cn-client-build",
  "frameAspectRatio": 2.2222223,
  "detectionToleranceX": 0.04,
  "detectionToleranceY": 0.05,
  "verifiedOnDevice": false,
  "boardAnchors": [
    {
      "detectionCenter": { "x": 0.25, "y": 0.40 },
      "boardPosition": { "x": 0.25, "y": 0.61 }
    }
  ],
  "benchAnchors": [
    {
      "detectionCenter": { "x": 0.75, "y": 0.82 },
      "benchIndex": 4
    }
  ]
}
```

All coordinates are normalized to [0, 1]. `detectionCenter` is the measured center of the detected unit/health-bar geometry; `boardPosition` is the calibrated drop target. Bench indices are 0 through 8. Duplicate detection anchors, duplicate board targets, invalid coordinates, unsupported schema versions, oversized anchor lists and invalid bench indices are rejected.

## Planned calibration workflow

1. Capture several stable preparation-phase frames through the existing MediaProjection pipeline.
2. Record exact client build, frame dimensions and aspect ratio.
3. Let the user mark representative board drop centers and bench centers against the captured frame; derive the corresponding health-bar detection centers from visible units.
4. Validate anchor uniqueness, spacing, normalized bounds and frame-to-frame drift.
5. Export an unverified profile. A separate explicit confirmation action may promote it to verified only after rechecking it against fresh frames.
6. Load it only for the same game build and aspect ratio. Any mismatch disables board-to-agent promotion.

This commit adds the strict serialization boundary and tests only. It does not claim that a UI calibration wizard, a real device profile, or live board recognition is already available.
