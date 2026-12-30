# Board empty-appearance profile persistence

The 37-cell empty-appearance profile is serialized as schema version 1 JSON. The ordinary codec decode path always returns an untrusted profile. Only the Android Keystore-backed secure store may call the authenticated decoder, and only after verifying an HMAC-SHA256 over the exact stored UTF-8 JSON.

The secure store binds the profile to the authenticated geometry calibration ID, game build, frame dimensions/aspect ratio, and the full set of 28 board plus 9 bench references. It fails closed on missing keys, malformed MACs, modified JSON, geometry/build mismatch, or invalid descriptors. The cache key includes frame dimensions, build, and geometry calibration ID so a profile cannot be reused across a changed capture configuration.

This is production persistence code with JVM codec tests. It is not yet connected to a user-facing empty-appearance calibration workflow. CaptureService can load a saved profile for diagnostic-only same-frame scans, but no empty-profile acquisition UI currently saves one. Android Keystore behavior has not yet been verified on the target handset.

## Multi-frame empty appearance acquisition

- `BoardCellEmptyAppearanceProfile.fromStableExplicitlyLabeledEmptyFrames` requires explicit operator confirmation plus 3–10 distinct frame IDs, valid SHA-256-shaped content fingerprints (fingerprints may repeat when independent static frames are pixel-identical), monotonic capture timestamps spanning at least 1.2 seconds by default, exact dimensions/build, and a trusted matching geometry profile.
- It computes each cell's 48-value RGB descriptor in every frame, rejects any cell whose per-frame descriptor deviates too far from that cell's temporal mean, and stores the averaged descriptor only after all 37 ROIs pass.
- Input pixel arrays are consumed synchronously and are not retained. This is a tested acquisition primitive, not yet a UI workflow. Real-game empty-state labeling, descriptor scale consistency, and threshold validation remain open.


## Resolution normalization test
- Cell ROIs are normalized coordinates and descriptors are a fixed 4×4 RGB grid, so the stored profile can be sampled from a downscaled capture-history preview while runtime scans use the full MediaProjection frame, provided both retain the same source aspect ratio and crop geometry.
- A synthetic smooth-gradient test now compares 800×400 runtime-like pixels against a nearest-neighbor 320×160 preview and bounds mean descriptor drift to 0.01. This is a scale-invariance unit test, not proof of real-game color stability, device screenshot scaling, or camera/UI composition.
