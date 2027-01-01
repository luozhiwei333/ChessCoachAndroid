# Fused greedy CTC 解码离线对照（2027-01-01）

**结论：不改运行时 CTCDecoder。** 本次仅保存测试候选及负面性能证据。基线 4ce24c28f 的当前 CTCDecoder.kt blob `feb56d005c20562e101246b642c43453e4102ecf`。不改模型、输出格式、阈值、1350/1500ms门、只读隔离或指定真机包。

## 方法
现有 decode 先逐时间步扫 18,710 类，保存 indices IntArray、probs FloatArray，再去 blank/连续重复、跳过无字典映射、用 List<Float>.average() 求置信度。测试候选 OfflineFusedCtcDecoder 在每次赢家扫描后立即作同样的 blank/重复/无字典行为，之前 index 每步更新（包括 blank 或越界字典），严格 `>` 保留首个同值类；同顺序 Double sum、计数平均再转 Float，去掉中间数组与盒装 list。持有旧行为：首位 NaN 让 blank 保留，其他 NaN/-Inf 可被忽略，+Inf 可形成置信度+Inf；不在此性能实验改安全语义。对于普通固定字典、实际 shape 和 dense 输出，目标位级一致；额外抽查异常 shape/短数组的异常类别（负时间步在非空 batch 仍抛 NegativeArraySizeException），不保证巨大畸形 shape 的资源耗尽行为。

## 验证
- 实际 Kotlin 2.0.21、JVM target17，同当前 baseline CTCDecoder.kt 一起编译。确定性 12,008 项（全部3类行的特殊 float 组合、重复/blank、短/空字典、空字符/Unicode、6000个随机有限与 NaN/Inf/±0 float raw bits 张量、代表性畸形 shape）共21,080条合法输出，文本、Float confidence 原始位、.85/.90门全部一致，抽样异常类别一致。两次独立 JVM 进程复验。
- 真录像 18359981046（固定 SHA）、原 det/rec/config 模型及实际原识别框，沿当前16看框/600k raw/4等宽批。Python ORT 1.21.1 实际 dense FP32 输出，以 stdin big-endian raw bits 流给 Kotlin 子进程，未将原图/张量/OCR文本写文件或输出。真实 22 次帧回放均全框保留，Kotlin旧/新文本及置信位、.85/.90门全部一致：
|宽度|帧|批|原框/行|时间步|dense float 数|
|---|---:|---:|---:|---:|---:|
|1280|11|546|593|8299|155274290|
|1600|11|575|623|8556|160082760|

合计1216条真实检测文本行，315,357,050 个原 dense float 值；是真实同一局离线数据及桌面 Java 对照，不是物理设备或实战识别成功率。

## CPU/分配结果
两次独立 HotSpot JVM，实际原/Candidate Kotlin 解码，合成 dense [B,T,C] C=18710，B=1/2/4 T=4/16/40/128/400，各21次交错轮次、热化。典型宽度较小，本表还包含上界压力形状。用 ThreadMXBean 计每次 Java allocation（包括最终输出 strings/list；不含已经持有的 dense array），不测模型移动端延迟。选取代表性时间中位数（微秒）及每调用分配：
|B,T|首次 old→fused µs|再次 old→fused µs|old→fused allocation B|
|---|---:|---:|---:|
|1,4|30.12→31.14|40.39→31.93|380→228|
|1,16|152.05→134.57|130.25→129.29|624→312|
|2,40|811.86→706.70|710.54→657.78|2456→760|
|2,128|3655.81→3634.74|2581.32→3160.67|7568→1968|
|4,40|1991.89→2404.48|1588.29→1534.46|4840→1448|
|4,128|9650.63→10292.21|6951.77→6631.43|15160→3960|
|4,400|29817.07→29938.90|29194.59→29351.40|44528→13168|

第一次 10/15、第二次12/15 中位数改善，但反向形状和负荷波动明显，B4/T400两次略慢，p90亦非稳定改善。大类 argmax 扫描不变。虽然中间分配可减少，实际常见 B1/T16 少312 B，相对单批 dense 输出约1.20MB 极小；真实1280/1600的时间步数组本身仅累计 66,392 / 68,448 B（不含数组 header 与盒装 list），远小于此前大输出拷贝。基于重复测量，无可靠可观延迟收益，不把此复杂度或边缘语义风险引入 APK。不宣称手机耗时改善。
 
## 复现
在仓库根目录，当前生产解析器保持基线不变：
```sh
git hash-object app/src/main/java/com/paddle/ocr/postprocess/CTCDecoder.kt
# 预期 feb56d005c20562e101246b642c43453e4102ecf
mkdir -p /tmp/fused-check
kotlinc -jvm-target 17 -d /tmp/fused-check \
  app/src/main/java/com/paddle/ocr/postprocess/CTCDecoder.kt \
  tools/shop/OfflineFusedCtcDecoder.kt tools/shop/ReplayFusedCtc.kt
export KOTLIN_STDLIB=/path/to/kotlin-stdlib-2.0.21.jar
java -Xms256m -Xmx768m -cp "/tmp/fused-check:$KOTLIN_STDLIB" com.paddle.ocr.postprocess.ReplayFusedCtcKt
# 此前固定模型与录像依赖已具备时，只流式比较、不保存识别内容：
python3 tools/shop/stream_fused_ctc_real.py /path/to/18359981046.zip \
  --java-classpath "/tmp/fused-check:$KOTLIN_STDLIB"
```
没有运行时源改动，不新建 Android APK，CI只需按上层提交规则核验文档/离线工具，不需要另跑昂贵录像工作流。
