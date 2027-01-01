# Compact CTC 头离线试验（2027-01-01）
 
仅研究原始 PP-OCRv6 ONNX Softmax 输出的传输/后处理开销，不改 APK、模型资产或运行时。固定识别模型 SHA256 5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634；识别模型输出为动态 `[B,T,18710]` float32。Java 当前完整输出每时间步 74,840 字节；greedy CTC 仅需要该时间步的 first argmax 和原概率最大值。

## 方法与完整性
- 检查原模型/配置/检测模型 SHA、opset 11、唯一 float32 三维输出、18710类、原输出确由 Softmax 产生。只追加 ONNX ArgMax（opset11 默认同值选首）与 ReduceMax 两节点，替换 public outputs；不改原节点、权重或 Softmax。内存中临时图经 onnx.checker；不产生模型文件。
- 逐时间步比较全输出 argmax 和 compact index，以及最大 float32 概率的原始位；全数据检查 finite，否则实验失败。CTC 字符串、重复/blank 折叠后置信度、.85/.90 门及独立标注字段全部比较，不只看最终标签。人工构造 5 时间步同值、连续重复及 blank 的一行也完全一致。未来若部署，必须明确处理非有限值（只看最大值未必能代替整张量有限性检查）、Android 模型导出和实际运行时间；当前不部署。
- 用已有原画质归档18359981046（SHA256 097fbbea4f3e8b73872258caacfded5fba4c038f1507e49f51bb12e420931edc），同一9开店/2闭店标注帧，在1280/1600宽分别真实检测，原透视框、1088检测尺寸、等宽16看框/4条batch、600k原裁剪像素限制，未裁掉任何框。Python/OpenCV近似复刻Android，不是Android引擎的逐像素证明。仅输出汇总数据，不保存图、实际OCR文本或模型。

## 本地实跑（Python ORT CPU 1.21.1, OpenCV 4.10.0.84, ONNX 1.17.0, 4 threads）
|宽度|帧/检测框|批次|时间步|原输出字节|紧凑输出字节|dtype位/索引/CTC文本/置信/两阈值变化|
|---|---:|---:|---:|---:|---:|---|
|1280|11/593|546|8299|621097160|99588|全0|
|1600|11/623|575|8556|640331040|102672|全0|

每步输出由74,840字节变为12字节（INT64 index+FLOAT32 probability），约6,237倍缩减；不代表模型内部Softmax计算量或端到端延迟减少同样比例。独立标注字段旧新一致：1280回合9/11、金币8/9、经验按钮9/9、名称8/11、价格2/11；1600回合10/11、金币7/9、经验按钮9/9、名称8/11、价格3/11；两分辨率闭店已知商店名称高置信误候选0。基线全屏字段仍有大量未知，不得据此作购买证据。

桌面并行任务负载很高，累计11帧每宽原 native ORT run→compact native ORT run 为56.26→55.66秒、57.81→56.74秒（不含每新 shape 预热与后处理）；Python CTC 后处理396→145ms、370→39ms。未证明手机OCR加速，原Softmax与大分类投影仍计算，需后续独立控负载和实际 Android 计时。主要收益候选是避免大体积概率张量传输/JVM GC，不能调整1350/1500ms门限。

## 复现
正常仓库根目录执行：
```sh
bash scripts/download_ppocrv6_models.sh
python3 -m pip install numpy==1.26.4 opencv-python-headless==4.10.0.84 onnxruntime==1.21.1 onnx==1.17.0 PyYAML==6.0.2 'Pillow>=10,<12'
python3 tools/shop/score_full_frame_compact_ctc.py /path/to/18359981046.zip
```
独立 workflow `.github/workflows/compact-ctc-replay.yml`使用固定归档、模型 SHA 和 CPU，CI需另行核对。可通过`--sweep`扩展原归档1280全部窗口，未执行该扩展。

## 独立 CI 复验（2027-01-01）
- a0030a7b / 53148809395 / job 164583061162 SUCCESS。5步合成 + 22帧、1216框完整覆盖；1280及1600的所有 16855 时间步（8299+8556），索引、float概率位、CTC文本/置信度、门槛、各字段统计均无变化（以日志计数为准）。大小与本地完全同值：621097160→99588、640331040→102672 bytes。
- 4线程GitHub CPU ORT累计1280 11.076→10.891s、1600 10.903→11.019s，Python CTC 58.41→10.10ms、74.61→13.58ms。不同宽度原生推理小幅正负波动，未显示模型计算实质提速；尚不能证明Android收益，继续保持实验隔离。
