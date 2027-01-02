# Android x86_64 完整既有识别组 / 只读范围组离线对照（待执行）

先前 Python 22 个同录屏变体完整组范围实验 34d7a30f / 53170722178 / job164651990419 成功：1280×576 full546→431组（475保留行含14混合额外）；1600×720 575→439组（477保留行含5混合额外）；952个保留行 request/argmax/probability/confidence/text/gate 全部一致，逐帧已有注释字段结果不变。但 price 仍只有 2/11 或 3/11，范围结果不等于全帧。现在只检验 Android 原生路径相同组跳过是否保留实际文本、框、置信度。

## 隔离设计
复用已真实验证的分离 Android ART probe、三张已固定 SHA 的原始1600×720 JPEG、1280×576 Android 采样、原 dense det/rec、字典、29 个生产 SDK 文件闭包、固定 Quickbird/ORT AAR 与原 x86_64 ABI、API35 默认镜像 KVM 双核、无权限独立 instrumentation。始终生产相同 4线程和默认 spinning，既不混入两线程也不混入关闭 spinning 试验。保留原有所有阈值和生产 1350/1500ms 时限；测试单独调用离线 runGuarded { null } 获取完整阶段结果，不涉及实际采集、发布或操作。

只在 Runner temp 中校验 OCREngine.kt Git blob cc705eb0a5e9236460648193a9e179b47f4b3424 并做3处精确可逆替换：在既有 groups 已完成后记录原始调度，如果候选组无任何 scope ID，则整个组 continue；native 返回后记录实际 shape；每行记录匿名测试所需的内存结果，且仅候选在旧 confidence 条件后额外要求 scope 方可加入返回列表。生产文件不修改；重复、错版本或非预期临时路径拒绝。原 RecognitionWidthPlan、ORTSessionManager、CTCDecoder 另固定 Git blob，不改裁剪、16连续 lookahead、600k raw crop pixels、同宽分组、最大4 batch、native 请求顺序。
- Scope 为前次固定三 ROI (0,0,1600,365)/(0,490,320,720)/(1280,490,1600,720)，比例整数 floor 起点/ceil 终点，Android 原四边形中心 inclusive；边界外均 UNKNOWN。基线全保留，候选只返回 scope 行，混合组内额外行继续同组运行以保持原 shape，但内存中验证后不保留在候选返回列表。无任何候选结果发布。
- 四个独立 block full/scope/scope/full，同一个引擎每 block 先 f0 预热，再三个匹配正向/反向帧；4次预热、12测量=16次。每组加载后 deterministic 已过期 guard before_bitmap/native=0，共4次。计算每个 invocation 的原始计划有序 ID、预计 shape、scope 子 ID、quad bits、raw crop dimensions；实际执行组有序 ID/shape 需与完整计划（scope 模式仅整组筛除）严格对应。校验每个原组的所有已执行行均有内部记录，返回列表按原读序 ID 与该记录逐一对应，scope 模式返回 ID 必须严格等于计划内 scope ID。
- 共同全参考13次比较、候选直接重复5次比较。同帧 complete plan（含 geometry bits、crop sizes、scope membership）与实际执行组序列及候选输出 ID 严格一致；按原 ID 比较所有执行行（包括混合额外行）的 text、8个 quad float raw bits、confidence raw bits、.85/.90 gate。并检查返回行按原 ID 原序、无范围外候选返回。这不是 dense tensor 或 winner bits 的 Android 原生比较（已有 Python 试验）；本试验只看 Android 实际 CTC 输出与 shape/ID，未声称验证 native dense float 全量相同。
- 仅输出计数：计划/执行/跳过 group 和 line；scope行、混合额外行、withheld、返回行、gate，原始阶段、ORT input/native/output 与外层耗时。基线 mixed_extras 仅计算本身含 scope 的 mixed groups；候选恰好所有混合额外行 withheld。全部裁剪仍需运行，追踪也有额外开销，不能推断手机速度；不计算中位数或发表性能推论。

## 验证与界限
本地真实 OCREngine 源 Git blob 一次注入通过、重复与错误路径拒绝；YAML13步骤/全部shell bash -n/内嵌 Python 编译通过。匿名解析器 synthetic 1 正向、2 合法负向（位差、计划差异）及12 畸形输入通过，畸形无输出。未本地编译 Kotlin（缓存已重置），未下载模型/源录像或启动模拟器；原生实际结果由专用 CI 执行。

单独 workflow path-only trigger；精确已授权40.7MB archive 18359981046 metadata/SHA、只取既有三帧且各成员 SHA 验证、临时 APK 权限/ABI/assets/签名检查，同原版模型 SHA，actions:read 限定 archive 下载、构建缓存只读且 --no-build-cache。无图片、识别文本、坐标、APK、其他 artifact 上传。匿名报告52行白名单校验完整后才显示，合法误差失败且仅保留计数。清理全部临时项目。结果即使严格通过也只限 x86 该三帧和有限诊断范围，不证明真实手机、整帧时限、购买成功或整局自动化。任何差异拒绝采用。

## 实际 Android ART 完整原组scope验证（2027-01-02 中国时间）
69c47a8ddb942fb202786b6bcb7d003d612edac4 / run53171655119 / job164654980252 SUCCESS。精确临时OCREngine三处hook通过，APK SHA `fa86718ecebe7987a1c2a952e6fe0b6b1963b9659ce2d8d38132c8eb2d3a7687`，0权限/6资产/固定4 ELF及API35 x86_64 KVM实际运行。52行严格匿名报告及Android成功code=-1；终端 `FULL_OCR_SCOPE_ANDROID_ART_X86_64 PASS calls=16 measured=12 parity_checks=18`。完整匿名结果同目录 OCR_SCOPE_ANDROID_ART_RESULT.txt。

|固定帧|完整原批→限定批|完整行→实际计算行→仅scope返回行|被保留混组的额外行但不返回|
|---|---:|---:|---:|
|f0|50→39|54→43→43|0|
|f1|54→45|57→48→45|3|
|f2|47→37|48→38→38|0|

8次candidate调用同完整计划共402原批、保留320、跳过82（20.4%）；原426行、实际计算344、scope返回338、混组6额外行必扣下。4个过期guard before_bitmap零native; 18次对照全plan/execution/ids true、确切有序text/box float raw bits/confidence bit/gate mismatch全0（不宣称Android全dense概率raw一致）。完整/限定profile均同4线程默认spin。范围外UNKNOWN，不公布真实内容。六配对的原始离线elapsed（ms，前组按f0,f1,f2，后组f2,f1,f0）：2375→1462、2324→1616、2128→1497、1542→1337、2057→1782、1885→1455。6/6同方向，仅是同runner的固定三帧/两重复；涉及额外trace且全部裁剪仍执行，不包含真实手机采集或线上发布，候选多次仍超1350/1500离线时长。禁止将结果宣称全屏优化/实际操作或真机时限达标，也不能与此前关闭spin结果相乘或合并成预测速度。暂不部署，保留为未来明确范围的快速诊断研究候选。

## 固定完整条件检测候选的 Android 独立范围对照（CC）

8dec5850 / 53250737755 / 164907188439 SUCCESS。检测模型固定候选 SHA 929c56…（两组相同），原识字模型、4线程默认spin、精确原组三处可逆hook、同3原画，16调用/12测量/18严格比较全部通过。无运行时改动。原完整/限定批次及行数仍 f0 50→39、54→43；f1 54→45、57→实际计算48→返回45；f2 47→37、48→38。18次计划、执行、有序返回ID、文本、框、置信原始位与门全同。混组额外行仍不返回。匿名报告关键37行见 OCR_SCOPE_CANDIDATE_ANDROID_53250737755.txt。

| 配对（仅非预热测量） | 固定候选全组 → 固定候选只读scope 原始 elapsed ms |
|---|---:|
| 前 f0 | 1484→1157 |
| 前 f1 | 1490→1355 |
| 前 f2 | 1402→965 |
| 后 f2 | 1098→935 |
| 后 f1 | 1374→1148 |
| 后 f0 | 1437→1005 |

六组均降低，scope六次<1500ms、五次<1350ms（另1355），同宿主全组六次本身也<1500ms，说明跨轮性能比较易受宿主影响。这里只是从离线调用开始的 elapsed，不包含实际帧龄、发布或排队，不能证明真实手机1350ms预算/1500ms发布条件，也不能把scope当完整OCR。未叠加关闭spin或compact。原生产模型、阈值与发布/购买门未修改，后续真正ARM手机及实际数据完整性仍待单独验证。


### 固定候选及范围下的 spin 复验（独立准备）

新增 ocr-scope-spin-android-art，两个剥离变量已分别独立研究，本次固定全候选检测图929c56…、原密集识字与三冻结原画，四线程、只读整组计划都固定，仅比较默认spin vs intra_op.allow_spinning=0。独立会话ABBA，16调用12测量、18次严格形状/ID/坐标位/文本/置信位/门对照。旧scope和spin分别验证过的临时精确SHA钩子组合，仅在全新隔离目录。3合成解析测试通过，可逆注入、本地语法通过，CI实际Android实跑待验。绝不使用只读缺失结果作全屏/购买或将模拟器时延当手机实测。

### 固定候选只读范围 spin 正式结果

df5837fc / 53252521415 / 164912849833 SUCCESS。16调用、12测量，18位级对照全部一致。6个配对（默认→关闭spin）为2073→1061、2592→748、1837→595、1372→606、1647→733、1559→668 ms。6/6关闭低于1350ms，默认0/6；同两核x86模拟器/同三帧/相同只读范围及候选图，不含实际截屏、排队、发布帧龄、手机热/负载，不宣称全屏或ARM实机达标。主生产不部署。

另新增 ocr-full-candidate-spin-android-art，固定已审查全候选图、原识字，复用精确固定SHA的原全屏spin探针代码（无scope钩子），四线程ABBA独立会话16调用、18位级检查；全屏速度待实际CI。14项相关报告回归、YAML/bash/内嵌Python本地检查通过。保持诊断隔离、原生产预算与指定真机包。
