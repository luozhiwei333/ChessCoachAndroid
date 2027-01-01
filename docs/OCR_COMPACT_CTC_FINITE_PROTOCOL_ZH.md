# Compact CTC 全张量有限值哨兵与主机协议（2027-01-01）

**仅离线图实验和 JVM 测试源码。未修改 Android 运行时代码、模型资产、置信门、1350/1500ms 限制或实际操作。** 基线 a0030a7b。

## 旧解码与目标边界
- 现有 Kotlin CTCDecoder 对每步类别按严格 `v > maxVal` 选择首个最大值，再去 blank（index 0）及连续重复，保留概率按 Double 求和/平均后转 Float。旧实现并不检查整个 dense 张量全部有限值：非首位 NaN 或非获胜 -Inf 可能被忽略，首位 NaN 会保留 blank，获胜 +Inf 可形成 +Inf 置信度。OCREngine 的低限判断本身也不是完整有限值/范围认证。真实旧 CTCDecoder 的测试明确复现这些情况。
- 新协议只要求**合法有限输入**逐位等价；不宣称异常输入等价，而是对异常整批严格拒绝，不给半帧。图输出按名称固定：`cc_ctc_first_argmax` INT64 [B,T]，`cc_ctc_max_probability` FLOAT [B,T]，`cc_ctc_all_finite` INT64 [1]，只有值 1 才可继续。检查两个矩阵同形、B 与当前请求一致且 1..4、T 1..3200（防异常长张量的保守研究边界，非已验证的完整模型步长公式）、实际元素数完全匹配、类别范围 0..expectedClasses-1、固定模型类别数 18710 与字典含 blank 一致、每获胜概率 finite 且 [0,1]，所有检查通过以后才按原顺序解码。不使用哨兵值代替局部或跨帧证据。
- 固定 ORT Android 1.21.1 已查看实际 AAR `classes.jar` 的 OnnxTensor.getLongBuffer() INT64 分支字节码；25–45 偏移为 LongBuffer.capacity、allocate、put、rewind、返回新的 Java heap copy。FLOAT 分支已此前核验；后续真正 Android 接入须先按名称核验 TensorInfo 类型/shape/数目，提取独立 buffer，关闭 Result 后亦不得依赖原生 view。当前 test-only Kotlin 适配器并非已接入 ORT 的 Android 代码。

## 两种有限值哨兵
仅在已固定 SHA 的原 Softmax 图末尾添加输出，不修改任何原节点、权重、Softmax 或原模型文件。继承 a0030a7b 的固定 SHA、opset 11、唯一 float32 动态三维 18710 类 Softmax 输出校验，临时图经 onnx.checker，内存中生成。
1. **显式**：dense 上 IsNaN、IsInf（正负）、Or、Cast INT32、ReduceMax 生成全批异常布尔，再转为有效 INT64 [1]。直接检查每个 dense 元素，不依赖求和；额外全尺寸 bool/int32 中间量。
2. **求和候选**：dense 的 ReduceSum 全元素后判 IsNaN/IsInf，输出同一 INT64 flag。在 IEEE 传播、有效 Softmax 取值 [0,1] 和有界 B/T/C 的前提下，任一 NaN/Inf 会产生非有限和，合法有限和不可能溢出。任意超大有限输入可溢出而被更严格拒绝（实验确认，不是精确一般有限性判定）；未来任何接入须在具体 ORT/CPU 架构重新验证传播及原图范围，不可假定其他 EP/fast-math 同样。两者均不单独认证未获胜的任意有限但超出 [0,1] 的值；合法 Softmax 应为该范围，主机至少全量验证每个获胜值并拒绝非有限。无模型改写、无 live fallback。

## 本地可复现证据
- Python ONNX Runtime 1.21.1、ONNX 1.17.0、NumPy 1.26.4：每一哨兵 174 个 NaN/+Inf/-Inf 注入位置（2×3×7 全部位置，加 1×2×18710 的首/中/末、跨步及非获胜位置），2 个混合正负 Inf、2 个有效首同值、2 个有限超大溢出对照。非有限整批均拒；显式有限超大 flag=1，而 sum=0（保守）。19 个主机畸形 dtype/shape/flag/index/获胜概率类别拒绝。
- Kotlin 2.0.21／JVM17／JUnit 4.13.2 与当前实际 CTCDecoder.kt 一起独立编译运行：4/4 通过，包括两批首同值、blank、重复、Unicode、.85/.90、64 个确定性多批/多时间步有限输入逐位及阈值一致；旧解码非有限缺口、flag/shape/index/dictionary/获胜概率不合法的拒绝；全部放测试目录。
- 真录像有限模式 18359981046（SHA256 097fbbea4f3e8b73872258caacfded5fba4c038f1507e49f51bb12e420931edc）每宽选择原11帧中的4开店+2闭店；模型与指定 0.4.30(34) APK 内模型摘要一致。1088 detector、真实原框、16看框/4等宽批、600k裁剪预算。四种输出（dense、无哨兵 compact、显式、求和）赢家索引、max float 原始位、文本与置信度、.85/.90门、标注字段均未观察差异。未输出图或原始模型文本。
|宽度|帧/框/批/时间步|dense传输字节|plain compact|带flag compact（每批+8字节）|四种结果差|
|---|---|---:|---:|---:|---|
|1280|6/310/290/4277|320090680|51324|53644|0|
|1600|6/329/304/4408|329894720|52896|55328|0|

已标注字段1280：回合5/6、金币4/4、购买经验4/4、名称4/6、标价2/6；1600：回合6/6、金币3/4、购买经验4/4、名称4/6、标价2/6。闭店已知名称候选0；全屏字段仍缺失，不用于试购。

## 成本与限制
- 同场共享CPU，两线程、交错执行的 native ORT 6帧累计秒数（dense/plain/explicit/sum）：1280 5.01/5.81/6.37/6.75；1600 6.56/4.49/7.53/4.13。负载波动较大，显式均比 plain 慢，sum 的速度不稳定，不能预测 Android。
- 单独固定合成 [2,40,18710] dense 张量（5,987,200 bytes）、单线程、3次预热/15次交错重复的核心图时延中位数：plain 3.0367ms（2.3281–4.3245），explicit 5.4400ms（4.0787–12.3462），sum 3.1384ms（2.4718–5.2853），仅 x86 kernel，不含原识别模型。显式全尺寸输出逻辑中间量约 10,477,600 bytes（三个 bool+一个 int32）；求和图的新增显式输出为标量。不是实际峰值 RSS，ORT 可能复用/释放内存或有内部工作区。求和是有界 Softmax 候选但安全前提必须落实，不以此部署。
- 下一步在独立 Android/ARM ORT 1.21.1 环境复验真实输出类型/生命周期、NaN/Inf 传播与端到端内存/耗时；继续保留原 1350/1500ms 安全限制、只读隔离及指定真机包 79e401c2 / 18389913366。未证明超时问题已解决。

## 复现
在仓库根目录，使用上一研究的相同固定模型与依赖：
```sh
bash scripts/download_ppocrv6_models.sh
python3 -m pip install numpy==1.26.4 opencv-python-headless==4.10.0.84 onnxruntime==1.21.1 onnx==1.17.0 PyYAML==6.0.2 'Pillow>=10,<12'
python3 tools/shop/score_compact_ctc_finite.py --microbench
python3 tools/shop/score_compact_ctc_finite.py /path/to/18359981046.zip --limited --threads 2
```
省略 --limited 则每宽覆盖原11帧（本地未执行全11帧版本；独立CI默认全11帧，待核）。JVM测试适用 `gradle testDebugUnitTest`。不保存图片、模型图、原始输出或私人信息。

## 独立CI完整22帧复验（2027-01-01）
- ce8e1148 / 53151034666 / job164590024400 SUCCESS：两种哨兵各174注入及19个畸形host拒绝用例通过；1280 11帧593框546批8299步，dense621097160 / plain99588 / flag103956 bytes；1600 11帧623框575批8556步，dense640331040 / plain102672 / flag107272 bytes。原始、plain、显式、sum 全部赢家索引/float位/CTC/门槛/独立标注字段变化0。repeat/tie/blank与旧decoder Kotlin CI也通过（556 JVM、81 Python）。
- 固定单线程kernel中位 plain1.3535/显式2.4261/sum1.5102ms；2线程22帧 native 累计1280 dense/plain/显式/sum=5.157/5.328/5.318/5.251s，1600=5.393/5.420/5.604/5.533s。图计算未见明显端到端提速；Java传输/内存收益待真实设备核实。继续隔离模型，不降低任何门槛。

## 下一层独立架构验证
GitHub官方文档 https://docs.github.com/en/actions/reference/runners/github-hosted-runners 确认公开仓库标准 `ubuntu-24.04-arm` runner 为 ARM64 且标准用量免费；PyPI固定ORT1.21.1、onnx1.17.0、opencv-python-headless4.10.0.84 均提供对应Linux ARM64 wheel。新增独立工作流 `.github/workflows/compact-ctc-finite-arm64.yml`，检查 `uname -m=aarch64`，仅安装二进制wheel（缺失则失败，不尝试长时间编译），用同一固定录像与模型SHA跑原完整有限值哨兵协议与microbench。结果待核；Linux ARM64 ORT并非Android ARM ABI、ART/JNI、手机硬件或真实设备耗时，不能据此部署模型或保证真机安全/性能。

## 原生 Linux ARM64 CI 成功（2027-01-01）
4affca41 / run53152773097 / job164595480329 SUCCESS，`uname -m=aarch64`。固定ORT1.21.1，两个哨兵各174非有限注入、2混合Inf、2首同值、2超大有限对照及19畸形host拒绝通过。1280 实际ARM detector产生594框（x86为593）、546批、8307步，原621695880B→flag104052B；1600 623框575批8556步，原640331040→107272B。ARM内原dense/plain/explicit/sum在每个实际框上的索引/概率位/CTC/阈值/独立标注字段相等，未断言**跨架构**框或输出逐位一致。两宽标注计数和x86一致。合成单线程kernel中位plain0.6751/显式2.1066/sum0.8134ms；完整2线程原生累计1280 7.811/7.854/7.994/7.883s、1600 8.015/8.053/8.243/8.062s。Linux ARM传播支持候选，但手机Android ABI/ART/JNI、时延及内存仍未知，未改变运行时模型及安全限制。
