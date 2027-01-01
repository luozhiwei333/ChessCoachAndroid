# Android x86_64 双线程/四线程全 OCR 离线对照（待 CI 真正执行）

此前 `0cda2799` / CI 53165658446 / job 164635967872 已完成原始 dense 模型、真实 Android ART + OpenCV 4.5.3 + ORT 1.21.1 的 3 帧及重复验证。f0/f0_repeat/f1/f2 的外层耗时 2052/1568/1723/1571 ms，识别 ORT native 1308/961/988/966 ms；这是 x86_64 模拟器，不是真机数据。

本次只问：相同 x86_64 两核模拟器、相同原始生产 OCR 代码、相同已固定三帧，EngineConfig(numThreads=2) 相对于生产 4 的结果是否逐位一致，以及配对耗时如何。生产配置、模型、ROI、宽度分组、1500 ms 安全限制、1350 ms 推理预算、可信度及操作链全部不动。测试仅在独立临时 APK 调用既有 runGuarded { null } 完成离线推理，且每次引擎加载后检查已过期 guard 在 before_bitmap 拒绝、native_calls=0。

## 设计
- 复用 `tools/android-full-ocr-probe` 已验证的 29 个生产 SDK 文件闭包、原模型与字典 SHA、3 个固定 1600×720 原始 JPEG 成员、Android 解码和 1280×576 坐标取样、权限为空的独立 manifest、原 AAR/native SHA、同 API35 x86_64 rev2 KVM 两核 4096MB。
- 仅临时测试项目复制替换独立的 FullOcrArtReplay / ProbeInstrumentation，生产代码不改。按 4,2,2,4 顺序加载四个独立引擎，一次只保留一个；释放后再进入下一个 profile，避免双会话常驻线程池与内存干扰。
- 每个 block 相同 f0 预热一次（计入 parity，不计入耗时统计），前两个 block 测 f0,f1,f2，后两个测 f2,f1,f0。4 次预热 + 12 次测量 = 16 次离线全帧；每 profile 6 个测量。加载耗时与预热耗时保留但不混入测量统计。
- 每帧首个 4-thread 结果作为参考，所有随后同帧结果对参考做严格比较（13 次）。2-thread 另保留每帧首个自身参考，之后同帧的 5 次重复直接对比。18 次比较都验证 line count、按读取顺序 text、box 八个 float 原始 bit、confidence 原始 bit、.85/.90 gates、det 和全部 rec input shapes 完全一致；失败即明确 FAIL（无中位数比较）。4-thread 和 2-thread 每帧比较均包含独立重新加载与重复。
- Python parser 严格检查 52 条匿名报告结构、设备配置、4 次过期 guard、16 次调用、18 次 parity，校验数字边界与 ORT 调用数。严格通过后才输出各阶段/识别 ORT input/native/output/整帧中位数及 6 个同帧相邻 profile 配对耗时差（2减4）。只提供小样本描述统计；无效/不完整报告不打印，合法 parity 失败只保留匿名计数及原始阶段记录、不计算比较中位数。
- 原始 ZIP 仅在临时目录使用确切已授权 artifact 18359981046、SHA 固定、只取三帧，禁止输出原图、OCR 文本、框坐标、APK 或其他产物。不复制完整录像，不发布 artifact；token 仅 actions:read 获取该 artifact；Gradle cache read-only、--no-build-cache，清理临时项目。路径独立触发，不重跑已有全帧验证 CI。

## 本地已验证
Workflow YAML 13 steps、全部 shell bash -n 通过，无 artifact 上传。两处替换 Kotlin 文件使用此前实际全帧验证的本地 29 文件编译类及 Quickbird classes.jar、Kotlin 2.0.21/JVM17 进行静态编译（Android/ORT 为本地合成 API stub，不代表实际 ART 执行）。匿名解析器测试 1 个完整成功（配对中位数核对）、1 个有效 parity 失败（无中位数）、9 个畸形或缺失输入（无输出），均符合预期。未下载新版/重复下载模型或原始记录，没有执行模拟器或启动此次 CI。

## 结论边界
仅在路径触发或手动启动 `.github/workflows/ocr-thread-android-art.yml` 后才可记录原生结果。即使严格通过、2-thread 看起来更快，也只说明两核 x86_64 模拟器上的 3 个同一录像帧的证据，非 vivo ARM 真机调参推荐、不得更改正式配置。线程调度、缓存、内存、JIT 和温度差异均影响结果；压测不构成1500ms时限实机达标、购买成功或整局自动化证据。任何 bit parity 差异保留负面证据，不降低可信度、不部署。

## 实际 Android x86 ART严格负结果（2027-01-02 中国时间）
3a7db9934451732571e1478c562cb99b50d7a531 / run53167191311 / job164640809494 **FAILURE（预设置信位一致性拒绝，非构建故障）**。独立APK SHA `1f7491ecc6338ce2969da4c0af417eee1dbed20528e349f47f3fccb798288c38`，签名/0权限/6资产/4固定ELF，KVM12/SDK35真实启动，实际4个过期guard全部0native调用、16次完整原模型离线回放/18次严格比较并生成全52条合法匿名结果。解析器 `Valid anonymous report indicates profile parity mismatch; timings not compared` 如设计拒绝。全文匿名聚合参见 `OCR_THREAD_ANDROID_ART_RESULT.txt`。

4线程同帧重复（含重新加载）及2线程同帧的5次候选自重复全部一致；但8次2线程结果与4线程基准每次均有置信原始Float bit差：f0每次2行（4次），f1每次3行（2次），f2每次1行（2次），合计16行次（这不是16个独立样本），三帧的固定行差均复现。18次比较 text/box bit/gate mismatch皆0，shapes_equal=true；不将本有限样本门不变推论为普适置信正确性。

实际原始外层耗时记录2线程各次616–732ms、4线程各次1573–2249ms；这是2核x86 emulator，原4线程可能超配；严格门已拒绝，**不计算或认可性能比较中位数、不更改任何生产线程/置信/安全门**。可见较大原始时间差值得以后在ARM真机严谨研究，但目前无法排除真实Android ARM结果变化，不用这次实验冒称全屏时限恢复。Linux ARM profile CI独立在uname/nproc预检失败，未运行，无法补足手机证据。