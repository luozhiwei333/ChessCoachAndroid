Third-party notices

1. jcc-replay-analyst
   Repository: https://github.com/HuanNan520/jcc-replay-analyst
   Copyright (c) 2026 Xu Yunpeng (HuanNan)
   License: MIT
   The ROI difference-hash monitoring approach in FrameChangeMonitor.kt is adapted
   for Android MediaProjection frames. The Kotlin implementation in this repository
   is modified for direct sampling of RGBA Image planes.

   MIT License

   Permission is hereby granted, free of charge, to any person obtaining a copy
   of this software and associated documentation files (the "Software"), to deal
   in the Software without restriction, including without limitation the rights
   to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
   copies of the Software, and to permit persons to whom the Software is
   furnished to do so, subject to the following conditions:

   The above copyright notice and this permission notice shall be included in all
   copies or substantial portions of the Software.

   THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
   IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
   FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.


2. MiniSkydive
   Repository: https://github.com/MiG-NJU/MiniSkydive
   License: Apache-2.0
   The bounded match-history design in GameSessionMemory.kt is adapted from
   the rolling history/compaction pattern in MiniSkydive's ConversationMemory.kt.
   The game-specific Kotlin implementation is independently adapted to store
   structured Teamfight Tactics observations only; no screen-control, touch
   injection, or autonomous action-execution code is included.
   Modified file: app/src/main/java/com/chesscoach/GameSessionMemory.kt
   The complete Apache License 2.0 text is included at
   licenses/MINISKYDIVE_APACHE_2.0.txt.


3. PaddleOCR Android SDK
   Repository: https://github.com/PaddlePaddle/PaddleOCR
   Source revision: 5cf92330404ea5860077b488557bdce2268e980e
   Path: deploy/ppocr-android/ppocr-sdk
   Copyright (c) 2026 PaddlePaddle Authors
   License: Apache License 2.0
   The Android OCR inference SDK source files under app/src/main/java/com/paddle/ocr/
   are vendored from the official PaddleOCR Android SDK. They are kept in the
   original package structure with upstream copyright/license headers.
   The complete Apache License 2.0 text is included at
   licenses/PADDLEOCR_APACHE_2.0.txt.

4. PP-OCRv6 small ONNX models
   Detection model:
   https://huggingface.co/PaddlePaddle/PP-OCRv6_small_det_onnx
   Pinned revision: 28fe5895c24fd108c19eb3e8479f4ab385fbfc62
   SHA-256: d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e

   Recognition model:
   https://huggingface.co/PaddlePaddle/PP-OCRv6_small_rec_onnx
   Pinned revision: b8f84f0b80c529de40b4fbb3544b84fa7233a513
   SHA-256: 5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634

   License: Apache License 2.0 (upstream PaddlePaddle model cards).
   The pinned model files and recognition inference.yml are downloaded by
   scripts/download_ppocrv6_models.sh and verified by SHA-256 before APK build.
   Model files are packaged in the APK assets; they are not checked into Git.


5. jcc_s18 board-unit vision algorithm
   Repository: https://github.com/zhansan379/jcc_s18
   Copyright (c) 2026 zhansan379
   License: MIT
   The green-health-bar segmentation, dark-frame validation, player-health-bar
   rejection, calibrated star-marker color classification, and dark-framed
   equipment-square localization approach in BoardUnitVision.kt are adapted
   and rewritten in Kotlin for Android MediaProjection ARGB frames. The
   adaptation scales thresholds by frame height and reports UNKNOWN rather than
   assuming board/bench or star level on uncalibrated wide mobile layouts.
   The proportional body crop (health bar above the unit, body below) and
   portrait descriptor pipeline from core/hero_names.py are also adapted:
   grayscale, Lanczos resize to 16x16, Gaussian blur (sigma 1.4), then
   zero-mean/unit-variance normalization. The upstream 0.94 similarity cutoff
   is only a starting point; it has not been calibrated against JCC CN S19
   match frames.
   Equipment boxes are candidates only. The three-feature equipment-icon
   matcher (grayscale NCC + HSV histogram similarity + 3×3 cell similarity)
   from the same MIT source is also ported in EquipmentIconMatcher.kt; it
   accepts caller-supplied templates, but no S18 or unverified item artwork is
   bundled. Equipment and champion portrait matchers accept caller-supplied
   templates only; no S18/S19 champion artwork is bundled.
   Modified files:
   - app/src/main/java/com/chesscoach/BoardUnitVision.kt
   - app/src/main/java/com/chesscoach/EquipmentIconMatcher.kt
   - app/src/main/java/com/chesscoach/ChampionPortraitMatcher.kt
   - app/src/main/java/com/chesscoach/BoardVisionAnalyzer.kt
   - app/src/main/java/com/chesscoach/EconomyPlanner.kt
   EconomyPlanner.kt ports the generic stage/health/gold candidate-action rules
   from core/economy.py. Its timing and thresholds remain configurable defaults;
   they are not treated as current S19 balance facts.

   MIT License

   Permission is hereby granted, free of charge, to any person obtaining a copy
   of this software and associated documentation files (the "Software"), to deal
   in the Software without restriction, including without limitation the rights
   to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
   copies of the Software, and to permit persons to whom the Software is
   furnished to do so, subject to the following conditions:

   The above copyright notice and this permission notice shall be included in
   all copies or substantial portions of the Software.

   THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
   IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
   FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.


6. Shared champion-pool estimator provenance
   The remaining-copy / pool-estimation feature is an independent Kotlin
   implementation based on publicly described functionality of the XF JCC
   tracker (public release notes mention pool-full display and opponent
   card-tracking features). No XF proprietary binary or source code was copied.
   Public source: https://t.me/s/xfnhnb666?before=2741

   JinChanChanTool reference: https://github.com/XJYdemons/JinChanChanTool
   Its current LICENSE file is GNU GPL v3.0 (despite an MIT badge in README).
   Its season-aware hero data organization and game-specific card recognition
   architecture were inspected for reference only; no source code from this
   repository is copied into this project. Any future direct code reuse must
   comply with GPL-3.0 obligations and be evaluated before integration.
   New independent implementation:
   - app/src/main/java/com/chesscoach/SharedPoolTracker.kt


7. Public S19 reference data (not code)
   AITFT 金铲铲赛季资料与概率表:
   https://jcc.aitft.com/jcc/database
   https://jcc.aitft.com/jcc/rate
   These pages are used as research references for the S19 / 19.2d champion
   catalog, champion-to-trait memberships, trait breakpoints, unlock mechanics,
   and shop-pool concepts. The champion roster and costs were independently
   cross-checked against the public JCC S19 catalog at:
   https://github.com/xtaps/jcc-s19-lineup (site/data.json, snapshot 2026-12-28).
   That repository has no declared open-source license; no source code or
   packaged assets from it are copied. The cross-check was limited to factual
   roster/cost/trait membership consistency, and source provenance remains
   third_party_unverified until confirmed against the CN client.
   The probability page explicitly states that shop odds and per-champion copy
   counts refer to TFT S19 19.2, and that 7-cost copy counts are estimates;
   cross-region rules are marked as unverified. Those values are NOT treated
   as verified China-server constants in this project. No AITFT source code or
   data files are copied into this repository.
   New structured data:
   - app/src/main/assets/s19_champions_zh_cn.json
   - app/src/main/assets/s19_traits_zh_cn.json
   New loaders/evaluator:
   - app/src/main/java/com/chesscoach/TraitCatalog.kt
   - app/src/main/java/com/chesscoach/BoardSynergyEvaluator.kt


8. jcc_s18 augment-icon matching algorithm
   Repository: https://github.com/zhansan379/jcc_s18
   Copyright (c) 2026 zhansan379
   License: MIT
   The color-mask extraction, bounding-box scale normalization, translated IoU
   ranking, and best-score/runner-up-gap rejection approach from
   core/augments.py is ported into AugmentIconMatcher.kt. This is an algorithmic
   Kotlin adaptation; no S18 augment images, icon templates, or season data are
   copied. S19 CN templates must be independently sourced and patch-pinned.
   Modified/new files:
   - app/src/main/java/com/chesscoach/AugmentIconMatcher.kt
   - app/src/test/java/com/chesscoach/AugmentIconMatcherTest.kt

   The MIT License text reproduced in section 5 applies; the original notice
   and disclaimer are retained above.

4. **S19 JCC augment icon staging fetcher**
   - Upstream reference: `zhansan379/jcc_s18/tools/fetch_dataj_hex.py`
   - Repository: https://github.com/zhansan379/jcc_s18
   - License: MIT (see upstream LICENSE).
   - Adaptation: `tools/fetch_s19_jcc_augment_icons.py` changes the requested dataj set to 19, adds response validation, image-signature checks and SHA-256 manifests, and writes only to a staging directory.
   - No upstream S18 icon files are copied. Downloaded candidate artwork is marked third-party/unverified and redistribution is disabled; it is not automatically packaged into the Android app.

2. Sunflower
   Repository: https://github.com/Carey8175/Sunflower
   Copyright (c) 2024 Wang Wenjie
   License: MIT
   The agent domain contracts in app/src/main/java/com/chesscoach/automation/agent/AgentContracts.kt are newly written adaptations of Sunflower's concepts (GameState, BasicGameInfo, Chess, and action separation); no upstream Python implementation is copied verbatim. Old fixed coordinates and ADB transport are intentionally excluded.
   The MIT license requires the copyright and permission notice to be included in substantial copies. See the upstream LICENSE file for the complete text.