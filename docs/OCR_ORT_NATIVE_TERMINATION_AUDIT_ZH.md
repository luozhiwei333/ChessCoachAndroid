# ORT 1.21.1 native 终止标志可行性核查（结论：不接入）

## 决策

**保持现有 OcrWorkGuard 协作式截止。当前不将 RunOptions.setTerminate 接入生产，不新增线程/看门狗、native主动中止、测试工作流或模型。** 这是针对固定 ORT Android 1.21.1 的源码可行性负面结论，不是实际复现任一崩溃；未执行实验、未下载模型/JAR/设备镜像，未改变 1350ms 推理预算、1500ms 发布门、识别/动作可信门或指定 APK。

## 官方契约和实现之间的风险

已直接读取 Microsoft 官方仓库 **v1.21.1** 以下固定源码（不是 main 最新版本）：

1. [OrtSession.java 1574–1585](https://github.com/microsoft/onnxruntime/blob/v1.21.1/java/src/main/java/ai/onnxruntime/OrtSession.java#L1574-L1585)：Java `RunOptions.setTerminate(true)` 表述为尽快终止使用该 options 的全部未完成调用；false 可清除。它不是每个 Session 独立的硬超时或单次取消 token，若共享 options 可能影响其他 run。[C API 1299–1317](https://github.com/microsoft/onnxruntime/blob/v1.21.1/include/onnxruntime/core/session/onnxruntime_c_api.h#L1299-L1317) 明确描述可从另一线程设置并让执行返回错误。公开 API 的意图是支持跨线程取消。
2. [JNI RunOptions.c 144–153](https://github.com/microsoft/onnxruntime/blob/v1.21.1/java/src/main/native/ai_onnxruntime_OrtSession_RunOptions.c#L144-L153) 直接将同一 native options 指针交给 C API set/unset；[run_options.h 29–32](https://github.com/microsoft/onnxruntime/blob/v1.21.1/include/onnxruntime/core/framework/run_options.h#L29-L32) 实际成员是普通 `bool terminate = false;`，非 atomic；[run_options.cc 51–58](https://github.com/microsoft/onnxruntime/blob/v1.21.1/onnxruntime/core/framework/run_options.cc#L51-L58) set/unset 直接赋值。
3. [C API Run 882–909](https://github.com/microsoft/onnxruntime/blob/v1.21.1/onnxruntime/core/session/onnxruntime_c_api.cc#L882-L909) 传相同 options 引用给 native Session；[utils.cc 765–782](https://github.com/microsoft/onnxruntime/blob/v1.21.1/onnxruntime/core/framework/utils.cc#L765-L782) 将该成员传入接受 `const bool&` 的图执行路径；[stream_execution_context.cc 208–243](https://github.com/microsoft/onnxruntime/blob/v1.21.1/onnxruntime/core/framework/stream_execution_context.cc#L208-L243) 每个逻辑 step 前读取，遇 true 设置失败 status。未见该读写位置共享 mutex 或 atomic（也不能从外部 Java 锁解决 native reader 的同步问题）。在标准 C++ 内存模型下，跨线程并发普通 bool 读写若无 happens-before 就存在数据竞争风险；这里的源实现与公开跨线程描述之间存在明显需上游确认的不一致。**不能据此独立证明该版本在 x86/ARM 上具有 race-free、及时可见的取消保证；也不宣称一定发生崩溃。** 不以一次或一百次成功压力测试替代该保证。
4. [sequential_executor.cc 434–492](https://github.com/microsoft/onnxruntime/blob/v1.21.1/onnxruntime/core/framework/sequential_executor.cc#L434-L492) 调用实际 kernel Compute；[同文件 634–653](https://github.com/microsoft/onnxruntime/blob/v1.21.1/onnxruntime/core/framework/sequential_executor.cc#L634-L653) 调度各流后 WaitAll 并检查失败状态。某些控制流/子图会传递 terminate flag（[Loop kernel 511–516](https://github.com/microsoft/onnxruntime/blob/v1.21.1/onnxruntime/core/providers/cpu/controlflow/loop.cc#L511-L516)），但没有普遍的 kernel 内抢占或最长取消延迟契约。正在执行的耗时 fused op/卷积/矩阵运算可能需要先返回，最后一个step甚至可能已完成；取消与正常返回之间也天然存在竞态。无法确保用它消除当前 native backlog 或在截止前返回，且内部任务必须完成清理。

## 生命周期和结果边界（仅说明，不建议实现）

- Java [OrtSession.java 420–434](https://github.com/microsoft/onnxruntime/blob/v1.21.1/java/src/main/java/ai/onnxruntime/OrtSession.java#L420-L434) 直接取 raw nativeHandle 并同步 JNI Run；[RunOptions 1486–1506、1613–1627](https://github.com/microsoft/onnxruntime/blob/v1.21.1/java/src/main/java/ai/onnxruntime/OrtSession.java#L1486-L1506) 持有指针、普通 closed 标志，[close](https://github.com/microsoft/onnxruntime/blob/v1.21.1/java/src/main/java/ai/onnxruntime/OrtSession.java#L1613-L1627) 释放 native 对象，不等待 in-flight runs，重复关闭会抛错。不要将 close/reset/线程中断作为活动 JNI run 的取消替代，也不要在 run 返回之前关闭 options、输入、Session或其他资源。setTerminate true 的语义覆盖同对象的所有当前运行；false 应只在全部相关工作返回后使用。Java Result 仅在 native 正常返回时构造；禁止基于部分输出发布。
- [InferenceSession.cc 2704–2744](https://github.com/microsoft/onnxruntime/blob/v1.21.1/onnxruntime/core/session/inference_session.cc#L2704-L2744) 检查运行状态并执行 provider OnRunEnd/stream 清理等；[2840–2863](https://github.com/microsoft/onnxruntime/blob/v1.21.1/onnxruntime/core/session/inference_session.cc#L2840-L2863) 若失败先返回 status，不向常规调用者转交 newly allocated fetches；[JNI OrtSession.c 420–448](https://github.com/microsoft/onnxruntime/blob/v1.21.1/java/src/main/native/ai_onnxruntime_OrtSession.c#L420-L448) native错误直接跳到资源清理，不构造正常结果。源码显示常规意图是取消作为 run 失败、非整个 Session teardown，且官方 clear flag 表述为可供后续 run 使用；但**这不等价于已经验证被取消后原 Session 对真实模型可重复正常推理/位级正确**。本轮未验证它，亦不存在可依赖的实时性。
- 当前项目 ORTSessionManager（blob befa4d4a30942127b4ae8a4775f50b1187ec0abf）每个 native 入口前复核 guard，native返回后先复核再读取输出，finally释放输入/Result。OcrWorkGuard（blob 2105b0144e69523017f96a848456af35aa190b91）明确为 cooperative-only，过期保留已返回阶段的数字诊断、不输出部分文本。保持这些边界及后续完整帧/独立字段/时间/操作 gate；不要把信号中止当作新的许可。

## 重启条件
仅当官方能确认目标实际版本的 terminate 跨线程同步/生命周期正确性（或迁移至经过审计的修复版本，正式模型/ABI/兼容性回归先通过）才重新考虑受限 test-only 取消实验；之后仍须证明真实 ARM Android 设备的返回/随后的正常run位级一致、资源清理、迟到回调/自然完成竞争及可观察的收益。**当前不创建 harness、CI 或下载，不推荐 native 终止实施。** 优先沿用真实设备匿名阶段耗时和静态、已受保护的识别改进来定位 native 瓶颈。
