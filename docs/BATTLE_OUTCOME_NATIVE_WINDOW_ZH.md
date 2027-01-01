# 候选 606 的原画质单轮结算证据补窗（离线）

## 为什么需要补窗

前一轮 `docs/BATTLE_OUTCOME_EVIDENCE_AUDIT_ZH.md` 用现有 113 个密集标签和 242 个原画质半秒标签审计 22 候选战斗，仅候选 606 有严格窗口黄环读数下降（611s：95；648s：86）。这是人工复核线索，**不是输赢标签**。

先核对已存在导出范围：

- 密集 artifact 18160810197 含全场 1 Hz 640×288 活画面，611–648s 已有粗粒度场景信息。因云电脑重置，逐帧结果图标/文字人工复核未完成，不能断言没有结算画面。
- 原画质 artifact 18205172072 的 10:08–10:24 窗含 608–623.5s，每 0.5 秒。候选 606 的原画质 artifact 18391756846 仅有 603、611、612、613、638、643s 六个锚点。624–637s、639–642s、644–648s 等时间没有现成原画质连续覆盖，黄环读数变化是否属于该候选仍未知。
- 18391756846 已含全部 22 窗×2=44 个尾部锚点，之前已核验 ZIP SHA256 `5a29528bc53c9529a1067923405daa57c8a6ee880b1236c348cf3eef7fe3d285`；不重复为它们下载/抽取原片。若该归档过期才用现有 `formation-windows.yml` 再生成。

## 有界补窗

新增独立 GitHub Actions `.github/workflows/battle-outcome-windows.yml`，沿既有 formation workflow 模式，仅实验分支的该 workflow 或抽帧脚本路径变化触发，支持 workflow_dispatch（非默认分支按路径触发）。不会随普通 Android 提交重复运行。

采用用户已提供的同一 Release，输入体积 1,951,853,732 bytes、SHA256 `a8b1bbccc009645feb87d8008ad8e34e2e36fd4c72cf3b48a28a71bb48b3479b` 必须同时吻合。下载设字节、时间、重试上限，job 总上限 20 分钟，只读 contents 权限。脚本仅解码 611–648 秒（含端点，38 个 1 Hz 近似源时间点），沿既有逐秒 seek 并 autorotate 至 JPEG 1600×720，禁止图像缩放，无音频、字幕及附加流。每帧核验尺寸、文件字节数及 SHA256，全部 38 张成功后写 `frame-index.json`，其中结果及身份均 null、人工结算复核待办。只上传 7 天临时 artifact `jcc-candidate-606-outcome-frames`，不把原图或视频提交进仓库。

运行 `python3 -m unittest discover -s tools/tests -p 'test_extract_battle_outcome_window.py'`，5 项本地回归全部通过；YAML 本地可解析。另以 FFmpeg 7.1.6 生成 720×1600、38 秒合成视频，初始未写入 display matrix 的竖屏输入被尺寸保护正确拒绝；随后显式 90° display rotation 的合成源，以测试用秒点和 SHA 验证真实解码路径，38/38 张全部为1600×720且逐帧散列复核一致。未下载或解码用户原始 Release，不声称真实补窗已经生成。真实结果待工作流通过后按 artifact、manifest 和帧摘要复核。

### 人工复核标准

逐帧复核 611–648s 的阶段、场景/遮挡、双方战斗结束标志、HP变化前后的同一角色归属及可能的其他事件。存在可明确归属当前单轮的显式结果或独立明确证据才另行审核，否则 UNKNOWN；仅HP不变不得标胜。即使找到明确输赢，没有完整双方棋子身份/星级/装备/位置、版本与机制证据仍不得准入 `OfflineBattleDataset`。无真实训练样本新增，无运行时/策略执行修改，无需用户补传录像。
