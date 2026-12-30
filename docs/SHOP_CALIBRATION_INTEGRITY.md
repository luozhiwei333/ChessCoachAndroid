# Shop calibration integrity

The five-slot calibration is user-marked from a captured JCC CN frame. Its coordinates are actionable only after device-local integrity verification.

- Profile JSON is stored in private `coach_settings` preferences under `shop_region_calibration`; its HMAC-SHA256 is stored under `shop_region_calibration_mac`.
- The HMAC key is generated and retained by Android Keystore under `com.chesscoach.shop_region_calibration.hmac.v1`.
- The MAC covers the exact UTF-8 JSON, binding coordinates, calibration ID, game build, aspect ratio and trust flag.
- Save commits JSON and MAC together. Load verifies the MAC with the existing Keystore key before calling authenticated decode.
- Missing profile/MAC/key, invalidated key, malformed signature, failed MAC or invalid geometry means no trusted calibration. Legacy JSON without a MAC is intentionally rejected and requires the user to repeat five-point calibration.
- The verified profile is cached in-process to avoid Keystore operations on every frame. Saving or clearing through this store refreshes the cache.
- HMAC protects integrity, not confidentiality. The key is installation-local; reinstalling or losing it invalidates the saved profile.
- Runtime still checks active game build and frame aspect ratio. This store covers shop calibration only; board geometry has no authenticated production persistence or live capture integration.
