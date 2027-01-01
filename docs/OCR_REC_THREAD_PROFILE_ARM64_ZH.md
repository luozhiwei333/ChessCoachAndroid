# 固定 PP-OCRv6 recognition 的 Linux ARM64 线程配置对照（仅离线）

## 为什么进行此对照
Android x86 完整离线回放中，识字 native 约961–1308ms、输出获取约47–127ms，实际等宽批最大2。紧凑输出只能缩减传输/解码，不能自动解决主要 native 瓶颈。当前生产 `EngineConfig.numThreads=4`，ORTSessionManager 设 ALL_OPT/intra-op 4，CPU provider/默认顺序执行。已有 x86 对照和 Linux ARM64 固定图 parity 但没有在相同固定真实识别模型和主流单条/双条输入上对每个线程配置完成独立、平衡的 ARM 性能与 bit parity 检验。尝试1/2/4线程的目的仅是筛查将来值得实机复验的方向，不是在当前用户手机上改线程数。

## 安全和隔离
- 新 `.github/workflows/rec-thread-profile-arm64.yml` 只在其自身经评审的路径 push 或可用时手动触发；不改其他 workflow、生产APK、模型、线程数、原1500ms安全限制/1350ms推理预算、识别/购买/操作。只用公开标准免费 `ubuntu-24.04-arm`，不使用Android emulator、付费、视频、实机或用户资料。job 最多12分钟，实际 Python 研究5分钟限时，无 artifact 发布。官方 [GitHub hosted runner](https://docs.github.com/en/actions/reference/runners/github-hosted-runners) 公开 ARM runner 配置4CPU/16GB，实际脚本先核 `uname=aarch64`、nproc/affinity及已知 cgroup v2 quota 的有效 CPU 容量均≥4，否则拒绝研究，不因CPU不足让4线程虚假变慢；未获知隐藏云端调度限制则仍按噪声判断。实际 ORT pybind SO ELF64 LE AArch64 e_machine=183，不使用x86翻译或模拟。
- 仅下载固定 rec/inference.onnx SHA256 `5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634` 与配置 `ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1`；不下载 detector/录像、不派生 compact 图。固定 Python3.11、ORT1.21.1、NumPy1.26.4、PyYAML6.0.2，查阅 [PyPI ORT metadata](https://pypi.org/pypi/onnxruntime/1.21.1/json)、[NumPy metadata](https://pypi.org/pypi/numpy/1.26.4/json)、[PyYAML metadata](https://pypi.org/pypi/PyYAML/6.0.2/json) 实际确认对应 CPython3.11 manylinux ARM wheels 的 SHA256：
  - ORT 14,162,437 bytes `4b6a29a1767b92d543091349f5397a1c7619eaca746cd1bc47f8b4ec5a9f1a6c`
  - NumPy 14,222,994 bytes `7ab55401287bfec946ced39700c053796e7cc0e3acbef09993a9ad2adba6ca6e`
  - PyYAML 736,829 bytes `5d225db5a45f21e78dd9358e58a98702a0302f2659a3c6cd320564b75b86f47c`
  此次仅查看元数据，未下载本地wheel或新模型。CI 严格检查3wheel摘要并安装固定版本的传递依赖（binary only）。
- 模型输入均确定性 [-1,1] 合成 CHW。沿用上一个 Android ART benchmark 的相应4组形状和 seed：B/W 1/48、1/128、1/677（原1280录像归一化最大宽）、2/95。它们只是依据单条居多/实际最大批2挑选的代表性形状，非真实输入或精确形状分布。模型输出和CTC文字不出日志，不输出原始数据或截图。

## 方案（避免多会话线程池互相污染）
- ORT [线程管理说明](https://onnxruntime.ai/docs/performance/tune-performance/threading.html) 描述每Session的线程池和默认 spinning。该实验保持与生产相符的 ALL_OPT、默认 sequential/spinning，仅 intra-op 1/2/4不同。每次只生成一个 Session，因此不会把空闲 Session 的 spinning 混入其他 profile；每个 profile 完成后销毁 Session 并核 `/proc/self/status Threads` 回到生成前数量（限2秒，否则无有效研究）。OpenBLAS/OMP/MKL/NumExpr 固定单线程避免辅助 Python 库线程污染。实际 Android 主应用同时含 detector/recognizer、UI及其他工作，ARM Linux 单会话负载仍不代表手机。
- 4线程原模型对每合成形状先取1次参考输出，完整 finite/range/维度及 winner index/prob raw bits、严格首次max/重复与blank CTC文本、Double有序累加后 Float raw confidence 和 .85/.90 gate。等到Session关闭后只持有少量参考，未持有 dense native 张量。每个真实 run 的输出均在计时外做全批严格校验与逐位、CTC/gate对比。不允许仅比较文本/平均值掩盖细微变化。4线程自身任一重复位不稳定即整个研究无效；1/2线程任何偏差计数并标为 REJECT_PARITY（不能用该shape候选，不把更快结果当可用）。任何shape/dtype/range异常都拒绝整个研究。
- 六个次序block覆盖 1/2/4全部6种排列，block内每个线程配置按相同shape顺序测试，block间轮换/反转形状顺序。每个shape在每个profile、每block预热3次、测量6次，共4参考+216预热+432正式 native调用（18次隔离 profile Session 而非跨profile多个常驻）。只对 `session.run`（含返回 NumPy 输出的 Python wrapper）以 perf_counter_ns 计时，另用 process_time_ns 统计整个进程 CPU 工作量。模型加载、归一化输入构建、验证及 CTC 排除计时；没有ART/JNI或真实全帧处理。
- 每shape/profile/block 报匿名中位和p90（6样本时p90为最大值，保守）、CPU中位、bit/gate偏差数。配对以相同block/shape的1/2线程中位对4线程中位，核六block配对比值、节省中位、block胜数及尾部。不挑出快的样本或丢慢样本。
- 固定探索筛选：零偏差、配对中位比≤0.85、绝对节省中位≥0.25ms、至少5/6 block胜出且至少5/6 block p90≤4线程的1.05倍，两个profile自己的跨block中位 max/min≤1.35才标 FOLLOWUP_ONLY（值得将来实际设备测试），其他标 INCONCLUSIVE（噪声/无明显优势）或 REJECT_PARITY。该筛选与实际游戏的.85/.90可信度不同，不改变任何手机策略。即使得到一致优势，也只是该同宿主机 ARM Linux、此图、此合成shape，不能推导 Android ARM CPU、线程拓扑、热、内存、1500ms达标或购买能力。尤其不能用宽尾或双条优势替代单条ROI行为。

## 已执行证据
本地 `compile` Python 源码、YAML parse、全部 shell `bash -n` 实际通过（ARM_THREADS_STATIC PASS）。基础 self-test 实际通过，验证 tie/blank/repeat、首max raw概率差、winner切换、非胜出NaN拒绝、.85门槛跨越。使用本来已缓存的固定真实 rec 模型在 x86 本地只做 B1/W48 代码与 Session 生命周期 smoke：1/2/4各3预热6测量，mismatched_samples 均0，worker pool 返回生成前线程数，exit0；不报告x86计时、非ARM结果。未下载新模型/SDK/wheel/录像，未运行 ARM CI、未变生产。若 ARM 测试无信号或worker/CPU门失败则保守记录，不反复消耗CI。

## 首次实际标准ARM64 runner预检（2027-01-02中国时间）
3a7db9934451732571e1478c562cb99b50d7a531 / run53167191354 / job164640810258 FAILURE，实际runner image `ubuntu-24.04-arm`，在 `Check runner architecture and minimum CPU count` 步骤直接退出1；当步要求uname=aarch64及nproc≥4，未打印具体值，因此不确定哪项未满足，不推测实际CPU数。未checkout项目、未下载模型/依赖、未开始Python/实际native模型，不存在ARM 1/2/4性能或正确性结论。这正是预先设计的可用资源硬门，不为结果降低门槛，不转付费runner/软件翻译、不盲重试。未来若可靠4有效CPU可用，再明确打印实际uname/nproc/affinity、cgroup quota后复验；当前保留独立Android x86线程研究，生产不改变。