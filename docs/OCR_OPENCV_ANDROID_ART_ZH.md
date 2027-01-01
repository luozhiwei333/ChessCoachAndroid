# 独立 Android x86_64 OpenCV Bitmap/CHW JNI 诊断（待执行）

**本次新增独立测试项目/独立 CI，不修改生产 OCR、默认支路 Gradle、指定 APK 或已有 compact ART workflow，不接触游戏、用户手机、屏幕、录屏、手势、账号、网络权限或真实模型。当前只完成本地素材/API/静态核验，实际 Android ART 尚未执行。** 即使通过，也是 isolated Android x86_64 synthetic JNI 证据，不等于 ARM64、真实设备耗时/全屏识别、实际购买或端到端安全门验证。
 
## 固定 AAR/ABI 可行性
已有缓存的生产依赖 com.quickbirdstudios:opencv:4.5.3.0 AAR（不重复下载），SHA256 `5736e3c7a23153478b62c60937fd5224eee267c59e077c053957d90c6736469e`。实际 ZIP 中包含 x86_64 ELF64 LE e_machine=62：
- jni/x86_64/libopencv_java4.so，52,183,584 bytes，SHA256 `9584be69ba3b0d85800dc49b8a28de23a8f1917df5d022a597a0fd5e314deccd`；
- jni/x86_64/libc++_shared.so，6,377,448 bytes，SHA256 `92ca966d5969b25ff7e263dce5f981c4f92d0343cde94f4a9d5d16f60c839e20`。
AAR 清单只有 org.opencv/minSdk21/target30，无权限/组件，未发现 assets 文件。实际 classes.jar javap 确认 Utils.bitmapToMat(Bitmap,Mat) 调用三参数版时 boolean=0（不 unPremultiplyAlpha），matToBitmap 默认也传 false。候选 CI 下载相同固定 SHA 的 AAR，保留两库原始字节，核验 APK 只含这两个 x86_64 ELF、签名/包名、无权限/Activity/服务/接收器/Provider/queries，只含自身 Instrumentation，且没有 assets（不需下载 OCR 模型/视频）。不替换任何 OpenCV 版本。
 
## 独立运行原则
沿用已实际完成的 Android ART/KVM 方法（生产无关的 compact x86 workflow 6056c27c / 53161312180），但另建 `.github/workflows/opencv-android-art.yml` 与 `tools/android-opencv-probe`。只在此 workflow 文件写入或修改时触发（另可手动），不因日常源码 push 重复下载。标准 ubuntu-24.04 runner，先检查可写 /dev/kvm/空间，必要时安装已证实缺失的 Ubuntu 标准签名 libpulse0，安装官方 Android SDK35 default x86_64 rev2；验证 KVM installed/usable、JNI加载、ABI、SDK35 和实际 qemu；无软件/付费/ARM fallback，任何前置、下载、启动、安装或测试失败即失败。不在本地下载系统镜像或运行模拟器。
 
新建独立包 com.chesscoach.opencvdiagnostic.art，无 Activity/服务/权限；CI 临时复制项目，只拷当前生产 BitmapUtils.kt、RecPreprocessor.kt、RecognitionWidthPlan.kt、RecognitionChwPacking.java，另外稀疏 checkout 基线 4670fc611b3387200c17f1bc81d6c31be1f7a4c9，验证原 RecPreprocessor blob `5a42227c706a39f8ff07cf244646cde769350c81`，仅临时改名 LegacyRecPreprocessor（删除重复类型声明，不改逻辑）。独立 Instrumentation 不运行生产 APK、无用户图片或真实数据，结束清理，不发布 APK/artifact。总30分钟、下载/启动/安装/测试各有有界超时。
 
## 合成确定性 fixture（以下为预期计数而非已通过）
1. BitmapUtils：7×5 软件 opaque ARGB8888 sRGB（35像素，独立 getPixels 颜色 oracle），5×3 RGB565 可精确表示的端点颜色（15像素），7×5 alpha包含0/1/63/127/254/255（35像素），RGB/BGR 逐字节比较，opaque/RGB565 的 BGR→Bitmap roundtrip 共50像素，opaque PNG 内存压缩/解码35像素。Alpha 不把逻辑 straight RGB 当 stored premultiplied RGB：单独复制原 bitmap、调用明确 false 的 RGBA JNI reference，再手工 swizzle，比对 wrapper；原 source 在 wrapper 后不回收且像素不变。这不证明所有 alpha/color space 的语义。
2. 额外测试专用 opaque shortcut 审计：只有非 recycled、ARGB8888 软件配置、hasAlpha=false、sRGB fixture 才进入。直接 Utils.bitmapToMat(original,false) 的 RGBA 手工 swizzle 与现有 copy wrapper 和独立 opaque 颜色预期相等；确认 source 内容不变，主动 recycle 合成 Bitmap 后 direct Mat 的数据仍相等，验证该 fixture 内 ownership。RGB565/nonopaque fixture 明确拒绝 shortcut。**没有修改 BitmapUtils**，单线程合成 fixture 不证明多线程 source 生命周期、其他 Bitmap 配置/颜色空间或实际手机行为，不构成删掉 copy 的授权/速度证据。
3. 已归一化的48×32 CV_32FC3 synthetic 特殊位（±0、subnormal、NaN payload、±Inf）4608值，actual native split 与 RecognitionChwPacking.deinterleave 原始位相等。
4. 两块已知彩色端点 Bitmap（32×48与64×48→BGR），直接当前 RecPreprocessor 输出[2,3,48,64]，18,432个RGB NCHW float 原始位独立 oracle 为 ±1 或右补零（4,608个零），不只比较旧/新。
5. 与已有桌面全路径旧/新 harness 相同的12组，7直接、5fallback，包含 mixed widths/右补零，64/65、320/321边界，1280/3200，batch5，非连续 BGR ROI 与特殊 Float Mat，预期1,120,752个 shape/float位完全相等。
 
CI 只在唯一 Instrumentation code=-1、probe_status=PASS、严格7行固定报告（ABI/sdk/权限和全部 fixture 计数一致）时打印 `OPENCV_ANDROID_ART_X86_64_BITMAP_AND_CHW_PARITY PASS`。错误只返回匿名阶段及异常类型，不打印 raw Android log、截图、像素或识别文本。APK/ABI/权限/asset等前置不通过、漏报、重复、错数、超时均不算成功。
 
## 本地已核验证据
- 缓存 exact AAR SHA/x86_64 ELF 架构、两原生库 SHA/大小、无 assets、manifest、Utils Java 方法/默认 false 字节码。
- workflow YAML 解析、13 steps 全部 shell bash -n，4段内嵌 Python compile，独立 manifest 只有 application+instrumentation。
- 使用实际缓存 Quickbird classes.jar、当前生产 Kotlin/Java源码、固定旧源码和**手写最小 Android API stubs**，本地 Kotlin2.0.21/JVM17 语法/类型编译通过。stubs 不执行，不是官方 android.jar/AGP build/native/ART 通过。
- 独立报告解析器接受1个合成精确成功文本、拒绝10个缺失/重复/错误码/错误计数/ABI/ownership状态文本。
- 未下载/运行本地模拟器、未编译 Android APK、未实际执行 OpenCV x86 Android JNI；**独立 CI 待核对**。真实 ARM64 与手机性能完全未知，保留 CHW原边界、Bitmap copy、1500/1350ms门及指定手机包不变。

## 实际 Android x86_64 ART 执行结果（2027-01-02 中国时间）
09aa2e725fa8b7eadbb075613cc886b441180cfb / Actions 53163200231 / job164628226060 **SUCCESS**。独立APK SHA256 `0e832f456ebfcc19dc51ed3f5ce4d91f0e402411923944b00222593a68d91ab5`，签名/包名/0权限/0资产/2个固定x86_64 ELF验证成功。KVM12 verified usable，官方API35镜像实际启动、ADB安装和Instrumentation真实通过；7行匿名报告及 Android result -1 均已验证，最后真实输出 `OPENCV_ANDROID_ART_X86_64_BITMAP_AND_CHW_PARITY PASS`。

- Bitmap转换完全通过：opaque 35, RGB565 15, alpha参考 35, PNG 35, roundtrip 50；合成不透明sRGB软件源直接JNI 35像素证据与旧copy相同，source recycle后Mat仍持有正确值；alpha/RGB565不属于shortcut适用范围。由于样本有限且ARM Android未执行，不启用生产快捷路径，也不据此宣称性能收益。
- 原始CHW 4,608值split/direct位等；独立Oracle 18,432值（含右填零4,608、RGB端点位等）；实际当前/旧RecPreprocessor 12组（7直/5fallback），1,120,752浮点原始位及shape完全一致。
- 仅此隔离x86 ART的合成Bitmap/OpenCV JNI与预处理正确性，无性能计时（不得推断真机全屏提速），不发布APK、不接用户手机、没用游戏/录像或模型。生产及指定真机包仍不变。