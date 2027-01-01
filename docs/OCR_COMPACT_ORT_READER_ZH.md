# Compact CTC ORT Java 结果桥接（2027-01-01，离线候选）

新增 **test-only** Kotlin 读出器，独立实际 desktop Java JNI 工作流。不修改生产模型、调用链、动作或阈值，不部署紧凑图，不用录屏/模型资源；设备侧仍未验证。

- `OfflineCompactOrtReader.validateOutputNames` 检查 Session 全部输出名集合，避免仅请求子集后隐藏其他输出；`read` 检查 Result 正好 3 项并按精确名称查找，不依赖 iteration/index。拒绝 Sequence/Map 等非 OnnxTensor。
- 同时验证 TensorInfo Java type 与 native ONNX type（INT64 indices、FLOAT32 probability、INT64 sentinel；特别不允许 getFloatBuffer 的 FP16/BF16 自动转换）。在任何输出缓冲读取前检查矩阵 [B,T]、B 等于当前批 1..4、T 1..3200、相同概率 shape、flag [1]、各 getNumElements 与上限一致。先读 sentinel==1 再读 indices/probabilities，核确切 buffer position=0、limit=capacity=元素数。所有获胜索引范围、概率 finite 且 [0,1] 才读取成功；在关闭 native Result 前复制 Java 原始数组和字典，不保留 tensor/native buffer。交由既有 OfflineCompactCtcProtocol 严格解码，不能输出半批。compact 获胜值无法验证原类别总数或 flag 算法本身，expectedClasses 必须来自已认证模型及字典（固定实际模型 18710）；此候选可用小类别合成图测试。
- ORT 官方固定版本 1.21.1 `java/src/main/java/ai/onnxruntime/OnnxTensor.java` 中 getLongBuffer/getFloatBuffer 会复制到新分配的 heap buffer，TensorInfo.java 提供 type、onnxType、getNumElements 与 getShape；桥接测试再复制到自己的小数组以独立保存，仅属验证实现。源码：https://github.com/microsoft/onnxruntime/tree/v1.21.1/java/src/main/java/ai/onnxruntime 。Result/Session 由调用者关闭；不支持并发关闭。
- 合成图输出顺序故意设 flag/prob/index；动态 2×5×5 张量用严格 ArgMax、ReduceMax、全张量 NaN/Inf sentinel；另 26 个恶意格式/值小图（包括非 Tensor Sequence、错误名称/额外/缺失、INT32/FLOAT64/FLOAT16/flag类型错误、形状/步数上限、非法 flag/索引/概率）。Harness 只将读出器 IllegalArgumentException 作为预期拒绝；模型载入/推理失败不是 PASS。有效两次不同 batch 和旧 dense CTC 对照输出文字/置信度 raw bits，解码已关闭 Result/Session 和再次 JNI 推理后的保存快照；已关闭 Result 再读必须 IllegalStateException；另 6 个 request/dictionary 异常及 6 个实际 dense NaN/±Inf 注入位置。
- 本地执行器只读：用现有 Python ORT 1.21.1 在内存中实际生成、加载与运行全部 27 个 fixture 模型（valid 两次 finite/NaN 验证、26 个常量/sequence 模型）成功，日志 `PYTHON_FIXTURE_SANITY 1.21.1 {'dynamic_cases': 2, 'constant_or_sequence_cases': 26}`。此结果 **不代表** Kotlin/JVM 读出器或 native lifetime 已运行。本地 Kotlin 编译及 desktop Java JNI 未执行，独立 CI 待验证。

## 独立复现

`.github/workflows/compact-ctc-ort-bridge.yml` 为独立 desktop Linux x86-64/JDK17 工作流；固定 Maven Central ONNX Runtime desktop 1.21.1 JAR（官方 checksum SHA256 `d0404a7c1fcfa2b9adb83d1aa5a729d284fc526fc7a2c8d09c3ca668a8b5ac82`）和 JetBrains Kotlin 2.0.21 编译器 zip（发布 checksum SHA256 `0352c0a45bd22f80f6b26e485cd04da8047baa5de54865281fb9f89a4a7bcf2a`）；用 Python numpy1.26.4/onnx1.17.0/protobuf4.25.5 合成临时模型，编译实际 CTCDecoder、原 OfflineCompactCtcProtocol、此次 reader、独立 harness 后执行。预期单行日志 `COMPACT_ORT_BRIDGE native_fixture_rejects=26 model_name_rejects=3 nonfinite_dense_rejects=6 request_rejects=6 two_batch_bit_parity=true closed_results_rejected=2 decoded_after_result_session_close=true`。实际是否成功以 CI 为准，未在本地执行。无 Android ABI/ART/JNI、真机速度、实战识别/购买结论；1350/1500ms、只读隔离和指定真机包不变。

## Desktop Java JNI独立CI完成及ARM64拓展
93fcd80d / run53153950710 / job164599227157 SUCCESS，固定ORT JAR与Kotlin zip摘要核验，JDK17.0.21.1、Kotlin2.0.21实际编译。27模型均实际native Session/run；26结果拒绝、3模型名、6非有限dense注入、6参数拒绝全部通过，有效两批CTC raw bit parity、2闭合对象拒绝、关闭Result及Session后仍可严格解码独立快照全部通过。Android JVM CI 560/88成功，仅test-only。
固定Maven JAR内容本地实际核验了Linux aarch64的libonnxruntime.so SHA256 2dba27b484f8171f9fd39182230b4ace5f85401114d65a53c767ee924284806b 和libonnxruntime4j_jni.so SHA256 101a99d63d8a447f1e541dee20eb2ad1fb0ca197c6ff9958bdc8ee9acd214af5，ELF64 e_machine=183；以workflow固定hash为准。官方1.21.1加载器支持aarch64。新增同一synthetic harness双架构matrix，native uname、JVM os.arch、两ELF摘要/机器类型均验证；ARM实际CI待验。无需录像/真实模型，未更改运行时。
