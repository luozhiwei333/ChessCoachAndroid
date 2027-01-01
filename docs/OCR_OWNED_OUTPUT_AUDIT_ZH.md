# PP-OCRv6 Java 输出数组所有权核验（2027-01-01）
 
## 结论
现有 ORT SessionManager 对 detector/recognizer 的输出先调用 ONNX Runtime 的 `getFloatBuffer()`，再做一次 `duplicate / rewind / FloatArray / get` 全量拷贝。固定依赖为 onnxruntime-android 1.21.1。对应[官方固定版本 Java 源码](https://github.com/microsoft/onnxruntime/blob/v1.21.1/java/src/main/java/ai/onnxruntime/OnnxTensor.java)的 `getFloatBuffer()` 接口文档明确返回独立 copy，FLOAT 分支以 `FloatBuffer.allocate(buffer.capacity())` 创建 Java 堆缓冲，`put` native 数据并 `rewind`，不是 native 内存 view。另从 Maven 下载对应 Android AAR，实际 `classes.jar` 的 OnnxTensor.class SHA256 6ee82718ff9d934690b9d1c88300f33adf93091ef52c6f26a30be2a7547c35a8，javap FLOAT 分支25–45字节偏移直接核对 allocate、put、rewind、返回新本地缓冲。故仅在有数组、偏移为零、limit 等于数组长度时直接返回该完整拥有数组；其余仍使用原复制语义。旧代码总从 rewind 后的位置 0 开始至原 limit，故有意不以当前 position 截断。原 ORT result/输入 tensor 释放边界、输出 shape、全部浮点位、原识别模型、CTC、识别阈值和 1350/1500 ms 安全限制均不改变。不缓存跨帧、不放宽门槛、不改动作链。

## 本地验证
- Java 单元测试 `OwnedFloatBufferTest` 以 JUnit 4.13.2 真实执行 4/4 成功：完整 heap、非零 position、切片及偏移、较短 limit、只读和 direct；含 NaN payload/负零/阈值浮点位比较。
- 实际桌面 Java ORT 1.21.1 使用指定 APK 内与下载脚本 SHA256 一致的原 PP-OCRv6 rec 模型（5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634）；宽32/97（batch2）/191，核验972,920个浮点值，减少3,891,680字节第二次拷贝；原始位完全相同且关闭 native Result、下一次运行后旧拥有数组不变。使用 `tools/shop/ReplayOwnedOcrOutput.java` 可复验：
  ```sh
  javac -cp /path/to/onnxruntime-1.21.1.jar -d /tmp/ocr-test \
    app/src/main/java/com/paddle/ocr/engine/OwnedFloatBuffer.java \
    tools/shop/ReplayOwnedOcrOutput.java
  java -cp /tmp/ocr-test:/path/to/onnxruntime-1.21.1.jar \
    com.paddle.ocr.engine.ReplayOwnedOcrOutput app/src/main/assets/models/rec/inference.onnx
  ```
- 1280宽真实录像检测框回放（18359981046；11 帧、593框、546个等宽批、8299时间步、每步18,710类），原 dense output 累计621,097,160字节，即本改动在同一输入序列可避免约621MB的额外数组分配/拷贝（平均约56.5MB每帧、非最大活跃内存）。1600宽另外11帧623框、8556时间步的累计原输出为640,331,040字节。这是设备以外的输出形状统计，不是手机耗时或实际节省峰值内存结论。
- 尚需 Android CI 和真机常规识别耗时/发布率对照；不替换指定 0.4.30 (34) 测试包，不宣称已解决超时。后续若需更大减少 native-to-Java 输出，另有独立的 compact CTC 头离线研究，当前不集成模型图。
