# 离线全检测下的完整既有识别组跳过（待真实录屏 CI）

前次先过滤 OCR 框再重新分组的 ROI 试验降低了识别量，但改变了原始分组及全帧覆盖；跨窗口全局 regroup 也已出现 probability bits 变化。本试验不尝试任何全局重分组、逻辑降级或运行时动作，仅问：维持全检测、所有裁剪、原有 16 个连续框 lookahead / 600,000 raw pixels / 单张过大允许 / 相同宽度组最多4 的原始调度，能否只跳过无任何既有 ROI 框的完整组？

## 不变范围
- 原 `tools/shop/score_full_frame_roi.py` 已关闭、只读诊断的三个 ROI、中心点判定、11 个明确录屏样本、1280×576/1600×720 两个输入尺寸、同一已固定原始 dense 模型/字典与原有字段校验函数。保留原来模型和全部阈值，包括 .85/.90。Python/OpenCV 仍是近似安卓的离线版本，不等于 Android OpenCV 几何/归一化逐位。
- 先检测和读取顺序，裁剪完整列表（包括截断窗口、无效框占 lookahead slot、单超大框以及遇预算后下一组重试）。构建完整计划；若一组任何成员位于既有 ROI 则执行完整原组，形状、顺序、原框 ID 与内容均不得改。候选重新从同一个原始 crop 构建 tensor，逐组比较输入 shape 和基于原始浮点 bytes 的 SHA256；与随后的独立 native 推理结果逐行比较 argmax 索引时间序列、获胜概率原始 float32 bits、文本、按原顺序累加的 CTC confidence float32 bits、.85/.90 gates。按原读序 frame ID 重新关联，混合组中位于 ROI 外的额外行虽计算但绝不进入候选字段评估。
- 统计 full / full_scoped / candidate 原注释字段结果，逐帧检测与全参考/参考 scoped 的差异，不把未知当作正确识别。不完整结果只用于限定范围探索，范围外全 UNKNOWN，不可标成完整 OCR 或提交给策略/购买 gate；不修改 1350/1500ms 安全限制，不做运行时集成。
- 统计 full/kept/skipped 原始组、行、相关原始裁剪及识别归一化像素、混合组额外行数。注意所有裁剪依然执行，skipped_raw_crop_pixels 只是跳过识别的原 crop 面积，不是裁剪节省；normalized_pixels 也仅表示潜在输入量减少，无实际时延证据。

## 已执行本地
`python3 tools/bench/replay_whole_group_scope.py --synthetic`：8个手写边界（空列表、16窗口、600k边界、单超大、空框占用、宽度插入顺序、4 batch limite、全空），1000个固定随机形状/ROI 组合，共1008。52187有效行、38298完整组，符号 request 证明11820保留组、26478跳过组、19380保留行内12887明确 ROI 行及6493额外混合行；所有 in-scope ID 及原组 shape/order/token 保留，删除混合组额外行的负对照改变组，拒绝。随机合成分布并非真实游戏，数值不得用于实际性能估计。**实际 native 次数0**（云端缓存发生重置，无录屏衍生 ZIP、模型、OpenCV 或 ORT；不重新下载到本地）。
本地 Python 编译语法 PASS，CI YAML8步、全 shell bash -n、嵌入 Python 静态编译通过。报告校验器 1 合法成功、1 合法差异失败（匿名计数保留）、8 畸形/未知数据失败且无输出。

## 可选现有衍生产物 CI
`.github/workflows/whole-group-scope-replay.yml` 为独立 path-only 触发，标准 Ubuntu CPU-only，原有辅助源码和 Android 计划/CTC Git blob 固定，原模型 SHA 固定，Python ORT 1.21.1 与数值依赖版本固定。只读取已授权 40,706,318 字节衍生 artifact 18359981046（元数据与 ZIP SHA 验证），11 个样本×2 分辨率内存读指定成员、从不提取整个文件树或访问整段录像。原图、OCR 文本、框坐标、概率原值、APK 全不外发。stdout 只经过两行匿名 JSON 数值/字段名白名单、缺失/畸形输出拒绝；真实严格差异报告保留且 CI 失败。没有 artifact upload 或构建数据缓存；临时 ZIP/模型/日志清理。超时或 SHA 不匹配直接停止，不未经授权替换数据。执行需 root 审查和触发；本地未下载、实际22变体回放尚未执行，不能宣称概率 parity 或识别覆盖提高。即使原始计数严格相同，也只说明这批离线 ROI 定义与同模型同组的证据，而非整帧识别提速、真机达标或任何操作成功。
