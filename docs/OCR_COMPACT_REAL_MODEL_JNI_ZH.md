# 原PP-OCRv6识别模型的紧凑CTC Java JNI对照（离线）
 
仅test/runtime-independent验证。上一独立合成reader矩阵在Linux x64与Linux ARM64均通过；本实验增加真实固定识别模型进入实际desktop ORT Java路径，不使用用户录屏、图片或其他隐私输入，不部署新模型。
 
- `tools/shop/prepare_real_compact_ort_models.py` 只在runner临时路径验证原rec模型5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634与配置ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1，固定3×48通道/高度、字典18710类别含blank。调用既有审计的compact显式finite/sum图生成函数，不修改任何原权重、Softmax或生产资产；图和字典临时生成，流程完成即删除。
- 使用4组确定性归一化CHW合成纹理输入（batch/width 1/48,2/95,3/160,4/320），范围[-1,1]，非真实OCR正确率样本。实际本地Python ORT1.21.1原识别模型+两派生图均成功，时间步形状分别1×6,2×12,3×20,4×40，共250步，全部获胜索引和最大float原始位同、全有限且概率范围合法、两flag=1。
- 独立Java harness在base输出全张量检查有限[0,1]和实际旧CTCDecoder、逐位保存所有winner（含blank/repeat）；派生explicit/sum与OfflineCompactOrtReader严格核名/类型/形状/flag/独立size/index/prob，再检查winner位、旧CTC文字和Float置信位、.85/.90阈值；两图各4次关闭Result后拒读，覆盖输入Mat/Buffer内容已覆盖且下次JNI推理、Session关闭后快照仍有效。仅test-only新增非变异winner比较方法，不暴露内部数组。
- Workflow `.github/workflows/compact-ctc-real-model-jni.yml` 免费标准公开库Linux x64与ARM64 matrix，固定ORT1.21.1 Jar/ELF/机器类型SHA与Kotlin2.0.21 compiler，原rec/config固定公开资源和SHA，不下载录像或其他模型。所有合成输出文本不打印、只打印计数和校验。Kotlin/Java JNI本地未执行（只读执行器），CI待查。Desktop CPU架构结果不能替代Android ABI、ART、JNI、实际设备性能或真实识别/购买验证。
 
## 复现
将已固定原识别inference.onnx/inference.yml放到临时目录；用前一finite replay的固定Python依赖执行 `python3 tools/shop/prepare_real_compact_ort_models.py /path/to/tmp`。用JDK17+Kotlin2.0.21和固定ORT1.21.1 JAR编译 CTCDecoder.kt、OfflineCompactCtcProtocol.kt、OfflineCompactOrtReader.kt 和 ReplayRealCompactOrtReader.kt，执行ReplayRealCompactOrtReaderKt临时目录。详细命令见CI。保持原1350/1500ms、所有置信度与只读隔离，指定测试包79e401c2不变。

## 双架构原模型实际Java JNI复验
 af613527 / run53156211147，x64 job164606270775、ARM64 job164606271210均SUCCESS，架构与ELF/hash核验。两架构临时explicit图SHA 35175e79de77849c096b1c8cfaffde04aab83c3d0d30548fbba8265899368410，sum图SHA 19861a765c696e5600d77880d7a1ec339d2f7a53127f2c6c4169a7c00876f7a8 一致；各架构4组10行250步、原输出18,710,000→每派生图3032 bytes，赢家概率/索引、旧CTC文字置信位与门槛变动0，8已关闭Result拒绝，Session关闭后快照有效。仅人工合成输入下本架构密集/compact精确对照，真人画面准确率及实际Android手机性能仍未知，不部署。
