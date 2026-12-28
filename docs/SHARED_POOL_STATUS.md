# Shared-pool prediction admission status — JCC CN S19

The pool estimator is a mathematical module, not a live feature. It must not treat PC TFT probabilities or unpinned JCC card-pool counts as current JCC CN facts.

Current guardrails:
- Pool profiles must declare JCC CN product identity, CN region, S19, patch 19.2d, zh_CN locale, source reference, and explicit target verification.
- Shop cost odds carry their own product/region/patch/locale/source provenance and must match the profile identity.
- Missing or unverified odds produce no exact prediction.
- Missing/partial player sightings never become empty boards; exact probability remains disabled until every required player sight is fresh and complete.
- Unpurchased shop offers are not counted as copies removed from the shared pool.

No production S19 CN pool-count/odds profile is currently admitted, and this module is not connected to live vision or the decision engine. AITFT's public JCC table states that its shop probabilities and base rules reference PC TFT S19 19.2, so those values are explicitly excluded from this project's JCC CN exact-probability input.

Next: source a version-pinned JCC CN pool-count table and in-game level odds, then validate them before creating a production profile.
