# 独立 Android x86 ART 全屏原 OCR 回放（待实际CI）

**新建独立测试项目、独立 workflow；不修改生产代码、模型、现有 compact/OpenCV ART workflow、指定手机 APK、1350/1500ms 安全门或操作策略。只在隔离模拟器对授权录像衍生帧做离线原始 dense OCR 集成与阶段统计，不运行游戏、用户手机、截图、录屏、手势、无障碍、网络权限、账号或发布路径。本地未下载系统镜像/未编译或安装 APK，实际 full Android CI 待核。**

## 依赖和已有证据

- 09aa2e72 / 53163200231 / job164628226060 已实际通过独立 x86 Android OpenCV Bitmap/CHW JNI；6056c27c / 53161312180 已通过独立原识别模型与 compact x86 Android ORT JNI。此次将两个已核验 ABI 合在**独立原始 det+rec** probe，仍须实际集成验证，不把前两次独立成功当本次通过。
- 测试项目 `tools/android-full-ocr-probe` 含固定29个 `com/paddle/ocr` 源路径 allowlist（`sources.txt`），CI从当前 commit 逐个复制原 OCREngine、DetectionEngine、RecognitionEngine、ORTSessionManager、RecognitionStages、OcrWorkGuard、OwnedFloatBuffer、BitmapUtils、OpenCVUtils、preprocess、DB/quad/polygon/crop/CTC、配置和模型类；不复制 CaptureService、PaddleOcrEngine、ML Kit、云端、操作或发布模块。无 coroutines/Compose/第三方几何库需求；标准 Android Bitmap/PointF/Context assets、纯 Kotlin/Java、OpenCV/ORT 足够。固定生产 adapter 配置（1088 detector max、4线程、det .20、box .45、unclip1.4、BGR、recScore0、recBatchSize1及默认项），CI 检查原 adapter 配置常量并打印 copied source blob SHA，不悄然改变配置。
- 原 PP-OCRv6 官方固定模型 SHA（同下载脚本）det `d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e`、rec `5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634`、YAML `ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1`。**不使用 compact 模型、不加载任何真实策略或游戏数据。**
- Quickbird OpenCV4.5.3.0 AAR SHA256 `5736e3c7a23153478b62c60937fd5224eee267c59e077c053957d90c6736469e`；ORT1.21.1 Android AAR SHA256 `30e594a4b9246fe3ca25768570e90f71e6d33ceb7b7dd72f92dcd7c267611d3f`。原独立APK验证 ORT 两库，OpenCV 两库，四个预期 x86_64 ELF（libopencv_java4/libc++_shared/libonnxruntime/libonnxruntime4j_jni）SHA 均在 CI 固定；未发现重复 libc++_shared，合包须重新校验，失败不继续。没有新增付费 runner，沿用已实际成功的标准 Ubuntu KVM、宿主缺失时 libpulse0、官方 SDK35 default rev2 x86_64 流程，无软件/付费 fallback。
 
## 授权录像衍生输入（仅三张原生JPEG）
已核实 53036727124 / 18359981046 artifact 40,706,318 bytes，SHA256 `097fbbea4f3e8b73872258caacfded5fba4c038f1507e49f51bb12e420931edc`，查询时未过期，expires 2027-01-07T20:54:42Z。已有缓存再次核 SHA 与这三成员，未新增下载。完整 ZIP 仅在未来已授权 CI 临时取其 exact artifact，actions:read token 仅用于该元数据和 ZIP，检验 id/run/size/digest/未过期；不取1.95GB原视频、不回退其他输入。固定 allowlist（metadata `frames.json` 与 extractor 常量双核验）：

|匿名ID|原ZIP成员|大小 B|原JPEG SHA256|布局|
|---|---|---:|---|---|
|f0|t0397/frame-05.jpg|260667|cf7f210b66df3aefcea43731483d861d9fc71b9a20a9636871c82ed80902a0a2|开店|
|f1|t0983/frame-05.jpg|273642|e1424a305c834face8ac711b3d8e16855a31ececc746fefe807aa7405cbdab82|开店|
|f2|t0397/frame-13.jpg|280187|bc3f1da52093ada0d074ed7beb2f5390b51689295021efd0a4cebb537e6586c2|同窗闭店|

三个都是原生1600×720 RGB JPEG（本地 PIL 只核 size/mode），总814,496 bytes。提取器 `prepare_frames.py` 只读取这三成员，校验 size/SHA/JPEG magic，拒ZIP重名、拒向仓库目录实体化；只在空的 RUNNER_TEMP 资产目录写 frame0/1/2.jpg。删除 ZIP/元数据，不把源图、截图、APK、模型、文本或识别输出上传/提交；最终 APK 临时包含 exact 6 assets（3模型、3帧），manifest 无权限/Activity/服务/接收器/provider/queries，唯一自身 platform Instrumentation。Gradle缓存明确只读且本次禁用build cache，避免包含录屏素材的临时构建状态保存；所有文件/模拟器在任务退出后清理，不发布 artifact。
 
**输入明确为 1280×576**：Android BitmapFactory 从这三份原 JPEG 解码为软件 ARGB8888 sRGB，无density scaling，检查原尺寸和 opaque；按 CaptureRgba 的 float width-cap 坐标公式（1600/1280=1.25，floor(x*scale), floor(y*scale)）从 Android 解码像素取样，生成软件 Bitmap。不是 Android 默认滤波 resize，也不是 live capture plane、也不宣称 Android JPEG 解码与此前 Python PIL 逐位相同。选择这一宽度是历史常用采集 cap；实际设备分辨率/版本未知。

缓存既有 Python OpenCV/ORT 近似回放在同三个原成员/1280宽当次实跑汇总（仅对照参考，不作 Android bit/准确率门）：
|ID|检测框/等宽批|≥.85 / ≥.90|空文本|已标注匿名字段|
|---|---:|---:|---:|---|
|f0|54 / 49|42 / 40|0|回合/金币/购买经验各1正确；1名称/1价格未读|
|f1|57 / 54|43 / 42|0|回合/金币/购买经验各1正确；2名称中1正确、2价格未读|
|f2|48 / 47|33 / 33|0|回合1正确，闭店已知名称误候选0|
Python 与 Android 的 JPEG/归一化/检测框/几何可有差异，Android不强制这些精确计数、不输出具体回合金币名称价格等。仍需真实识别研究。

## 回放范围与判定
- OCREngine.init 使用原模型 assets、OpenCV/ORT JNI，校验字典18709（+blank=18710），记录外层单调时钟 load time。先用固定 already-expired reason 的 callback 触发 `runGuarded` 首次 before_bitmap abort，必须抛 OcrWorkAborted、reason=ocr_budget_exhausted、无已返回阶段/ORT calls；这只是确定性门检查，并不复刻线上系统时钟/捕获会话。
- 3张独立 + f0立即重复共4次同进程 calls，使用同一原 OCREngine 的 `runGuarded(bitmap) { null }` **测试专用离线完整执行**，使 exact current 16看框/600k raw pixels/4等宽批和阶段统计真正走到完成，即使模拟器慢也能测；生产 `CaptureService`、`LiveOcrBudget`、实际1350ms推理/1500ms发布 gate 不复制、不调用、不修改，测试无发布路径或动作。原 `run(bitmap)` singleton API不是本试验。
- 每次要求 detector shape [1,3,480,1088]、原行数/输出数一致、1..4合法每个等宽识别批、所有批行合计=输出行数、无 perLineRecMs（guarded组）、quad有限且坐标在源尺寸内、置信度有限且[0,1]、ORT input/native/output完成次数都=rec批数、各单调阶段非负且det/rec总和与各自三相一致。统计条数、empty、.85/.90、批数量/maxBatch、det/rec三阶段、ORT input/native/output量和call次数及外层 elapsedRealtime 包含 BitmapUtils 的时间。用整次 phase 作分解观察，不声称设备预算/提速。不是全量OCR准确率门。
- 对 f0 两次完整 result 在内存比较 lineCount、det/rec shape序列、有序quad每个坐标 raw float bits、文本、confidence raw bits 和两门状态。仅匿名差异整数；若出现真实 repeat mismatch，保留4次已返回匿名统计和 mismatch 计数，然后返回失败，不能宣称通过。其他异常/超时/缺失/畸形报告均失败，不输出异常原文本或完整 logcat。CI严格限定11行匿名报告语法/字段/边界，要求唯一 Instrumentation code=-1、status PASS、全部结构与repeat位一致、完整四组，才打印 FULL_OCR_ANDROID_ART_X86_64_OFFLINE_REPLAY PASS；合法 repeat mismatch report 可以打印受严格格式验证的计数但最终必失败。
- 单独 path-trigger workflow 只在自身文件写入/修改或手动触发，30分钟/官方镜像安装10分钟/boot240秒/install90秒/Instrumentation4分钟硬上限，KVM前置门，非付费/no software fallback。没有任何原始数据的外部上传。即使通过也仅证明此隔离 x86 Android runtime、3个固定JPEG衍生输入与当前源，**不能据此改变真机包、声称 ARM/实机全屏耗时、OCR 准确率提升或购买成功。**

## 已有本地检查（不是实际 Android）
- 真 archive 元数据/unexpired/zip SHA、三个成员字节/size/SHA/native size，既有 Python 匿名 reference 实跑。
- extractor verify-only 实际检查三成员，输出 count=3 bytes=814496 materialized=no；另测试拒写仓库内部 raw 资产目录。
- workflow YAML 13 steps、所有 bash -n、3个内嵌 Python compile，manifest 只有 application+instrumentation，extractor语法检查通过。
- Kotlin 2.0.21/JVM17 当前确切29源 closure + test fixture，使用缓存实际 Quickbird classes.jar 和**手写最小 Android/ORT API signature stubs**本地编译通过，仅依赖/语法检查，不是 SDK/Gradle/Android/JNI 运行。
- report parser 测试接受1精确成功，接受结构化匿名 repeat 差异计数但返回失败，拒12个缺失/重复/错误计数/多余字符串/错误ABI或shape等畸形报告且无 stdout。
- 未在本地下载 emulator、模型或 archive 新副本；未来独立 CI 才实际编译/运行。当前用户无需任何手机测试。

## 实际 Android x86 ART 全流程成功（2027-01-02 中国时间）
0cda2799003e46bd60376cfbf51c9d3e4dd8157d / run53165658446 / job164635967872 SUCCESS。实际授权ZIP及3成员SHA/814496bytes复核和临时资产提取成功，独立APK SHA `0b886ba6398fed2fcc9925ac1a08fd5304907ba8eaa563ade336a4275d5b1d54`，签名/0权限/6资产及4固定x86 ELF均核验；实际KVM12/SDK35启机、安装、Instrumentation code -1、完整11行验证。无原始画面/文字/坐标输出，未上传APK。匿名原始有效结果：

```
FULL_OCR_ANDROID_ART v1 OpenCV=4.5.3 ORT=1.21.1 sdk=35 abi=x86_64 permissions=0
assets_sha256=PASS count=6 dictionary=18709
fixture=input_1280x576 det_edge=1088 threads=4 guarded_equal_width=true offline_completion_only=true
engine_load_ms=573
expired_guard=PASS checkpoint=before_bitmap native_calls=0
FRAME id=f0 lines=54 batches=50 max_batch=2 empty=0 gate85=42 gate90=40 det_shape=480x1088 det_pre=12 det_inf=276 det_post=20 rec_pre=133 rec_inf=1424 rec_post=91 ort_input=7 ort_native=1308 ort_output=127 ort_calls=50/50/50 elapsed=2052
FRAME id=f0_repeat lines=54 batches=50 max_batch=2 empty=0 gate85=42 gate90=40 det_shape=480x1088 det_pre=47 det_inf=299 det_post=16 rec_pre=106 rec_inf=990 rec_post=24 ort_input=3 ort_native=961 ort_output=47 ort_calls=50/50/50 elapsed=1568
REPEAT lines_a=54 lines_b=54 text_mismatch=0 box_bit_mismatch=0 confidence_bit_mismatch=0 gate_mismatch=0 shapes_equal=true
FRAME id=f1 lines=57 batches=54 max_batch=2 empty=0 gate85=43 gate90=42 det_shape=480x1088 det_pre=34 det_inf=458 det_post=16 rec_pre=79 rec_inf=1054 rec_post=0 ort_input=3 ort_native=988 ort_output=86 ort_calls=54/54/54 elapsed=1723
FRAME id=f2 lines=48 batches=47 max_batch=2 empty=0 gate85=33 gate90=33 det_shape=480x1088 det_pre=37 det_inf=314 det_post=21 rec_pre=96 rec_inf=1032 rec_post=7 ort_input=3 ort_native=966 ort_output=80 ort_calls=47/47/47 elapsed=1571
RESULT=PASS
```

四次原始dense完整离线执行均得到合理检测和输出；f0与f0_repeat54行、有序quad坐标原始位/文本/置信位/门/shape均完全一致；过期预bitmap拒绝，0 native调用。实际Android 3张原帧衍生1280输入检测54/57/48行，批50/54/47，置信门≥.85 42/43/33，≥.90 40/42/33，未证明识别准确率。f0的Android批50而Python回放49，其他两个的匿名计数同，不能宣称跨环境全体位等。四次实际离线完整时长2052/1568/1723/1571ms；检测推理276/299/458/314ms，识字ORT native1308/961/988/966ms，识字ORT output127/47/86/80ms。该隔离x86 emulator中识字native为主要组成，重复帧有明显时延波动（same output，不是稳定性能）；计时从已解码图像起，**不包含真实手机屏幕采集**。全部长于1500ms只说明该无发布测试条件，线上仍会原1350/1500截止，不能推断手机旧14/14是否恢复。最大实际组2，故此前3/4批紧凑实验重复总收益不能直接外推到这三帧。后续优先离线探索native配置/同批精确性，避免单纯追求更大分组（已拒绝位差），真机/ARM仍待用户未来有空确认。
