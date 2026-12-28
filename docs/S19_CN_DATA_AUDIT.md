# S19 金铲铲国服数据核验台账

核验基准日期：2026-12-28  
目标产品：金铲铲之战国服（`jcc_cn`）  
目标赛季/补丁：S19 / 19.2d  
地区/语言：CN / zh_CN

> 本台账区分“公告可证实”“第三方页面声称”“客户端待实测”和“尚无可靠证据”。网页出现一个数值，不等于该数值已经获得金铲铲国服官方确认。未核实字段不得进入运行时卡池或策略数据包。

## 来源登记

| 来源 | 目前能支持的事实 | 不能据此确认的内容 | 用途 |
|---|---|---|---|
| 金铲铲国服 19.2d 官方更新公告（2026-12-24）：https://weibo.com/ttarticle/p/show?id=2309405379363272523837 | 国服补丁号、生效日期、公告列出的弈子/羁绊/装备调整 | 完整弈子数据库、公共卡池复制数、完整商店概率 | 当前补丁变更基准 |
| 金铲铲 TapTap 19.2d 公告：https://www.taptap.cn/moment/885107342218104714?group_id=213275 | 可交叉核对官方发布的补丁说明 | 未列出的系统底层参数 | 官方公告镜像/交叉核对 |
| 金铲铲赛季图鉴统计页：https://jcc.aitft.com/jcc/database | 第三方收录的 S19 弈子、费用、羁绊和解锁信息；页面标注资料更新时间 | 不等同官方客户端数据；需要抽样对照游戏内图鉴 | 建立待核验清单 |
| 金铲铲概率页：https://jcc.aitft.com/jcc/rate | 页面明确说明弈子/卡池种类按金铲铲图鉴统计 | 页面明确说明商店概率和各弈子张数参考云顶 S19 19.2，7费张数为估算，跨服规则未核实 | 仅作为对照线索，禁止直接导入金铲铲预测 |
| S19 解锁弈子说明（第三方）：https://mydown.yesky.com/news/389044.html | 提供 94 枚弈子、32 枚解锁弈子及任务描述的待核对清单 | 不能替代客户端逐条任务验证，也不能单独证明所有任务在当前热修复后仍一致 | 建立解锁任务核验清单 |
| 云顶 S19 概率表：https://www.littlebuddybot.com/zh/shop-odds/ | 云顶 S19 19.2b 自身的商店概率和卡池数据 | 不能证明金铲铲国服采用相同概率/卡池 | 差异对照专用，不得作为 JCC 数据源 |

## 当前核验结论

### 已有可追溯证据

- 金铲铲国服当前公告基准为 19.2d，官方公告列出了该补丁的英雄、羁绊和装备调整。
- 第三方金铲铲赛季资料页收录 S19 共 94 项弈子资料；需要与游戏内图鉴抽样核对后才能作为高置信度数据。
- 第三方资料称 S19 有 32 枚需解锁弈子；该数量及每一项解锁条件仍需客户端逐项复核。

### 明确禁止直接采纳

- AITFT 概率页所列的商店概率与每种弈子张数，因为该页明确标注参考云顶 S19 19.2。
- AITFT 概率页中 7 费弈子张数，因为该页明确标注为估算。
- Little Buddy Bot 的云顶 S19 19.2b 概率/卡池表，除非将来获得独立的金铲铲国服证据并逐项验证；当前仅可用于差异检查。

### 尚未核实、必须保持未知

| 数据项 | 当前状态 | 进入运行时的准入条件 |
|---|---|---|
| 每个费用的初始弈子复制数 | 未核实 | 金铲铲客户端/官方明确资料，或可复现的多局实测与独立交叉验证 |
| 各等级商店费用概率 | 未核实 | 金铲铲客户端当前等级概率显示及多等级记录 |
| 32 枚解锁弈子的完整名单与任务 | 第三方清单待复核 | 与当前客户端图鉴/局内任务逐项一致 |
| 解锁前后进入公共卡池的时点与数量规则 | 未核实 | 客户端实测：任务完成、刷新前后商店行为及重复样本 |
| 七费弈子卡池数量及特殊商店规则 | 未核实 | 金铲铲国服独立证据；禁止使用第三方估算 |
| 弈子技能/属性的完整 19.2d 数据 | 部分公告调整已知，完整表未核实 | 当前客户端图鉴/技能说明与官方补丁记录逐项比对 |
| 装备与强化符文完整效果 | 未核实完整目录 | 当前客户端描述、官方改动记录和效果验证 |

## 实测记录格式

每次实测至少记录：

- 产品、服务器、赛季、补丁、客户端版本；
- 弈子名称/稳定 ID/费用；
- 玩家等级、当前阶段、商店五格；
- 解锁任务状态及完成前后时间；
- 观察到的商店结果与重复次数；
- 采集方式、样本局数、异常情况；
- 原始证据位置与复核人。

单局观察只能作为样本，不足以推断完整概率。涉及卡池复制数时，必须结合已知玩家持有量、升星折算、出售/返池机制和未观察玩家的不确定性。

## 运行时准入规则

1. 数据必须带 `productId=jcc_cn`、`region=CN`、`setId=19`、`gamePatch=19.2d`、`locale=zh_CN` 和来源记录。
2. 每个字段独立保存证据等级：`official`、`client_verified`、`multi_game_observed`、`third_party_unverified`、`unknown`。
3. `third_party_unverified` 和 `unknown` 不得参与精确概率计算或生成确定性操作指令。
4. 补丁变化后旧数据失效，必须重新核验；不得静默回退。
5. 对局观察不完整时只报告确认持有量/可能范围，不输出伪精确概率。



## 2026-12-28 补充检索记录

### S19 弈子目录与费用分布（仍属第三方待核验）

- AITFT 金铲铲专属赛季资料页标注“棱彩音乐盛典 / 19.2d / 资料更新于 2026-12-25”，列出 94 项弈子，并提供弈子、羁绊、装备、强化符文、赛季机制及弈子解锁等入口。该页可作为当前国服目录抓取入口；抓取到的名称/费用/羁绊仍需客户端抽样复核。
- 3DM、多特、数字提纲等第三方页面对费用档位数量给出一致分布：1费15、2费18、3费16、4费22、5费19、7费4，合计94。该数字表示弈子种类数，不是每个弈子的公共卡池复制品数量，不能填入 PoolProfile 的每卡初始张数。
- 费用名单仍有来源冲突：18183页面给出的五费名单数量为18，与AITFT 94项目录及多处“5费19”统计不一致；因此不可仅凭单一名单生成正式数据包。需按AITFT 94项列表与国服客户端图鉴逐项核对，尤其是五费名单和特殊费用。
- AITFT 的概率页（https://jcc.aitft.com/jcc/rate）再次明确写明：弈子/卡池种类按金铲铲图鉴统计，但商店概率与每种弈子张数参考云顶 S19 19.2，7费张数为估算。该页面不能用于金铲铲国服精确卡池预测。

### 解锁机制与任务清单

- 国服19.1公告（2026-12-03）明确：S19共94个弈子，其中32个需要完成游戏内任务解锁；达成任务后在下一次商店刷新时看到解锁弈子。这是机制层面的官方证据。
- 第三方任务清单可用于建立待核对目录，但细节有冲突。例如莫德凯撒任务，有页面描述为不同五杀乐队弈子累计10星级，也有页面写9星级；类似任务阈值不得直接写入运行时解锁逻辑。
- 必须把“弈子未解锁”与“已解锁但当前公共池数量未知”分开建模。完成任务触发下一次刷新之前，不能把未解锁弈子当作普通可抽取棋子；任务完成后的商店可见性规则需要在游戏内复核。

### 强化符文与实战统计

- dataj 的19.2d强化符文统计页显示样本为94,121局，提供符文名称、出现阶段、出场率、平均排名、前四率和登顶率；页面示例包括“四喜临门”“便携锻炉”“扩展包++”“大百宝袋”“获得28金币”“光明圣物”等。统计可用于策略评估，不等于符文描述/数值数据库。
- dataj 的19.2d英雄统计与装备统计页面同样显示94,121局样本，可作为高分段阵容、英雄出场率、平均排名、三星率、装备适配的经验数据来源。样本统计不能替代官方技能数值，也不能推断公共卡池复制数。
- AITFT赛季资料页存在强化符文入口，但本轮公开搜索尚未提取完整符文名称、描述、数值与互斥规则。因此运行时 AugmentCatalog 资产仍不可标记为完整。

### 当前工程状态（本轮检查）

- app/src/main/assets/s19_augments_zh_cn.json 仍未出现在实验分支文件树中；目前符文目录加载器会安全拒绝空/缺失目录，不会凭空识别或评分符文。
- 当前实验分支最新数据台账提交 bce64bcd77881c1d5ed3cb391ee7284c8d2c60f1 的 GitHub Actions Android APK Build 已完成，build job 结论为 success，并产出 ChessCoach-debug artifact（ID 18024424012）。这仅证明该提交可构建，不代表国服数据目录已完整，也不代表实机识别链路已验证。
- 仍未获得可靠的国服每费商店概率、每个弈子的初始复制数，以及全部32个解锁任务的无冲突完整清单。上述数据继续保持 unknown / third_party_unverified，不得参与精确预测。


## 2026-12-28 弈子 OCR 目录资产落地

- 新增 `app/src/main/assets/s19_champions_zh_cn.json`，包含 AITFT 金铲铲 S19 19.2d 资料页列出的 94 项弈子名称与费用分布：1费15、2费18、3费16、4费22、5费19、7费4。
- 该文件的 `id` 是应用内部稳定标识（`jcc_s19_<cost>_<index>`），**不是游戏客户端/官方弈子ID**。`source` 明确标记 `third_party_unverified`。它目前只可作为后续 OCR 名称映射的候选字典，不能用于证明技能数值、卡池复制数、商店概率或解锁条件。
- 费用档位名单与 AITFT 金铲铲资料页的 94 项清单一致；仍有第三方名单冲突（例如18183五费18名）。因此该资产不是“官方核验版”，后续需继续与国服图鉴、19.2d官方公告逐项对照。
- 当前 `CaptureService` 尚未调用 `ChampionCatalogLoader` / `ShopChampionParser`；原因是 `ShopChampionParser` 要求输入已校准的商店局部裁剪图，而当前采集链尚未建立可靠的五格商店ROI。不能把整屏OCR文本直接喂给它，否则可能把棋盘、备战席和装备文字误认成商店。
- 因此本次只落地候选词典，尚未宣称商店五格已接入或可实时识别。下一步先实现适配手机实际宽高比的商店ROI定位与诊断，再接入解析器，并以实机日志确认五格坐标与置信度。

## 2026-12-28 mobile shop-layout calibration note

- Public mobile screenshots and help pages show that shop placement is not a safe universal fixed ROI: some mobile layouts place shop cards along the lower edge, while other descriptions/screens show alternative placements and tablet/emulator layouts. Do not hardcode a top-only or bottom-only shop rectangle.
- The capture pipeline now records S19 champion-name candidates with normalized screen coordinates. A new diagnostic helper can propose a five-card horizontal row when five distinct champion labels have broad horizontal coverage and approximately regular spacing.
- These row hypotheses are explicitly diagnostic-only. They can still be confused with board/bench/opponent labels; they must not be passed to ShopChampionParser as a confirmed shop crop or used for purchase advice until independently validated.
- Next validation target: observe stable row coordinates across several frames/stages and screen aspect ratios, then define an adaptive shop ROI and verify all five slot centers against real captured frames. Keep refusing exact shop actions when this evidence is absent.


## 2026-12-28 follow-up: 19.2d patch and augment evidence

- 19.2d official-patch mirror (17173, dated 2026-12-23; update effective 2026-12-24): https://news.17173.com/content/12232026/234523405.shtml . It lists current CN changes including Annie shield 325/375/525→300/350/475, Jax damage 200/300/480→190/285/450, Illaoi healing 300/350/550→285/335/520, Seraphine damage and note damage reductions, Ashe arrow damage reduction, Mordekaiser damage reduction, Ezreal and Syndra damage increases, Jhin changes, Guardian and Synthesizer Wave changes, and Opportunist's Blade gold-drop probability 6%→5%. Treat this as patch-change evidence; it does not provide the complete unit/augment database.
- dataj 19.2d augment statistics: https://www.dataj.cc/hex . Search snapshot reports 94,121 games and fields for augment name, selection stage, pick rate, average placement, top-four rate and win rate. This is a performance-statistics source, not a full mechanics catalogue; it must not be used to invent augment descriptions or numeric effects.
- AITFT 19.2d data snapshot: https://www.aitft.com/jcc/data . Search snapshot reports 65,689 aggregated samples and a 2026-12-27 03:13 Beijing-time update, while also warning that 19.2d statistics were pending and table snapshots may differ. Record sample size and timestamp per dataset; do not mix snapshots or infer causality from pick/placement stats.
- AITFT probability page: https://jcc.aitft.com/jcc/rate . It explicitly says shop odds and copies per unit reference TFT S19 19.2 and 7-cost copies are estimated. These values remain excluded from JCC exact pool prediction.
- The current augment catalog is still missing. The 19.1 patch notes contain specific augment changes (for example True Damage prism tour, Ion Spark, K/DA+, and other set-specific effects), but those 19.1 details are not a substitute for a complete 19.2d CN augment catalog. Runtime augment recognition/scoring remains disabled unless a version-pinned JCC CN catalog is present and validated.

## OCR diagnostics refinement (not a shop confirmation)

- Champion-name OCR candidates now also retain normalized text-box width and height, in addition to center coordinates and OCR confidence. Capture logs record these dimensions so future analysis can compare text geometry across top/bottom candidate bands and aspect ratios.
- This is diagnostic metadata only. It does not prove a five-label row is the shop, and does not enable shop purchase recommendations. Shop crop boundaries remain uncalibrated on actual device frames.
