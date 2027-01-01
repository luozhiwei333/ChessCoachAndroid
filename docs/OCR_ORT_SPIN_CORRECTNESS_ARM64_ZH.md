# Linux ARM64 原四线程关闭等待自旋：独立正确性核查（无性能结果）

## 已知边界及本轮目的
实际 x86 Android ART 4-thread default/off 自旋对照 ca74e9b4 / 53168656933 / job164645444440 已通过16次离线调用及18次严格逐位比较，6配对耗时方向相同；不可推到真实ARM手机。此前 native Linux ARM64 1/2/4 线程性能研究 53167191354 在架构/nproc≥4前置检查即失败（未打印实际两值、未下载模型），**不重试或放宽该性能工作流**。本轮是独立的同4线程 correctness-only，只改变官方ORT1.21.1 config `session.intra_op.allow_spinning=0`，对原det/rec图做全部 dense 输出原始浮点位及重复/跨profile核验。低CPU也只验证数学、结果与Session隔离，不测速度、不出现耗时或者吞吐统计，绝不推作性能或 Android ARM/ART 证据。

## 固定设置与隔离
- 新 `.github/workflows/ort-spin-correctness-arm64.yml` 只在其自身路径经评审推送或可用时手动触发，标准免费 `ubuntu-24.04-arm`，job最大12分钟、实际正确性脚本5分钟限时。明确打印 uname/nproc（并在 Python 内输出 CPU affinity/实际 logical CPU 数），必须真 Linux AArch64、ORT native SO ELF64 LE e_machine=183，不用x86模拟、付费、Android emulator、手机、用户原图/录像、游戏、外部设备服务。此工作流无 CPU 性能门，**不属于上一任何 1/2/4 性能对照的回退**，不修改既有workflow、生产模型、线程设置、置信/安全限制、0.4.30指定包、不发布APK或ARTIFACT。
- 固定原模型SHA：det `d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e`、rec `5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634`、rec配置 `ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1`。沿用已审核的 CPython3.11 ARM64 wheels 及SHA256：ORT1.21.1 `4b6a29a1767b92d543091349f5397a1c7619eaca746cd1bc47f8b4ec5a9f1a6c`、NumPy1.26.4 `7ab55401287bfec946ced39700c053796e7cc0e3acbef09993a9ad2adba6ca6e`、PyYAML6.0.2 `5d225db5a45f21e78dd9358e58a98702a0302f2659a3c6cd320564b75b86f47c` 及固定传递依赖；只用二进制wheel、不自行编译、不下载额外训练数据。实际新实验在授权review后下载两模型，未本地重新下载。
- ORT1.21.1 固定版本 [Python binding 源码](https://github.com/microsoft/onnxruntime/blob/v1.21.1/onnxruntime/python/onnxruntime_pybind_state.cc) 的 `get_session_config_entry` 明确未设置键抛 `std::runtime_error`，脚本仅将该特定缺失键消息视为默认未设，其他错误失败；候选必须明确读回字符串0，Session active options 也完成该配置核对，CPU EP、intra=4、ALL_OPT、sequential均相同。等待自旋关闭仅测试这个键，不动 inter-op/其他图设置。

## 逐位正确性协议
- 四组确定性 synthetic normalized rec CHW B/W=1/48、1/128、1/677、2/95（沿用先前输入 pattern，非真实ROI）；det synthetic CHW 1×3×480×1088（确定性通道模式，以原均值/标准差归一化，非实际预处理输入）。不下载帧或图片。
- 四个profile block **default/off/off/default**，每个block先后独立执行原rec和det Session（交替模型顺序），每形状连续两次。每次只存在一个Session，释放后检查原生线程池返回开始前 /proc/self/status Threads，限2秒，异常不视通过。没有记录实际等待耗时。
- 每输出严格核 finite、[0,1]、dtype float32、实际 shape/batch/dim；rec要求固定18710类及有效步长；det要求单批/单通道及合理H/W，跨profile输出必须完全同形。将**整个** dense 结果拷出为独立拥有数组，释放原Tensor/Session后再逐元素比较 `uint32` raw bits（包括非winner与±0）。rec 额外核每步 first argmax 获胜类别、胜出概率原始位、旧CTC重复/blank逻辑和 Double 顺序平均后的 Float 置信原始位、.85/.90 门，文本仅内存对比不输出。无原始像素、结果、文字、账户、个体数据出日志。
- 40实际原模型调用，5 first-default参考，35与同shape冻结default参考的比较（其中20为 off 对 default；15为default自身），另外30同profile重复比较（每种profile每shape首次作为自己的参考）。累计每种模型比较的真实元素数及 dense/winner/CTC/gate 偏差计数，不输出时间。所有配置/模型/架构/释放/shape/输入完整性和全部位级比较都通过才打印 `ORT_SPIN_ARM64_CORRECTNESS_ONLY PASS`，任何不一致明确拒绝、exit非零，不能自动采纳设置。即使通过也只说明固定Linux ARM64 ORT1.21.1 CPU EP 两图对有限合成输入的正确性，非 Android ARM ABI/ART/手机热/时延、真实识别、购买或整局操作。原1500ms/1350ms及所有可信度/只读隔离维持。

## 已执行本地证据
本地执行环境重新连接后原缓存目录已经消失，尝试真实模型 smoke 在 import 时因缺失本地 `onnxruntime` 停止；未重新下载任何wheel/模型，所以不声称本地 ORT 执行。完成真正本地纯NumPy self-test，验证 first max/blank、非winner的全dense位差会被检出、获胜概率位改变、.85门槛跨越、NaN拒绝、det负零原始位；Python compile、YAML parse、所有 shell bash -n 通过。额外用纯内存模拟Session报告验证40调用/35参考/30重复/20off对default：全位同输出 PASS，故意插入非winner bit不同报告明确 REJECTED（无真实ORT）。官方固定版本Python binding 缺键行为实际阅读源码确认。上述都是静态/合成验证，正式 native ARM64 CI 尚未执行；不据此改变任何生产参数。

## 第一次实际 ARM64 正确性运行与失败定位补丁（2027-01-02 中国时间）
8c2d28f3 / Actions 53170226474 / job164650426029：标准 ARM runner 实际 `uname=aarch64`，`nproc=1`，logical/affinity 均4；所有固定 original det/rec/config 与 ARM wheel SHA 及实际 native ELF 通过。随后在 `snapshot` 严格 finite/[0,1] 范围门抛出 `Invalid output range`，**未输出最终正确性结果**。因此目前没有 ARM default/off 或 baseline 重复逐位等价结论，根源（哪一原模型、case、profile、repeat及具体异常类别）尚未定位，不得依据单一失败推测出模型缺陷、线程导致或批准容错。低CPU不参与速度比较；旧 1/2/4 性能门继续完全不变。

在同一 correctness-only 脚本中只增添 range-rejection 诊断、不修改接受/拒绝条件；仍须 `np.isfinite(full).all() and ((0 <= full) & (full <= 1)).all()`，任何越界（包括仅一ULP、负subnormal）均原样抛 `Invalid output range`，不剪裁、不重试、不调阈值、不输出部分parity。实际运行将固定闭集 `kind=rec/det`、`profile=default/off`、`case`、1-based block/repeat 传给 guard；仅失败时打印一行 `ORT_SPIN_ARM64_RANGE_REJECTED` JSON：
- `elements`；`nonfinite` 及 NaN、+Inf、-Inf 子计数。
- `finite_lt0` / `finite_gt1`（有限值计数，与 nonfinite 不重叠）；额外精确分桶 `finite_gt1_one_ulp`（1到Float32 nextafter(1,+Inf)，严格>1）和 `finite_lt0_subnormal`（严格<0且>−Float32 tiny）。后二项只是计数子集，**绝非任何容许误差**。
- 不输出原始浮点值、概率、图、文本、账号或任何实际用户数据。只产出用于定位的匿名计数。合法输出不会增加日志也不改变位级/置信/资源或模型校验；任何最终正确性PASS仍需完整40调用等所有既有检查。

本地实际静态 Python compile、现有 workflow YAML/bash -n、NumPy自检 exit0。新增7个混合异常元素（NaN/+Inf/-Inf、负subnormal/负有限、1ULP/更大正越界）计数完全符合预期，单一1ULP-det越界严格拒绝、正常值不打印诊断；另外通过 fake Session 集成检查：default block1/rec/b1w48/repeat2 唯一1ULP异常，`run_cases` 立即抛原range错误、仅诊断1行、**无 ORT_SPIN_ARM64_RESULT 或 CORRECTNESS_ONLY PASS**。均为合成静态测试，非真实ORT。待当前同一个已审核 correctness-only workflow 一次局部定位重跑，所有模型下载及权限/时限不变，不引入任何额外模型或新workflow。若再失败仅记录定位信息，不放宽门限、不进入生产、无Android ARM或手机性能结论。

## 单次定位复验结果
34d7a30f / run53170722451 / job164651991413 FAILURE。实际闭集匿名拒绝：block1/profile default/kind det/case b1h480w1088/repeat1/elements522240；nonfinite=0、NaN/+Inf/-Inf均0、finite_lt0=6（subnormal=0）、finite_gt1=0（one ULP=0）。这是原检测模型、默认自旋配置在合成输入上的首次范围门异常，并非关闭自旋导致的偏差，也未取得任何完整default/off判定。严格拒绝如设计保持；不改原范围门、不剪裁、不将检测概率为负当已证实真实手机问题。按一次定位约定停止该研究的重复CI，记录ARM native真实存在但nproc=1；Android ARM64候选仍待实际设备诊断，不得依据单次合成异常或x86结果宣布正确性、时效或部署。
