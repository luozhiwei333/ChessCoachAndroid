# 独立 x86_64 Android ART 模拟器诊断（待评审执行）

**新增独立离线 CI，不修改生产 Gradle、默认 APK、模型、操作或安全门。没有运行模拟器、用户手机测试或真机安装。** ARM64 诊断编译路径与原 Gradle 配置不变；仅把原独立诊断的资产校验和两个 replay 移至共享 `ProbeRunner`，ARM UI 仍要求 arm64-v8a 且手动启动。X86 CI 仅临时改写复制项目包名为 `com.chesscoach.ocrdiagnostic.art`，ABI 为 x86_64，并用无 Activity 的 platform Instrumentation manifest 代替 UI manifest。无 AndroidX 测试依赖，不运行任何用户或第三方 App，也无游戏、屏幕、截图、手势、网络、无障碍、账号或额外权限。

## 可行性和可核实来源
- [GitHub 标准 runner 说明](https://docs.github.com/en/actions/reference/runners/github-hosted-runners) 确认公开仓库标准 Ubuntu x64 runner 免费提供 Android SDK 硬件加速；公开标准 `ubuntu-24.04` 为4CPU、16GB RAM、14GB SSD。[GitHub 概念说明](https://docs.github.com/en/actions/concepts/runners/github-hosted-runners) 同时提醒 nested virtualization 通常不受官方支持，不能保证每个实例有 KVM。先验证实际 `/dev/kvm` 可写与发行版 `emulator -accel-check`，若无 KVM、空间不足、官方 SDK 下载/许可失败、启动超时或实际 JNI 失败，工作流失败（未测试通过），**不自动改用软件 CPU 模拟、付费或 ARM runner**。
- [Android 官方 VM 加速](https://developer.android.com/studio/run/emulator-acceleration)、[命令行启动](https://developer.android.com/studio/run/emulator-commandline)、[AVD 管理](https://developer.android.com/tools/avdmanager)、[Instrumentation](https://developer.android.com/reference/android/app/Instrumentation) 支持 KVM 原生 x86_64 模拟器、无窗模式、官方系统镜像和 Instrumentation 生命周期。CI 指定 Android SDK35 AOSP default x86_64（无 Play/GMS），官方轻量[包目录元数据](https://dl.google.com/android/repository/sys-img/android/sys-img2-1.xml) 已实际读取，rev2，压缩包782,404,023 bytes，SHA1 `2d857d170c0d1b827149565da34b3383e5306f7f`；只下载该官方镜像一次（review 后），SDK manager 按目录校验，安装后再次确认 rev2。当前仅查元数据，未下载系统镜像。官方 emulator 以标准 SDK manager 安装并记录版本。
- 已实际获取官方 Maven ORT Android1.21.1 AAR，共27,944,395 bytes、SHA256 `30e594a4b9246fe3ca25768570e90f71e6d33ceb7b7dd72f92dcd7c267611d3f`；其中 ARM64 以往已确认，本次新确认 x86_64 ELF64 little endian e_machine=62：
  - `jni/x86_64/libonnxruntime.so` 21,420,512 bytes，`66032672c3f62a42c6345e5cf3931c88e3cf9443ba104fee5370e8e3f6640ca8`。
  - `jni/x86_64/libonnxruntime4j_jni.so` 90,712 bytes，`cc9fc0591222fc5c90a07ef055d7bacde08e62c49a5ec9e629be2c6b535cf94b`。
  - CI 检查 AAR 及 APK 内两个原生库 SHA，ABI，32个固定模型/字典和合成图资产，包名、无权限和无 Activity/服务/receiver/provider/query，且只有一个指向自身包的 Instrumentation 组件。

## 运行与通过标准
工作流 `.github/workflows/compact-ctc-android-art.yml` 单独执行，review 后初次写入或修改该工作流的 push 才触发；支持手动调度（GitHub 要求在默认分支登记该工作流才能保证手动调度），不因其他源码日常提交自动重复下载。总30分钟、SDK下载10分钟、启动240秒、安装90秒、Instrumentation 4分钟上限。特定 `emulator-5554`、验证 qemu、SDK35、ABI x86_64；仅安装独立 APK，无额外权限、无外部设备服务、无APK/artifact发布。所有临时文件和进程结束自动清理。原 ARM64 compile-only 工作流不变。

Instrumentation 直接调用同一个 `ProbeRunner`，执行两套真实 Java/Android JNI replay，输入全部为合成模式：
1. 27个合成 fixture（26畸形输出拒绝、3模型输出名称拒绝、6非有限输入拒绝、6非法请求拒绝、2关闭Result拒绝、两批首位最大/重复/blank/置信度原始位以及关闭 Session 后的持久快照）。
2. 原固定PP-OCRv6 recognition + explicit/sum 两种哨兵图，4组确定性 CHW、10行、250步、每种原18710000B→compact3032B，两种模式全部赢家原始位、CTC文本/置信度/.85/.90门槛零变化，关闭Result拒绝8次，关闭 Session 后快照依旧等价。
3. ADB Instrumentation 必须给出唯一成功码 -1、`probe_status=PASS`、9个精确报告字段，固定计数、零差异、ABI及权限/资产哈希均符合预期，最后输出 `ANDROID_ART_X86_64_SYNTHETIC_AND_REAL_PARITY PASS`。任何缺失、重复、异常计数/字段、退出码、运行/启动超时、资产/ABI/权限不合格不算通过。不会打印 raw logcat/完整运行日志/识别文本/异常消息。阶段耗时仅诊断总时长。

## 已执行及局限
本地仅执行官方 AAR SHA/ELF 和系统镜像目录元数据检查；已对候选 YAML 的11个 step、所有 shell `bash -n`、3个内嵌 Python 代码 compile 通过，验证最终报告解析器接受1个合法合成输出及拒绝10个改动/缺失输出（非真实 ART 调用）。本地未下载 SDK、未编译 APK、未启动 Android 模拟器，须等待独立 CI 实际成功。即使通过，也只证明 **x86_64 Android ART+JNI 环境** 中同一固定模型、合成输入和快照生命周期，不等价于 ARM64 Android ABI/真实设备模型、性能、内存、热管理、1500ms/1350ms 安全预算、商店/游戏操作或跨架构输出一致性。仍不得部署或指定紧凑模型，不修改原0.4.30真机测试包。

## 首次实际CI（失败未执行）及唯一针对性修正
1ad50933 / 53160910005 / job164621014850：KVM device/磁盘前置通过，x86_64 APK实际编译、签名、包名、0权限、32资产及2个ELF校验通过，SHA256 `dffd5b918d5f4f7ab641962d839ce743ba64c7ff0421218ca9127b5c8296a859`；官方系统镜像已安装，四项属性确认SDK35/default/x86_64/rev2。`emulator -version` 启动宿主qemu时缺少 `libpulse.so.0`（exit127），还未到加速检查、启动或Instrumentation，**ART未运行**。同一提交ARM诊断重新编译独立CI 53160909929/job164621014414 成功，SHA256 `d15df5128f3f8519e6873dded282c401d7a56679aca8399d54953cf112330ca9`，仍未执行。官方 [Ubuntu 24.04 libpulse0 文件目录](https://packages.ubuntu.com/noble-updates/amd64/libpulse0/filelist) 证明该宿主库属于 `libpulse0`，仅在缺失时通过标准已签名 apt 安装此客户端库（不启用音频、无新增设备权限），保留 no-audio、KVM严门和无软件/付费回退。等待这一次修正后重新CI结果，不能宣布Android ART成功。

## 第二次实际 Android ART 成功（2027-01-01 中国时间）
6056c27c9f730644ecb4690e003e1116eaf63992 / Actions 53161312180 / job164622288346 **SUCCESS**。x86独立APK SHA256 `1a15d07407ffede9d0009dd5a366a411d4cb0ebeeb265ebb9cd6fc25f260e296`；宿主库修正后 emulator 37.3.10.0 build16970787，KVM v12 installed and usable，实际启动API35官方rev2、ADB安装且Instrumentation成功。实际日志9行均经过严格解析及 Android result code -1，最后 `ANDROID_ART_X86_64_SYNTHETIC_AND_REAL_PARITY PASS`。匿名证据：

- Android ART SDK35，ORT1.21.1，ABI x86_64、权限0，32资产SHA全过。
- 26 native fixture、3 model-name、6 nonfinite dense、6 request全部拒绝；two-batch bit parity=true，2 closed result拒绝，session/result关闭后解码仍正确。
- 真实固定rec模型使用合成输入4 cases / 10 lines / 250 steps，2种紧凑模式，dense18,710,000 bytes 相比每种紧凑3,032 bytes；winner bits和CTC文本/置信门 mismatch均0，关闭后8次拒绝、资源关闭后结果正确。合成fixture诊断34ms，真实模型段1161ms，含资产验证和整体2282ms，仅该x86模拟器诊断、一组有限输入，不是手机游戏OCR、性能对比或全帧达标结果。
- 该次未上传/发布APK、不使用用户手机。ARM64仍只有编译/桌面Linux ARM JNI正确性；不能把x86 ART通过当Android ARM64物理机证明。紧凑图仍未进入生产，也不能降低置信或截止保护。
