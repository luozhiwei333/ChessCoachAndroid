# Android x86_64 原始 OCR 四线程默认自旋与关闭自旋离线对照（待 CI 执行）

前次两线程与四线程在 x86_64 两核模拟器的配对试验，8 个两线程调用累计 16 个 confidence 行位差，文本、框与 gate 未变，仍严格拒绝该配置。这个试验不变更生产 4 线程数量、不变更模型或数学配置，只检查是否有等待工作时自旋的竞争。

## 1.21.1 API 和范围

- [ORT 1.21.1 config keys](https://raw.githubusercontent.com/microsoft/onnxruntime/v1.21.1/include/onnxruntime/core/session/onnxruntime_session_options_config_keys.h#L97-L101)：`session.intra_op.allow_spinning` 受支持，默认 1，0 表示空闲工作线程阻塞等待。
- [ORT 1.21.1 inference_session.cc](https://raw.githubusercontent.com/microsoft/onnxruntime/v1.21.1/onnxruntime/core/session/inference_session.cc#L379-L448)：每 session 的 intra-op 线程池在创建时读该键，设置 allow_spinning；inter-op 仅在 ORT_PARALLEL 创建。现有生产未显式启用 parallel，因此不设置 inter-op，避免无关变量。
- [ORT 1.21.1 Java OrtSession.java](https://raw.githubusercontent.com/microsoft/onnxruntime/v1.21.1/java/src/main/java/ai/onnxruntime/OrtSession.java#L918-L931)：addConfigEntry 先执行 native JNI，成功后记录映射，getConfigEntries 可核验。CI 将另外核对已固定 SHA 的 Android AAR Java 字节码 javap 中这两个方法以及 x86_64 libonnxruntime.so 中的 NUL 结束配置键，随后通过实际 Android ART 编译/创建 det+rec sessions 检查接受配置。当前云端本地缓存已重置，本轮未下载 AAR，不能声称已执行这些 AAR 或 native 检查。

## 试验
复用以前全 OCR 及线程数探针的独立项目、相同已授权和 SHA 固定的三帧、29 SDK 文件闭包、原始 dense det/rec/字典、相同 1280×576 输入、同固定 AAR/native SHA、同 API35 x86_64 rev2 KVM 核数及原生产配置。只替换临时测试入口；在 Runner temp 精确路径中对 ORTSessionManager.kt 先校验 Git blob befa4d4a30942127b4ae8a4775f50b1187ec0abf，再在唯一 setIntraOpNumThreads 后加一行私有探针 hook。重复注入、不同版本和生产路径全部拒绝。baseline 不设置任何 key（验证空映射），candidate 只设上述 intra-op key 为 0（验证仅该键）。每个 engine 配置逻辑须恰好访问一次，随后同一 options 创建原本的 det 和 rec session；完成后重置测试状态。无新增运行时配置。

四个独立 block default/off/off/default，始终4线程；每个 block 独立初始化引擎、预热 f0 一次、配对 forward/reverse 三帧测量后释放，避免两个 profile 的线程池同时驻留。4 次预热、12 测量=16 次离线调用。共同 baseline 严格比较13次、自身 candidate重复比较5次；检测和识别每批 input shape、逐行有序文本、框坐标 float 原始 bit、confidence 原始 bit、.85/.90 gate、完整行计数全部一致才算通过。每次引擎加载后另单独验证 deterministic 已过期 guard 无 native 调用，共4次。保持1350ms生产推理预算、1500ms安全上限及全部门槛；仅孤立离线 runGuarded { null } 用于完成阶段观测，生产不改、绝不作为操作授权。

严格解析52条匿名报告，仅记录阶段原始耗时（包含分离 ORT input/native/output）、匿名 parity 计数，无统计推论、无原图/文本/坐标/APK 上载。完全拒绝不完整/畸形报告；合法差异计数保留但 CI 失败。只在已授权 archive 18359981046 的临时目录提取3张 SHA 固定 JPEG，不复制完整录像、不缓存构建数据、不发布 artifact；token actions:read 仅取该 archive；全部临时构建清理，独立 workflow 路径触发。

## 当前检查
本地 Python 注入在真实 reviewed manager blob 一次通过，重复与错误路径拒绝；YAML13步、全部 shell bash -n、Python heredoc 静态编译通过；解析器 1 完整成功、1 合法差异失败与11畸形输入全部符合预期（畸形无输出、无中位数）。本地缓存重置，未进行 Kotlin 编译、AAR 下载、模拟器/CI 运行；上述实际 API 检查与 native 验证由单独 CI 执行。若结果不严格逐位一致应保留负面证据；即使一致也仅限三帧两核 x86 模拟器，不代表 ARM/vivo 真机性能、时效达标或购买/整局自动化。
