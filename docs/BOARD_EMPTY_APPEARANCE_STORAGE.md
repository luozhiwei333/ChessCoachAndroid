# Board empty-appearance profile persistence

The 37-cell empty-appearance profile is serialized as schema version 1 JSON. The ordinary codec decode path always returns an untrusted profile. Only the Android Keystore-backed secure store may call the authenticated decoder, and only after verifying an HMAC-SHA256 over the exact stored UTF-8 JSON.

The secure store binds the profile to the authenticated geometry calibration ID, game build, frame dimensions/aspect ratio, and the full set of 28 board plus 9 bench references. It fails closed on missing keys, malformed MACs, modified JSON, geometry/build mismatch, or invalid descriptors. The cache key includes frame dimensions, build, and geometry calibration ID so a profile cannot be reused across a changed capture configuration.

This is production persistence code with JVM codec tests. It is not yet connected to a user-facing calibration workflow or CaptureService, and its Android Keystore behavior has not yet been verified on the target handset.
