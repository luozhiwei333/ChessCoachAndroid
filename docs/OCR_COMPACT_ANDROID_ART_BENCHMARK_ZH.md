# Android x86_64 ART 紧凑 CTC 输出成本测量方案（独立待运行）

## 目的、范围与约束
此前 Android x86_64 ART 实际 parity 成功（6056c27c / 53161312180 / job164622288346），证明固定模型与两种紧凑哨兵在该环境下 bit/gate/lifetime 正确。Linux ARM64 JNI 与 Android ARM 手机不可混同；标准 ARM GitHub runner 无原生官方 emulator/KVM。下一步只测**Android x86_64 ART 中实际 recognizer 的相对输出传输/CTC 成本**，考察未来 ARM 真机是否值得测，不能作为部署、全帧识别提速、准确率或1350/1500ms安全预算的证明。

本实验仅用隔离临时 APK `com.chesscoach.ocrdiagnostic.benchmark`，与现有 ARM 诊断、x86 ART parity APK、原生产 Gradle/模型/操作/0.4.30(34) 均分离。不启动游戏，不需要任一权限，不读取手机/屏幕/账户/照片/录像，不使用外部服务，不生成 APK artifact 或 release，不上传结果以外数据。只在新工作流本身经评审的路径提交触发及可用时手动调度，其他源文件提交不自动触发新CI，不改已有 parity workflow。此前验证的免费 standard x64 hosted runner、KVM 严格检查、官方 Android API35 default x86_64 rev2、Android ORT1.21.1 AAR + 2个 native ELF 固定SHA、相同 SDK35/AGP8.7.3/Kotlin2.0.21/JDK17。仅官方包，没有软件 CPU/付费回退。全job35分钟，SDK下载10分钟，启动240秒，安装90秒，Instrumentation6分钟，终止即不出有效报告。

## 设计
- 固定真实 rec 图与配置，以及相同的显式 finite sentinel / sum sentinel 版本和 UTF8 字典（继续用现有已审核生成器、固定SHA）。测试只使用确定性 [-1,1] RGB CHW 48高合成张量，无实际录屏。先确认同一原模型的完整 dense finite/range、获胜索引和概率原始位、旧 CTC 文本/置信度位和 .85/.90 gate，**每次 warmup 与 measured 样本都必须与固定参考逐位一致**（全部校验发生在实际 ORT Result 与输入关闭后）。任何 mismatch、原生异常、资产/权限/ABI/报告不完整即拒绝；不输出部分测量结论。
- 原22帧离线资料（OCR_CHW_COPY_AUDIT_ZH）：1280共546批593框、归一化最大宽677；1600共575批623框、最大607；大部分单条，所有观察到的多行等宽批均 ≤320。此前原CTC 8299与8556时间步，平均约15步/批（常见 W~120）。选择6组代表性**合成形状**（不声称这些精确组合逐一来自录像）：B/W=1/48、1/128、1/677（宽尾）、2/95、3/191、4/320（多条上界）。不推导分布加权全帧时间。
- 原 dense 路径调用当前生产 `OwnedFloatBuffer.toArray`（ORT Android 1.21.1 已核验独立 heap copy），不可采用原 parity harness 中额外大数组拷贝来人为增加 dense 成本；所有144个 measured dense 样本均要求实际使用完整拥有数组，否则拒绝比较。用生产旧 CTCDecoder 直接解码。compact 路径调用已核验 test-only `OfflineCompactOrtReader` 与 strict decoder（含哨兵、shape/dtype/count、拥有拷贝、每胜出概率验证；无省略任何门）。这些候选检查和 dictionary copy 仍计入测量。
- 相同CPU provider，ALL_OPT、intra=2/inter=1；三 Session 均预先加载，排除模型加载/资产 hash/合成数据生成。每次用同一形状同一输入值重建 FloatBuffer.wrap 和实际 native Tensor（与当前生产方式一致），先关闭输入再读取输出、先关闭 Result 再执行 CTC；不保留大 dense Tensor，不强制 GC、不开并行、没有后台游戏。单线程测试调度，three sessions resident 可能占用比生产单会话更多内存并改变 cache/GC；仅比较该固定研究场景。
- 两个独立测量 block（同一次 emulator/app，非跨宿主机复验），每形状每block预热6个 triplets（dense/explicit/sum 六种运行顺序各一次）+12个 measured triplets（六种顺序各两次），第二 block 反转 case 和排列顺序，抵抗 JIT/缓存/慢波动。总6个起始dense参考、216 warmup native runs、432 measured native runs（144 measured dense），全648 warmup+measured 样本严格验证，无挑数据、无丢失慢样本。每次测量后完整 dense 安全扫描和获胜索引审计在计时外；可能影响后续 cache/GC，排列均衡只能部分缓解，需谨慎解释。

## 时钟和结果
- Android monotonic `System.nanoTime()` 对各次测量分别记录 input Tensor创建、`session.run` JNI返回（含生成结果对象的 Java/JNI开销，不是纯 native kernel profile）、输出获取/严格 metadata+读取复制、输入和 Result close、CTC decode、host=extract+decode、总耗时（从Tensor创建到CTC结束且计入关闭）。各阶段不重叠，parity复核和统计不计入阶段；不测 detector、裁切、预处理、整帧调度、截图、APK/模型加载和任何实际行动。
- 每形状/每block/每mode独立报告中位及p90（ns），候选相对于同一triplet dense 的配对比值中位（保守向上permille）、配对节省中位ns、胜出次数。另报告实际输出时间步、逻辑 dense/compact bytes；不冒充实际Java/Native RSS。结果解析器必须接收唯一 Android success code -1 与 PASS 状态、精确70条报告行，所有 shape×block×mode/paired 组合、固定计数、真实 shape/byte一致性、零偏差及 screener 字段均严格验证。只打印经验证的闭集匿名统计。
- **预先固定的探索筛选条件**：某候选对某形状每block的 host paired ratio≤800‰、配对节省中位≥200,000ns、host wins≥10/12且 host p90不高于dense；total paired ratio≤900‰、total wins≥9/12、p90≤dense p90×1.05。两block同一形状均成立才报告重复 host/total 信号；**无信号、相反方向、混合或长尾、不稳定均判为不确定**，不能宣称没有真实设备收益。即使重复信号，也只是决定是否优先在ARM设备测，不等于可以改生产；如果 host 有收益而总时间无信号，说明传输减少可能被哨兵 native overhead 掩盖。
- emulator/共享runner 的 CPU、ART JIT、GC、缓存、宿主机调度、三模型常驻等会造成噪声；不能把数值直接推到vivo手机，也不能将宽尾或最大批结果泛化到多数 singleton。保持真实手机报告的逐阶段计时及独立ARM真机诊断为后续门槛，且保持原1500ms限制、1350ms推理预算和所有置信/动作隔离。

## 当前证据
仅完成候选代码与测试设计，未编译 Kotlin、未下载 SDK/emulator 或镜像、未执行 Android ART benchmark。本地静态校验在 reconnect 后实际通过：YAML可解析、12 step中全部 shell 执行 `bash -n`、2个嵌入Python脚本 compile、独立报告解析器接受1个合法合成报告并拒绝12个变体、manifest仅 application+instrumentation；exit0。该静态测试不代表实际 Android/JNI 执行。先前固定录屏 CTC 研究表明 dense 字节量大但图核心时间收益不明显，已有 x86 ART parity 总时长不构成任何速度比较。本方案不提前宣布性能提升；后续如噪声或未成功，按无结论记录，不重复盲目消耗CI。

## 实际 Android x86 ART 配对结果（2027-01-02，中国时间）
e364d0ce54f40c94cd85733c059c0482ac01cd58 / run53164494604 / job164632315715 SUCCESS。独立APK SHA256 `8da94735954b1e561bc06871fd7eaa70e8f787f0041a20af3323c4378492c5a5`；Android真实SDK35 x86_64、0权限、5资产SHA、ORT1.21.1。70行严格聚合验证、432 measured +216 warmup+6 initial、144/144 measured dense owned-array基线、363胜出时间步、各形状一轮dense27,166,920 bytes→compact4,404 bytes（逻辑输出），winner/CTC/gate mismatch=0。原始匿名聚合70行完整保存于同目录 `OCR_COMPACT_ANDROID_ART_BENCHMARK_RESULT.txt`。

先验筛选结果（配对中位比按‰列出，前者block1后者block2；host=提取+CTC，total含native与资源关闭）：

|B/W|显式host比|sum host比|显式total比|sum total比|
|---|---:|---:|---:|---:|
|1/48|383/365|405/343|1163/866|1082/686|
|1/128|203/166|178/155|1279/689|959/643|
|1/677|47/32|47/33|968/804|921/755|
|2/95|142/126|151/130|784/861|808/795|
|3/191|49/49|49/51|971/785|880/776|
|4/320|19/21|19/20|923/721|775/717|

两候选均在5/6组达到重复host筛选；1/48中位节省仅约0.17–0.20ms，未达先验0.2ms，所以未判通过。显式候选总时间重复信号0/6；sum候选只有3/191、4/320两组在两block均达到host及total完整筛选（2/6）。常见singleton没有重复total信号，2/95两候选只有各一个block达total门。配对节省举例 sum 1/128 host 0.666/0.661ms，total 1.132/10.951ms；3/191 host 3.110/3.035ms、total 7.302/14.774ms；4/320 host 8.294/7.560ms、total26.360/31.546ms。不同block尤其native时间变化显著，与共享runner/JIT/缓存、三模型常驻有关；不能把所有形状结果外推到真实帧。举例4/320两个block的dense native中位104.624/104.512ms，sum 91.370/79.510ms；dense host8.465/7.727ms、sum 0.152/0.156ms；总时间差明显大于host差，不能说所有差来自减输出。逻辑字节数缩减不等于真实速度倍数。

结论：**sum模式在该x86 emulator的中大型批次值得以后真实ARM手机复验，暂不部署。** 显式finite作为保守对照保留；不保证常见小批总速度，也不能证明旧全屏超时解决或1350ms推理、1500ms发布达标。新诊断仍未触及用户手机、真实游戏或生产动作。