# S19 CN reference-source audit — 2026-12-28

## Scope

This audit is limited to **金铲铲之战国服 S19**. PC TFT data and the S19_云顶 directory are not accepted as direct sources for JCC CN runtime data.

## Cross-check: JinChanChanTool

Repository: https://github.com/XJYdemons/JinChanChanTool

- Release v7.8.0 is dated 2026-12-10 and its release notes explicitly add separate `S19_金铲铲` and `S19_云顶` seasons.
- The repository contains separate directories `Resources/HeroDatas/S19_金铲铲` and `Resources/HeroDatas/S19_云顶`; only the former was inspected for this audit.
- The JCC directory has a `HeroData.json` roster of 93 entries and 93 square PNG hero portraits. The sampled portrait `艾希.png` is 96x96.
- The 93-entry roster agrees with the app's 94-entry JCC candidate roster on shared champion names and costs, except that the external file represents Akali as one row. Its single Akali row lists K/DA, 真实伤害 and 说唱女王 together.
- Current 19.2d JCC season reference lists 94 units and treats `阿卡丽（K/DA）` and `阿卡丽（真实伤害）` as two separate 5-cost units. This explains the one-entry discrepancy: the external tool's data collapses the two unlockable Akali variants into one row. The app keeps the two distinct unit IDs.
- The current roster is therefore cross-checked against the 94-unit 19.2d JCC page, not replaced by the 93-row external list.

## What can and cannot be reused

The external tool's `CardService.cs` captures five independently configured rectangles and crops them before OCR. This is a useful confirmation that per-slot OCR is a practical design, but it is **manual rectangle calibration**, not automatic detection of the live mobile shop panel. It cannot solve this project's dynamic-resolution and unknown-layout problem by itself.

The external project root LICENSE is GPL-3.0. Reusing its code in this Android app would introduce GPL-3.0 compliance obligations for the combined derivative work when conveyed, including source availability and notices. The hero PNG assets have no separately verified rights statement; they may also be game-derived art. Therefore this audit does not copy its code or images into this project.

The 93 PNGs are 96x96 portraits, not proven crops from the actual S19 CN shop cards or board units. Their visual match to live in-game pixels has not been established. They are not accepted as champion-recognition templates.

## Data-version boundary

The v7.8.0 release predates the JCC CN 19.2d update that became effective 2026-12-24. Its S19 roster is useful as a cross-check of names, costs and the JCC-vs-TFT directory separation, but it is not an authoritative 19.2d balance database. The app's 19.2d balance override asset continues to use the official JCC 19.2d announcement as its source.

## References

- JinChanChanTool v7.8.0 release notes: https://github.com/XJYdemons/JinChanChanTool/releases
- JinChanChanTool JCC S19 hero roster: https://github.com/XJYdemons/JinChanChanTool/blob/main/SourceCode/JinChanChanTool/Resources/HeroDatas/S19_%E9%87%91%E9%93%B2%E9%93%B2/HeroData.json
- JinChanChanTool CardService: https://github.com/XJYdemons/JinChanChanTool/blob/main/SourceCode/JinChanChanTool/Services/CardService.cs
- JCC CN S19 19.2d season reference (94 units): https://jcc.aitft.com/jcc/database
- Official JCC CN 19.2d patch notes: https://weibo.com/ttarticle/p/show?id=2309405379363272523837
