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

## 实际 Android ART 结果（2027-01-02 中国时间）
ca74e9b40c91614f35cfbeb197c9e2f2b3ee0655 / 53168656933 / job164645444440 **SUCCESS**。实际固定原manager单处临时hook检查通过，独立APK SHA `1208b7cb3823075844788a5f9f6ee51bd93e10e3fcd74fa9899a5981ea044fea`，0权限/6资产，Android SDK35 x86 KVM真实安装执行。四个block都验证同4线程和指定配置，4过期guard0 native，16真实离线调用、18严格parity检查全部文字、box原位、confidence原位、gate、shape一致。实际最终成功标记 `FULL_OCR_SPIN_ANDROID_ART_X86_64 PASS runs=16 measured=12 parity_checks=18`。52行匿名结果保存于同目录 OCR_SPIN_ANDROID_ART_RESULT.txt。

实测每组已完成的离线全帧外部elapsed（毫秒；不含手机采集及线上发布，排除4次预热，按同一block相邻profile/同一帧配对）：

|配对帧|默认自旋|关闭自旋|默认−关闭|
|---|---:|---:|---:|
|f0 前组|3416|1330|2086|
|f1 前组|3922|1387|2535|
|f2 前组|2654|1175|1479|
|f2 后组|2612|1237|1375|
|f1 后组|3100|1372|1728|
|f0 后组|2874|1419|1455|

6/6配对同方向，默认elapsed中位2987ms、关闭1351ms，配对节省中位1603.5ms。识字native六个测量中位2016.5→936.5ms，实际两det/rec pool在同2核x86 emulator上等待自旋的CPU争用是可能因素；未直接测线程CPU/手机热、刷新负载或证明机制。默认本runner耗时明显大于上次全OCR x86回放，强调不同runner/宿主波动；同一次交错配对仅3帧×两重复，不能外推真机。候选6个原始elapsed均<1500ms（其中3个<1350ms），**测试是离线放行到完整结果，不含采集/线上判定，绝非真实1350/1500安全门或整局可用已验证**。与上次2线程置信位差拒绝不同，同4线程关闭自旋此次严格parity通过，因此将其作为优先实机诊断候选，而不是改变默认生产设置或指定安装包。先补独立ARM Linux同线程数正确性筛查（若原生runner可用）并等待用户有空验证Android ARM/vivo。