# OCR 匿名诊断报告离线汇总

当前 Android full OCR x86 replay 已能分离识字 native / output / CTC 等阶段。以后用户方便时，保留指定测试包、只在允许的诊断场景使用现有“仅检查/连检3组”并导出对应的 JSONL 日志；本工具**不会运行游戏或要求用户做任何额外测试**，只为以后收到已授权报告时快速定位实际手机瓶颈。

```sh
python3 tools/diagnostics/summarize_ocr_journal.py agent-diagnostics.jsonl
python3 -m unittest discover -s tools/tests -p test_summarize_ocr_journal.py
```

- 支持两个实际 schemaVersion=1 JSONL 首行：AgentDiagnosticJournal 的 `kind=header`（保留最近完整事件、可能被裁掉早期记录）和 AgentDiagnosticBuffer 的 `droppedEvents`。严格解析有限大小及事件结构；无效输入仅返回通用错误，绝不回显原始文件、未知 reasonCode、时间戳、账号、截图或识别文字。不保存报告、不联网、不调用动作接口。
- 匿名汇总 `frame_published` 事件、明确 stale/budget/context/clock 拒绝和阶段检查点；发布后年龄 p50/p90/max 仅作调查，年龄采样在发布决定后，单独大于1500ms不是证明安全门被破坏。没有frame ID和完整会话，**不能从事件数计算唯一帧、全局成功率或把独立记录串成同一帧**。
- `ocr_ort_i/n/o_a/b/c` 各记录按调用数是否匹配分组；匹配也可能是完整帧中的部分推理或重读，不称完整帧。输入/native/output只在对应调用已返回时汇总。记录到上限9999/999的样本可能被截断，单列并不计入耗时分布；a=b=c=999时不能证明平衡，单列为平衡未知。区分稀疏正常 `ocr_pre/det/rec/rest` 与中止 `ocr_partial`。MLKit等路径的0 detector/rec可能未计时，不将其混作真实0ms；中止时未完成批的0识字耗时亦可能未开始。
- 读取本地只读probe的frame age和pair elapsed/结果事件；不将局部双帧通过当作持有或点击确认。采集转换指标为累计快照，只展示最后一条与记录次数，不对累计平均再平均。
- 本次仅新增离线工具与初次7项合成回归独立本地实际通过；独立审查发现三计数同时截断不能推断平衡，最终8项独立本地实际全部通过，Android CI待验；没有新的用户手机报告，不能声称真机时延、成功率或实际购买已验证。生产、安全门、CI指定安装包保持原状。
