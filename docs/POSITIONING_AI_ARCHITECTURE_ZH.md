# 站位推演独立主线（2027-01-01）

## 技术参考与适用边界

- Riot Games 数据科学家 Ran Cao 的 GDC 2023 分享 [Simulating Teamfight Tactics Using Deep Learning for Fast Reinforcement Learning AI Training](https://www.gdcvault.com/play/1028851/Machine-Learning-Simulating-Teamfight) 公开简介描述离线神经网络战斗结果预测替代完整引擎，供强化学习与分析；未公开当前金铲铲国服S19参数、权重或其商业工具具体实现。
- [TFTMuZeroAgent 站位模拟器文档](https://github.com/silverlight6/TFTMuZeroAgent/blob/a197a2a5bfab26c2900ac77e7b48c349efc14016/markdown/position.md)，固定提交 a197a2a5bfab26c2900ac77e7b48c349efc14016 [Apache-2.0代码许可](https://github.com/silverlight6/TFTMuZeroAgent/blob/a197a2a5bfab26c2900ac77e7b48c349efc14016/LICENSE)，[实现](https://github.com/silverlight6/TFTMuZeroAgent/blob/a197a2a5bfab26c2900ac77e7b48c349efc14016/Simulator/simulators/tft_position_simulator.py) 将单次站位训练与商店/经济拆开、用合法格位与战斗结果，模拟副本隔离随机数。其PC云顶Set4数据绝不能当作金铲铲国服S19机制。许可适用于代码而非任意游戏素材；当前实现为独立Kotlin逻辑，不复制其源码。Riot [TFT第三方政策](https://developer.riotgames.com/docs/tft) 与金铲铲适用规则须分别核验；仅做离线、合成、授权研究，不连接实际对局手势或实时对手追踪。

## 当前模块

仓库已有28棋盘格、9备战格校准与占用证据，但棋子身份、星级、装备尚未可靠。经济决策及羁绊计数不等于站位或战斗预测。国服目录仍包含未权威核实资料，缺完整伤害、攻速、射程、技能/目标/法力等参数。

- `OfflinePositioningSearch`：独立4×7抽象六角网格，只枚举合法单移动/交换，不变更单位身份和数量、不移动锁定单位，限制评分次数、步数，结果仅候选；输入无效、不确定或非有限分数时拒绝或保持未知。不宣称全局最优；抽象row/col与实际设备校准尚未绑定。
- `OfflinePositioningBeamSearch`：相同合法邻域、固定候选预算、去重、确定性排序，允许中间一步评分下降再改善。另提供至多2个实例的完整枚举基准（最多756种摆法），仅用于合成回归。搜索截断/未知明确，不声称全局最优。
- `OfflineBattleDataset`：战斗样本准入，必须国服S19明确版本与核实的机制、双方完整独立标注、起止原始证据和人工核实胜负；一场录像中的相邻区间不能跨训练/验证集合。弱标签或未知仍可待研究，但不训练。当前无可验证的完整真实训练样本。
- `ManualFormationObjective`：人工指定每个实例的偏好格位、距离范围与评分权重，用于合成测试；无自动冠军角色映射、真实技能、装备或伤害规则。评分可被之后经过核验的模型替换。

## 分阶段研发与验收

1. 人工录入合成棋盘，测合法性、稳定性、评估预算及低成本搜索与小棋盘穷举对比；保留方案和可解释评分分项。
2. 国服S19版本化战斗资料核验：生命、伤害、攻速、射程、法力、护甲魔抗、技能施法目标、路径与同距目标规则、羁绊/装备/海克斯交互；无法核实则未知。建立固定随机种子、可重复离线实验。
3. 独立真实对局样本：开战前双方实际棋子身份、星级、装备、格位、强化、回合与战斗结果/存活/时间。用户现有单一录像可用于探索，不能验证所有反事实站位效果；按整场分割训练与验证。
4. 使用已验证规则评分或战斗结果预测器，比较基线站位与候选，量化预测校准/站位排序/最差场景；对不确定对手采用人工设定的冻结场景，不自行猜测或追踪对手。之后再研究MCTS、强化学习/self-play。
5. 当前不接到RuntimeStateMachine、MOVE_UNIT或无障碍。即使离线评分更高也不能直接执行。真实局面解析与适用规则/授权须独立核验。


## 官方数据来源核对线索

第三方 [JCC公开资料采集项目](https://github.com/TanzWen/jcc-tft-simulator) 的源码公开了官网配置入口 https://jcc.qq.com/data-js/basicConfig.js 和公开版本索引 https://game.gtimg.cn/images/lol/act/jkzlk/js/config/versiondataconfig.js ，并列举可见属性字段。该项目不能证明现行S19资料准确。本仓库新增低频、限定官方域名的只读元数据审计：先筛赛季/模式/已生效数据版，再核对棋子名覆盖和基础数值、技能字段覆盖，记录来源URL及SHA，不抓图片、不存原始技能文本、不把数据版本号直接等同19.2d、不引入实时或培训数据，待实际结果核实。公开搜索工具无法读取这两个JS URL；工作流尝试公开GET，无需用户重复录屏或授权账户。

## 固定场景战斗评分对照

测试源码 SyntheticVolleyEvaluator 仅用于检验“模拟结果 → 搜索评分 → 小规模枚举对照”。双方各用自己的前排为第 0 行，对方半场旋转 180 度。手工输入生命、单次固定伤害、抽象射程与攻击间隔。单位不移动，每个时间步先按存活状态选最近目标，再同时结算伤害。每个对手测试两种相反的同距优先序，所有候选使用同一对手和优先序。重复情景不构成独立样本。全部结束时平均奖励为（胜场数减负场数）除以场景总数，同归于尽记 0。任何超时都令整组分数未知，避免挑选有利对手。合成规则不包含寻路、施法、羁绊等，不推断国服胜率，也不打进 APK。
