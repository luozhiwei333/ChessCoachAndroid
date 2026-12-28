# S19 国服图标与游戏资源来源审计

审计日期：2026-12-28  
目标版本：金铲铲之战国服 S19「棱彩音乐盛典」19.2d  
产品隔离：仅接受 `productId=jcc_cn`、`region=CN`、`locale=zh_CN` 的资源；TFT 国服/外服数据不能自动视为金铲铲国服数据。

## 结论

网上确实存在当前赛季的装备、强化符文图鉴和图标入口，不应因为仓库里没有资产就停止寻找。但本次检索尚未取得一套可验证授权、可批量下载、与 19.2d 金铲铲国服客户端逐项一致的原始 PNG/WebP 文件包。当前先建立来源分级，避免把 TFT 资产、旧赛季素材或第三方页面的统计资料误当成当前国服客户端资源。

## 来源分级

### A. 官方来源

- 金铲铲官网：`https://jcc.qq.com/`。可核验官方公告、版本信息和客户端下载入口；当前公开页面未提供可直接枚举的 S19 装备/强化符文图标目录。
- 官方 19.2d 公告：2026-12-24 生效，含投机者之刃等装备调整。可用于版本核验，不是图标文件清单。
- 官方 19.1 公告提到客户端资源管理器，具有资源下载/清理功能；这是进一步检查官方客户端资源包的线索，但不能据此声称资源文件已经公开可抓取。

### B. 当前赛季金铲铲第三方资料（候选源）

- AITFT S19 资料页：`https://jcc.aitft.com/jcc/database`，检索页面标注 19.2d、资料更新于 2026-12-25，并提供装备、强化符文分类。
- AITFT 阵容模拟器：`https://jcc.aitft.com/jcc/builder`，页面能列出大量装备名称并提供装备/符文选择入口。动态内容的图片URL/API需要进一步追查，当前公开文本检索不能直接还原完整图像文件清单。
- 金铲铲之战助手：`https://jinchanchan.fun/hero/equip/v/19_19.19.1_S20`，有棱彩音乐盛典装备图鉴页面；其“关于我们”明确声明是第三方站点、与腾讯/Riot无官方隶属，素材版权归原作者/发行商。站点自述数据来自腾讯官方接口，但这仍是站点自述，需对字段、图标URL和版本逐项验证。
- dataj.cc 当前19.2d统计可用于实战强度数据，不能代替图标原始资源和机制描述。

### C. 可复用的旧赛季开源资源（仅算法/格式参考）

- `zhansan379/jcc_s18` 是 MIT 项目，文档明确列出 S18 的 139 个装备图标、256 个强化符文图标及图标目录格式；这些是 S18 资源，不能当成 S19 资产直接导入。
- `XJYdemons/JinChanChanTool` 当前公开仓库目录显示金铲铲资源位于 `S16.5_金铲铲`，含装备图片与装备 JSON；仓库许可证为 GPL-3.0。它不是 S19 资源，若复用其代码还需遵守 GPL-3.0；本项目目前没有复制其 S16.5 图片。
- CommunityDragon / Riot Data Dragon 提供的是 Riot TFT 客户端资源。Riot 官方文档说明 Set 19 的 TFT items/augments 可从 Data Dragon 读取，但这不是金铲铲国服客户端的等价性证明，严禁把这些资源标成 JCC CN 19.2d。

## 当前工程接入要求

1. 先追查 AITFT / jinchanchan.fun 页面背后的静态资源URL、JSON接口和版本字段；只把可明确标注为金铲铲 S19、19.2d 的资源纳入候选集。
2. 对每个候选资源记录：资源ID、中文名称、原始URL、来源站点、页面版本、采集日期、文件SHA-256、许可/权利说明、是否经国服客户端核验。
3. 若来源没有明确授权再分发，不把第三方/游戏美术资源打包进 APK；优先研究官方客户端本地资源读取或用户设备内的本地模板生成路径。
4. 任何来自 TFT Data Dragon、CommunityDragon 的候选图标都标记为 `tft_candidate_only`，不得通过 JCC CN 资源加载器。
5. 装备图标和强化符文图标必须分别建目录与清单；名字相同不代表ID、图像、描述或效果相同。
6. 保持 fail-closed：没有完整版本身份、模板哈希或候选排名不够明确时，只记录候选框，不向策略层输出装备/符文识别结论。

## 下一步

- 继续追踪 AITFT / jinchanchan.fun 动态页面资源请求与JSON字段。
- 研究官方 PC 客户端安装包/资源管理器是否有可合法读取的资源包格式；不下载未知来源的大型安装包，不绕过登录或访问控制。
- 将候选图标导入离线对照工具，检查与金铲铲 19.2d 客户端实际UI的差异，再决定是否打包。


## 2026-12-28 follow-up: discoverable current-patch catalogue entries and loader implementation

Additional public evidence:

- The AITFT JCC builder's live indexed text is labelled S20 · 19.2d and exposes a full equipment-name selector (ordinary items, Radiant, artifacts, support items, emblems and special items), plus a separate augment selector. This is evidence that the page has current-patch catalogue data, but not proof that every displayed icon/description is the JCC client asset or that the page's S20 label maps unambiguously to internal setId 19. The product identity must still be confirmed item-by-item.
- The AITFT JCC database page is indexed as 棱彩音乐盛典 · 19.2d, updated 2026-12-25, with dedicated 装备 and 强化符文 tabs. The live page's static HTML says “载入赛季资料…”, so search-index content can reveal the page's rendered catalogue while ordinary HTML retrieval does not expose its dynamic image URLs.
- The official 19.2d patch notice includes an official image next to the 投机者之刃 change (article image link 15). It proves that official patch articles expose at least some current-patch item artwork, but it is not a complete item/augment icon pack.
- The 19.2d official patch notice confirms 投机者之刃 gold-drop probability changed from 6% to 5%; any item-effect text/strategy data must be pinned to 19.2d rather than copied from 19.1.

Engineering changes:

- Added `VisualAssetCatalog.kt`: a strict loader for `s19_visual_assets_zh_cn.json`, pinned to JCC CN / set 19 / patch 19.2d / zh_CN.
- Each future image entry must carry a stable ID, Chinese name, kind (equipment/augment), safe asset path, source URL, rights note, and SHA-256.
- The loader rejects TFT product IDs, stale patches, duplicate IDs/paths, unsafe paths, missing provenance, invalid hashes, and corrupt images.
- It only exposes templates for entries explicitly marked `redistributionAllowed=true`; a visible third-party image is not enough to authorize packaging it in the APK.
- It can construct templates for the already-ported `EquipmentIconMatcher` and `AugmentIconMatcher`, but the actual S19 CN image manifest and files are not yet present. No fabricated placeholder icon data is included.
- Added unit tests for product/patch rejection, provenance/path checks, redistribution gating and SHA-256.

Remaining gap: the dynamic catalogue's actual image URL mapping and rights terms have not yet been recovered. Do not claim the complete S19 asset library is downloaded or integrated.

### DataJ current-season augment catalogue extraction candidate

A mature upstream script in `zhansan379/jcc_s18/tools/fetch_dataj_hex.py` documents a dataj API shape:

- `GET https://www.dataj.cc/api/web/gamedata?setId=18`
- `data.hex[]` entries include `id`, `name`, `descText`, `icon`, `level`, `setId`, and `version`.
- Icon URLs are read from the catalogue's `icon` field, not guessed from TFT filenames.

We adapted this proven extraction approach into `tools/fetch_s19_jcc_augment_icons.py`, changing the requested catalogue to `setId=19`, validating the response shape and duplicate IDs, checking actual PNG/JPEG/WebP signatures, and recording SHA-256 plus source version for each downloaded candidate. It writes to `data/s19_visual_staging/` only.

Important limitations:
- The S18 script proves the dataj API pattern for setId=18, not that setId=19 currently returns the correct JCC CN catalogue. The S19 endpoint has not yet been successfully queried from this environment; the script is a controlled retrieval probe, not a claim that 19.2d icons have been downloaded.
- Every staged record is explicitly marked third-party/unverified and `redistributionAllowed=false`; no staging image is packaged into the APK.
- The current script handles augment icon candidates only. It does not yet retrieve equipment artwork. Equipment assets still require an independently verified JCC CN 19.2d source and rights decision.
- Added offline Python unit tests and a CI step for catalog schema parsing, duplicate-ID rejection, and image signature checks.

### Live CI probe result (2026-12-28)

The GitHub Actions runner successfully queried `https://www.dataj.cc/api/web/gamedata?setId=19` using the adapted extractor. It returned **368 candidate augment rows**. The first probe used `--no-images`, so it verified endpoint reachability and the `data.hex` response shape only; it did not download any icon bytes. The per-row `setId` and `version` values are now recorded and checked, and the next CI smoke test downloads a small sample of icon URLs and records their SHA-256 hashes.

This is a major lead, not yet a final game-client asset catalogue:
- DataJ is a third-party source. A successful `setId=19` API response does not alone prove every entry belongs to the exact 19.2d CN game client.
- Per-entry `setId` must be 19; per-entry version values must be inspected. Rows without explicit set/version identity remain candidates only.
- The full 368 icon URLs have not yet been downloaded or image-inspected.
- Candidate art remains non-redistributable in the manifest and is not bundled into the APK.

## 2026-12-28 CI evidence: API icon downloads and version mismatch

A CI run successfully queried DataJ `setId=19` and returned 368 catalogue rows. A 12-entry sample downloaded successfully: all 12 responses passed PNG/JPEG/WebP magic-byte validation and SHA-256 calculation, with 0 failed image downloads. The images were initially retained only in a short-lived Actions sample artifact for smoke testing; subsequent CI runs switched to `--no-retain` and upload only JSON manifests, not image binaries.

Crucial version finding:
- All 12 sampled API rows reported `setId=19`, but their row-level `version` field was `19.19.1`, not the public game patch string `19.2d`.
- Therefore the 368-row API catalogue is **season-19 candidate data**, not automatically a verified 19.2d catalogue. Do not feed it into the app's 19.2d loader until reconciled against the explicit 19.2d DataJ pages and official 19.2d patch notes.
- DataJ's publicly rendered `/hex` and `/equip` pages show S19 and version 19.2d with 94,121 games; the homepage shows S19, v19.2d and data updated 2026-12-27. Web evidence: DataJ homepage, `/hex`, and `/equip` pages. Their server-rendered version text is not consistently present in raw HTML fetched by the CI runner, so the scraper is being hardened to use decoded Next.js Flight metadata and homepage proof rather than silently trusting a page URL.
- A 19.2d stats-page-only augment probe is being tested separately from the season API. The first raw-page-only attempt did not expose the version string in the page payload; the current implementation also checks the homepage's decoded Flight data.
- The DataJ `/equip` page raw response similarly did not expose the expected version marker. A separate equipment scraper now checks both the equipment page and homepage payload. Until it returns rows and image hashes, equipment images remain unavailable.

This separation is intentional: the image-download smoke test proves that the URL and file format work; it does not prove the image belongs to the exact 19.2d game client.

### Exact 19.2d augment stats page extraction verified

The DataJ `/hex` page and its homepage version metadata were successfully parsed together in CI. The page yielded **299 current-page augment statistics rows**. A 12-icon sample was downloaded in memory, each response passed PNG/JPEG/WebP signature validation and SHA-256 calculation, with **12/12 successful and 0 failures**. The CI run used the explicit 19.2d page, not the ambiguous 368-row season API; image binaries were deleted immediately after hashing (`--no-retain`). Only the JSON candidate manifest is retained as a workflow artifact.

The public DataJ page itself identifies S19 / 19.2d / 94,121 games; see the current homepage and `/hex` page. This is a third-party statistical source, not an official Tencent asset pack, so the images remain candidates pending game-client visual comparison and rights review.

### Equipment image source identified: Tencent CDN

The DataJ `/equip` page's Next.js `initialRows` payload uses fields `equipId`, `name`, `picture`, `sampleCount`, `playRate`, `avgPlacement`, `top4Rate`, and `topRate`. The `picture` field points directly to Tencent's public game CDN, for example:
`https://game.gtimg.cn/images/lol/act/jkzlk/gamedata/equip/2248.png` (石像鬼石板甲, DataJ row `equipId=2028`).

CI successfully parsed **139 equipment rows** and downloaded/verified a 12-image sample from those Tencent CDN URLs: **12/12 valid image signatures, 0 failures**. Images were deleted after SHA-256 calculation; only a small JSON manifest is retained. This establishes a practical source for current equipment icon candidates without copying the art into the repository or APK.

The equipment scraper now reads the `picture` field and preserves stable `equipId` values. It also records the public page version proof separately, because the raw page HTML does not always include the rendered S19/19.2d label.

### 2026-12-28 full-catalogue CI verification follow-up

- DataJ /equip: one run downloaded and verified 139/139 Tencent CDN image responses (0 failures). A parallel run saw 137/139 because two requests timed out; the successful 139/139 run confirms transient network failures in that run, not stable missing files.
- DataJ /hex: both runs found 299/299 current-page statistics rows and reconciled all 299 rows to the season API by strict ID+name matching. The full icon pass verified 293/299 image responses; six failed due to TLS handshake/read timeouts. No icon binaries were retained (--no-retain).
- Season API matching rows include API version labels such as 19.19.1, 19.19.4 and 19.19.2. These are not the public patch label 19.2d; API matches may supply candidate descriptions but do not independently prove patch parity.
- Both catalogues remain third_party_unverified_candidate with redistributionAllowed=false, and are not packaged into the APK. Successful CDN fetches establish URL/file integrity only, not client-side identity or redistribution rights.
- The same CI pipeline passed visual-asset fetcher tests, PP-OCRv6 model verification, and Debug APK assembly/upload. This is a build result only; it does not establish live-game OCR accuracy or a completed shop/board/augment decision pipeline.

Audit artifacts: equipment manifest 18027234758 (139/139); augment manifest 18027868135 (six transient timeouts); Debug APK artifact 18029635529. Do not describe the 299-entry augment icon set as fully downloaded, and do not enable runtime use or APK redistribution from these staging manifests.

### 2026-12-28 correction: do not use season API matches as 19.2d proof

A follow-up review found that the previous full-catalogue audit's 299/299 ID+name reconciliation was not sufficient to establish 19.2d description parity: the matched season API rows carried version labels such as 19.19.1, 19.19.2 and 19.19.4. Even exact ID and name matches do not prove that an augment's effect text is unchanged across those builds.

The application-side parser and reconciliation tests now reject API rows unless their explicit row identity is setId=19 and version=19.2d. The current known API sample is not eligible for that match, so its descriptions are excluded rather than silently treated as current-patch data.

The S19 asset audit workflow was corrected accordingly:
- Probe and download candidate augment icons from the explicit 19.2d /hex stats page only.
- Verify that all returned rows are tagged in the manifest as set 19 / patch 19.2d.
- Download images only in memory, validate PNG/JPEG/WebP signatures, and retain SHA-256 manifests only.
- Do not require the mismatched season API to reconcile every row.
- Keep all third-party assets marked non-redistributable and outside the APK.
- Run this audit automatically on relevant extractor/workflow changes in the S19 development branch.

The earlier 299/299 API reconciliation figure is historical evidence of name/ID correspondence only. It must not be used as proof that the API descriptions are correct for 19.2d.

### 2026-12-29 repository re-audit: S19 JCC portrait lead found, not yet admitted

A fresh recursive tree inspection of `XJYdemons/JinChanChanTool` on its current `main` branch found a previously missed directory:

- `SourceCode/JinChanChanTool/Resources/HeroDatas/S19_金铲铲/images/` contains a broad S19 JCC-named champion image set.
- The same season directory contains `HeroData.json` and a separate `EquipmentImages/` folder. This is a stronger season/product lead than the earlier S16.5-only inspection.
- The repository declares GPL-3.0. That license applies to the repository's covered code, but does not by itself establish that bundled game artwork is independently licensed for redistribution. No separate asset license or rights grant was found in this inspection.
- The images are not confirmed to be the exact 19.2d in-match 3D board renders. They appear as champion reference portraits; the current Android board matcher crops 3D board-unit bodies, so using these images directly as board identity templates would be a domain mismatch. They may be worth evaluating for shop-card or other 2D UI regions after visual comparison.

Decision:
- Do not copy these image files into the app or APK at this stage.
- Do not treat the repo's GPL-3.0 code license as a blanket grant for Riot/Tencent game art.
- Keep the source as a research lead. Next validate the image dimensions/content against actual JCC CN S19 shop cards and check whether a separate lawful redistribution permission exists.
- The older statement above that this repository's current public directory only shows S16.5 is superseded by this discovery; the S19_金铲铲 directory is present on the inspected main-branch tree.
