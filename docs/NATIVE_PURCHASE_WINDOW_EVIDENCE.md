# Native purchase-window weak appearance replay (2027-01-01)

Source: owner-supplied CN S19 recording; extraction run 53036727124, artifact 18359981046, archive SHA-256 097fbbea4f3e8b73872258caacfded5fba4c038f1507e49f51bb12e420931edc. Nine windows, 144 frames at 1600×720, 4 fps. Each frame hash checked against frame-index.json. No raw images or descriptors stored in repository.

## Visual review

| Window | Native sequence | Visible card/debit | Bench evidence and exclusions |
|---|---|---|---|
| t0397 | f5→f9 | Same 5 visible cards and 14→14; earlier coarse cue was ambiguous | Board movement; not a purchase/identity anchor |
| t0558 | f5→f9 | Slot 3 古拉加斯 2; 24→22 | New matching appearance, but phase timer changes and bench bars absent; omit from descriptor test |
| t0598 | f5→f9 | Slot 5 佛耶戈 3; 27→24 | New bench appearance, stable bar (486,574) |
| t0983 | f5→f6, f7→f8 | Slot 5 霞 4; 63→59; then slot 4 加里奥 3; 59→56 | Two separate new bench appearances; (376,566) and (482,554) |
| t0987 | f5→f10/13 | Slot 4 加里奥 3; 54→51 | Multiple copies visibly moving/merge animation; exclude |
| t1207 | f5→f9 | Slot 5 梅尔 4; 15→11 | Several animated/moving units; exclude, do not infer ownership |
| t1310 | f6→f7, f8→f9 | Slot 4 约里克 4; 18→14, then slot 5 永恩 4; 14→10 | Two separate new bench appearances; (486,555), (692,556) |
| t1346 | f5→f9 | Slot 1 伊泽瑞尔 2; 14→12 | New appearance, no reliable bench bars in selected phase; omit |
| t1706 | f5→f9 | Slot 5 芮尔 5; 27→22 | New bench appearance; stable bar (692,556) |

These are weak identity anchors based on a human review of visible cards, debits, disappearance, and appearing units. The material is one match only; it does not prove inventory identity, general recognition accuracy, authorization to execute, or ownership. Some frames include effects.

## Reproducible offline test

Run from repository root:

```sh
python tools/board/replay_native_purchase_labels.py jcc-purchase-identity-windows.zip
```

Six selected appearances (佛耶戈, 霞, 加里奥, 芮尔, 约里克, 永恩), f10 reference per label, f11–14 query. Native x/y anchors manually specified, auto bar detector required at each scale; numerical descriptor mirror, historical .94 similarity and experimental .06 margin. All six refs must be available. Negative set consists of visually distinct appearances (not named); exclude potential identical units. Not a device model evaluation.

| width | located anchors | refs | correct / 24 | wrong | unknown | negative matches |
|---|---:|---:|---:|---:|---:|---:|
| 1600 | 30/30 | 6/6 | 21 | 0 | 3 | 0/12 |
| 1280 | 30/30 | 6/6 | 21 | 0 | 3 | 0/12 |
| 640 | 25/30 | 5/6 | 0 | 0 | 24 | 0/12 |

At 1600/1280 three 永恩 queries fail threshold after effects change; 640 conservatively rejects all because one reference is missing. Same-location short interval queries share visual background and are not independent; Bard/Galio earlier cross-location replay showed substantially poorer transfer. Do not lower thresholds or ship templates based on these results. Improve cross-location coverage and validate on independently labeled frames, plus authorized real-device data. This test has no runtime changes.

## Cross-slot challenge

Run `python3 tools/board/replay_cross_slot.py native.zip more.zip` with artifacts 18359981046 and 18205172072. Both hashes are checked. Six previous references plus Bard. Four weak identities in six cross-slot tracks (24 crops), 31 visually distinct controls and seven motion/board crops. No exported pixels or templates.

The original grayscale rule uses .94 score and .06 margin. The experimental method removes the bar, uses local color differences and luminance gradients, and searches small shifts over a fixed body area. Scores have a different scale. The .50 score and .15 margin were selected during development, not independently calibrated. Both methods abstain for an incomplete gallery.

At 1280 and 1600 the old rule abstained on all 24 cross-slot crops. The experiment accepted 20 correctly by weak labels, abstained on all four Xayah crops and did not accept any of the 31 controls. Only 2/7 motion/board crops accepted correctly, five unknown. At 640 only five of seven references were found. All predictions were withheld. These are correlated samples from one recording. They do not establish Android accuracy, ownership or reliable identity outside these tracks. Keep the live matcher unchanged pending independent footage.
