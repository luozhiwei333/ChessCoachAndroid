# Android ARM64 紧凑 CTC 独立离线诊断（编译实验）

截至本次提交只建立独立编译验证路径，**未在手机/Android ART 上执行，也未发布、指定、替换或安装任何生产测试包**。0.4.30（34）、生产 `com.chesscoach`、原模型、1500ms 安全限制、1350ms 推理预算、动作及可信度门槛均不修改。

## 架构和隐私
- `tools/android-compact-probe/` 是完全独立的临时 Gradle 项目，AGP 8.7.3 / Kotlin 2.0.21 / Gradle 8.9 / JDK17 / compile,target,min SDK35 / arm64-v8a only，不被仓库根 settings 或生产 app 引用。CI 在 `RUNNER_TEMP` 复制该项目，使用不同包名 `com.chesscoach.ocrdiagnostic`、版本1.0-diagnostic、普通临时 debug 签名，不要求生产签名 secret，也没有网络、悬浮窗、游戏查询、屏幕捕获、无障碍、服务/receiver/provider 或其他权限。
- 固定官方 ORT Android 1.21.1 AAR SHA256 `30e594a4b9246fe3ca25768570e90f71e6d33ceb7b7dd72f92dcd7c267611d3f`；本地实查其中 ARM64 ELF 原生核心 `11ef853b751532dc827bd7799f557f9495e2ee7523b9b355753fc0344576bd5e`、JNI `f657216254a2f88fcbd89c5e73a2f7ae5a8145d092f8700951aedba8e4a60ef2`。CI 强制验证 APK 内原字节及 ELF64 e_machine=183。不是 Linux ARM64 桌面 JAR。
- 临时打包原识别模型 SHA `5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634`、配置 `ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1`、已审核图派生 explicit `35175e79de77849c096b1c8cfaffde04aab83c3d0d30548fbba8265899368410` / sum `19861a765c696e5600d77880d7a1ec339d2f7a53127f2c6c4169a7c00876f7a8`，真实字典 UTF8/base64 `f82a9e7f0e9d294123dcbf8bba5829c2c05642bb8d82fdc14b6d276cf5a4c80e`。派生图必须用此前经 x64/ARM64 验证的同一生成工具和固定 ONNX 版本现场生成，不能从其他来源取代。另有27个由合成模型生成工具产生的 fixture。包内32个文件均有 SHA256 manifest，运行时将它们拷入独立 app cache 并逐一验证，结束尽力清理。无输入录像或截图。
- CI 工作流只 assembleDebug、验签（非生产签名）、核包名/权限/组件/native ELF/资产字节；不启动模拟器/第三方设备服务，不上传 APK artifact、不发布 release、不安装，临时目录自动删除。

## 设备执行（待用户以后明确有时间）
独立诊断包需在获准后另行构建交付；运行时仅手动点“开始诊断”一次，重复执行互斥保护，保持界面等待，完成后手动选择“复制匿名报告”。Activity 仅运行内部线程，无后台服务。设备需 Android 15+、arm64 64-bit 进程（当前用户 Android16）。
- 先验证设备 64-bit ARM、权限请求为零、32个资产 SHA256。
- 执行原 27 个合成图的真实 JNI 读取测试，包含26畸形输出、3模型名、6非有限注入、6非法请求、2关闭 Result 后拒绝与两批解码 parity，旧结果在新推理/关闭 Session 后仍正确。
- 再用同一冻结的原模型、explicit/sum 图及四组确定性 [-1,1] CHW 合成输入 B/W=1/48、2/95、3/160、4/320；每个 batch 校验全量 dense finite/range，逐步首个 argmax、胜出概率原始位、旧 CTC 文本/置信度原始位、.85/.90门限与 Result/Session 关闭后快照的等价性。报告包含计数和阶段总耗时，仅在全部成功后 `RESULT=PASS`；任一步异常报告阶段及异常类型，不包含原始识别文本、截图、账号、设备型号、标识符、文件路径或异常消息。
- 这些耗时包括解包/验SHA、多个重复模型加载/合成图执行，不是单次 OCR 或实际游戏时延。真实手机 APK ABI/ART 证据只来自此独立设备测试，不代表商店识别准确率或购买/整局操作验证。即使诊断通过，也不得自动部署紧凑图或降低安全阈值。

## 实际编译及独立APK静态核验
7f3ddeb3 / 53157256797 / job164609563733 SUCCESS，独立Android项目assembleDebug成功，AAR与派生模型/字典摘要匹配。实际临时APK包名com.chesscoach.ocrdiagnostic、versionCode1/versionName1.0-diagnostic、SDK35、权限0、唯一Launcher、32文件摘要和两ARM64 ELF原生库摘要通过、临时debug签名验签成功。此临时APK SHA256 0e7a23cd0439bfd0ab5ada10a63513553fe0eb598a41a0ccc1ba851c8371a7de 已记录，执行=NOT_RUN；工作流已清理、未上传/安装/发布。若用户愿意测试才重建作为与生产独立的离线诊断，非单局识别、购买测试或指定0.4.30替换。
