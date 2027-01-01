# PP-OCRv6 归一化后 CHW 拷贝优化（2027-01-01）

## 决策与范围
只在重复桌面实验显示收益的保守子集修改 **最后的 CHW 布局拷贝**：batch=1 且宽≤64，或 batch=2..4 且宽≤320（正宽）。其余仍使用以前的 OpenCV Core.split、每通道 FloatArray 与 arraycopy；不改模型、颜色、线性缩放、归一化、小宽度原右补零、分组、识别阈值及1350/1500ms限制。
 
直接路径对每个已补零的 48×maxW CV_32FC3 Mat 一次 `get(0,0,float[])`，确认确切全长度**字节数**，按RGB通道顺序逐 float 复制到最终 NCHW 的正确批次偏移（没有浮点运算）；每批只分配一份 interleaved scratch，最大184,320 bytes。若类型/形状/长度异常抛错而不是返回半个张量。原 split fallback 也检查三通道/完整读取，分配/读取异常均释放当前和未处理的 padded Mat，native split 通道 finally 释放。此前的颜色、缩放、归一化和 pad 代码不变。
 
此补丁仅是待完整 Android CI 验证的候选（桌面 OpenCV JNI 已复现）；指定手机包仍 79e401c2/18389913366，未获得手机耗时/购买证据。不承诺解决全屏超时。

## 固定版本 API 核验
- 项目 Android 依赖 com.quickbirdstudios:opencv:4.5.3.0。在 Maven Central 获取该 exact AAR，SHA256 `5736e3c7a23153478b62c60937fd5224eee267c59e077c053957d90c6736469e`；classes.jar 中 org/opencv/core/Mat.class SHA256 `4413e682c20599b574b6d2219ce1e202c48d3f8ca8ec6f9b75f5fc889d286597`。javap 核验 get(int,int,float[]) 先检查通道整除与 CV_32F，再调用 nGetF(nativeObj,row,col,data.length,data)。
- OpenCV 官方 [4.5.3 Java Mat 源码](https://github.com/opencv/opencv/blob/4.5.3/modules/core/misc/java/src/java/core%2BMat.java) 与 [JNI Mat.cpp](https://github.com/opencv/opencv/blob/4.5.3/modules/java/generator/src/cpp/Mat.cpp)：nGetF→java_mat_get→mat_get→mat_copy_data，count×sizeof(T) 限于剩余字节后 memcpy（连续或逐块）且返回实际**字节数**。故使用 count×Float.SIZE_BYTES 校验，不拿元素个数当字节数。
- 桌面实际 JNI 使用 org.openpnp:opencv:4.5.3-4（OpenCV Core.VERSION=4.5.3）。JAR SHA256 `5d152f94460d4f41711b57f9bb01c6684b63351d818c74d088793885d6ed88d5`。桌面与 Android Mat.class 二进制不是同个产物，应区分；Android 仅核验上述固定 API/源码契约，未运行 Android ARM native。

## 位级回归
- JUnit 4.13.2 helper 4/4：保守路径边界、每通道/批次偏移、±0/NaN payload/Inf/subnormal bit、scratch 重用以及非法长度/偏移在写入前拒绝。
- 实际桌面 OpenCV 4.5.3 JNI 两轮独立 32、64、97、191、320、640、1280、3200 宽 × batch1/2/4；每轮热化前后分别 5,870,592 随机/特例原始 float 位均相等（包含 signaling/quiet NaN payload、±0、±Inf、subnormal）。另 batch3 各小宽度32/64/97/191/320两轮，热化前后分别304,128位均相等。真实 OpenCV cvtColor/resize/divide/subtract/右补零 82,512 位及 stride ROI 27,936 位亦完全一致。
- 使用 Kotlin 2.0.21/jvm17 实际编译此次 RecPreprocessor 与基线 4670fc611b3387200c17f1bc81d6c31be1f7a4c9 的原 RecPreprocessor（原文件 blob 5a42227c706a39f8ff07cf244646cde769350c81）改名 LegacyRecPreprocessor，在 OpenCV 4.5.3 JNI 实跑 12 组：7 直接、5 fallback、共1,120,752输出 float 位及 shape 完全相等。包含 mixed-width padding、宽度边界64/65、320/321、更宽1280/3200、batch5、非连续 BGR ROI、特例 float 输入。
 
## CPU / 内存依据（不是手机耗时）
桌面实际 OpenCV JNI，包含最终数组和必要 scratch 的分配，Java ThreadMXBean measured allocated bytes。两轮独立，形状各 31 次交错处理（大宽度15次），单个 batch 时间中位数微秒：
|宽、batch|首次 split→直接|重复 split→直接|说明|
|---|---:|---:|---|
|32,1|14.52→6.92|8.13→5.78|两次中位数及p90均改善|
|64,1|15.00→12.46|15.97→14.27|同上|
|97,2|41.74→33.13|42.14→33.47|小批量|
|191,2|70.83→63.09|71.38→60.54|小批量|
|191,3|136.61→101.12|131.25→91.18|单独两轮 batch3|
|320,4|406.07→330.06|349.05→234.65|小批量|
|191,1|38.52→36.21|32.70→35.68|回退，重复有退化|
|1280,2|1150.76→803.41|960.25→1634.08|回退，波动大|
|3200,1|1972.16→2756.52|1870.62→1044.15|回退，变化不稳|

小宽 batch2/3/4 中位数两轮均改善，个别 p90 有波动；大宽和更长单条可能反向，不扩大。实际 Java allocation（含最终输出）例如 width320,batch4 1,476,400→921,632 bytes；batch2 738,208→552,992；batch3 1,107,304→737,312。大体约25%/33%/37.5%减少（batch2/3/4），batch1仅少包装/分配次数及 native split，不假定峰值内存或设备提速。
 
复用固定原录像18359981046、原1088真实检测、原裁剪、当前16看框/600k/4等宽分组的22次同局真实帧回放，统计实际形状，不作OCR成功率结论：
|宽|符合路径的批 / 全部批|符合路径的框 / 全框|观察最大归一化宽|可避免 channel heap float 元素累计 byte|不再分配 native split 通道逻辑累计 byte|
|---|---|---|---:|---:|---:|
|1280|165 / 546|212 / 593|677|2275776|7736832|
|1600|179 / 575|227 / 623|607|2487744|8637120|

约30%批/36%框覆盖，实际所有多行等宽批符合上限320。累计堆 scratch 只按 `(batch-1)*3*48*width*4` 统计，不含包装/GC差；native 值是逐拆分 Mat 的逻辑大小，不代表实际 JNI 峰值。手机端有待专门计时；不要外推桌面微秒和全部识字耗时。

## 复现命令
仓库根目录，用 JDK17+，桌面 OpenCV JAR（上述 SHA），Kotlin 2.0.21 及其标准库。Android CI 常规 testDebugUnitTest 会跑 helper 的4项 JVM 测试；桌面 JNI工具独立执行（不把桌面 JAR 引入 Android）。
```sh
export OPENCV=/path/to/opencv-4.5.3-4.jar
export KOTLIN_STDLIB=/path/to/kotlin-stdlib-2.0.21.jar
mkdir -p /tmp/chw-check
javac -cp "$OPENCV" -d /tmp/chw-check \
  app/src/main/java/com/paddle/ocr/preprocess/RecognitionChwPacking.java tools/shop/ReplayRecognitionChw.java
java -Xms384m -Xmx768m -cp "/tmp/chw-check:$OPENCV" com.paddle.ocr.preprocess.ReplayRecognitionChw
java -Xms384m -Xmx768m -cp "/tmp/chw-check:$OPENCV" com.paddle.ocr.preprocess.ReplayRecognitionChw --batch3
git show 4670fc611b3387200c17f1bc81d6c31be1f7a4c9:app/src/main/java/com/paddle/ocr/preprocess/RecPreprocessor.kt >/tmp/chw-check/original.kt
python3 - <<'PY'
import re,pathlib
p=pathlib.Path('/tmp/chw-check/original.kt')
s=re.sub(r'data class RecPreprocessResult\([\s\S]*?\n\)\n\n','',p.read_text(),count=1)
s=s.replace('object RecPreprocessor {','object LegacyRecPreprocessor {')
p.with_name('LegacyRecPreprocessor.kt').write_text(s)
PY
kotlinc -jvm-target 17 -classpath "/tmp/chw-check:$OPENCV" -d /tmp/chw-check \
  app/src/main/java/com/paddle/ocr/preprocess/RecognitionWidthPlan.kt \
  app/src/main/java/com/paddle/ocr/preprocess/RecPreprocessor.kt \
  /tmp/chw-check/LegacyRecPreprocessor.kt tools/shop/ReplayRecognitionPreprocess.kt
java -cp "/tmp/chw-check:$OPENCV:$KOTLIN_STDLIB" com.paddle.ocr.preprocess.ReplayRecognitionPreprocessKt
# 同此前固定模型/录屏依赖已备好时（只输出计数）
python3 tools/shop/score_chw_candidate_coverage.py /path/to/18359981046.zip
```

## Android CI 与进一步 ARM64 JNI 证据
24acc4c5 / 53153166356 / job164596749684 SUCCESS，560 JVM、88 Python、固定签名，artifact 18407470984。新增独立 Linux ARM64 workflow，OpenPnP固定JAR的 `nu/pattern/opencv/linux/ARMv8/libopencv_java453.so` 为ELF64 LE/EM_AARCH64=183、25,761,864 bytes、SHA256 c21063a28b6a79522fa12a488d337b8c80e899ece4c42fa725a79736b073dc35，加载器架构映射aarch64/arm64均到ARMv8。11个Maven JAR固定SHA，另精确旧源码commit/blob，真实Java JNI专用基准、batch3、JUnit及实际新旧Kotlin完整预处理对照。标准免费公开仓库ARM runner，未使用原录像或其他私有数据。YAML和shell语法已检查，独立ARM CI待验，仍非Android/ART真机。

## 原生 Linux ARM64 JNI 完整复验
 d7081787 / 53153567898 / job 164598009177 SUCCESS。固定OpenCV4.5.3 AArch64 ELF和11依赖SHA通过，实际JVM/OpenCV JNI，JUnit 4/4，82,512归一化/补零位、27,936非连续ROI位、5,870,592特例位热化前后一致，batch3另304,128位前后一致。完整原Kotlin/新Kotlin12例（7直/5回退）1,120,752位/shape全部相同。小尺寸ARM中位微秒：32×1 9.03→3.74，64×1 9.49→5.81，191×2 43.55→33.88，191×3 61.72→47.43，320×4 148.49→106.35；包含最终数组，320×4分配1476400→921632B。较大或部分p90仍有波动，保持原保守门，不外推Android耗时。
