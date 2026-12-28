package com.chesscoach

/**
 * Kotlin adaptation of jcc_s18/core/economy.py (MIT).
 * Candidate actions only; thresholds are defaults, not current-season facts.
 */
object EconomyPlanner {
    enum class ActionType { STABILIZE, LEVEL, BUY, ROLL, SAVE }
    data class LevelTarget(val stage: String, val level: Int)
    data class Rules(
        // Defaults are historical S18-derived candidates, not trusted S19 CN rules.
        // Runtime use is blocked until all identity/provenance fields are pinned.
        val gameSetId: String? = null,
        val gamePatch: String? = null,
        val locale: String? = null,
        val region: String? = null,
        val sourceRef: String? = null,
        val verifiedForTarget: Boolean = false,
        val levelTiming: List<LevelTarget> = listOf(
            LevelTarget("2-1", 4), LevelTarget("3-2", 6),
            LevelTarget("4-1", 7), LevelTarget("4-5", 8), LevelTarget("5-1", 9)
        ),
        val hpDanger: Int = 35,
        val rollGold: Int = 30,
        val interestCap: Int = 5,
        val minNamedRatio: Float = 0.60f
    )
    data class State(val stage: String?, val level: Int?, val gold: Int?, val health: Int?)
    data class CompositionContext(
        val namedRatio: Float,
        val missingCore: List<String>,
        val shopHits: List<String>,
        val coreUnits: Set<String>,
        val augmentHits: List<String> = emptyList(),
        val style: String? = null
    )
    data class Action(val type: ActionType, val priority: Int, val explanation: String, val target: String? = null)

    fun plan(state: State, composition: CompositionContext? = null, rules: Rules = Rules()): List<Action> {
        if (!isVerifiedForJccCnS19_2d(rules)) return emptyList()
        val actions = mutableListOf<Action>()
        val stageKey = parseStage(state.stage)
        val targetLevel = stageKey?.let { current ->
            rules.levelTiming.mapNotNull { row -> parseStage(row.stage)?.let { it to row.level } }
                .filter { it.first.first * 10 + it.first.second <= current.first * 10 + current.second }
                .maxByOrNull { it.first.first * 10 + it.first.second }?.second
        }

        if (state.health != null && state.health < rules.hpDanger) {
            actions.add(Action(ActionType.STABILIZE, 1,
                "血量 " + state.health + " 低于危险线 " + rules.hpDanger + "，优先稳住战力，不要机械存钱"))
        }
        if (state.level != null && targetLevel != null && state.level < targetLevel) {
            actions.add(Action(ActionType.LEVEL, 1,
                "阶段 " + state.stage + " 的参考目标为 " + targetLevel + " 级，当前 " + state.level +
                    " 级；结合经验与金币评估补人口"))
        }

        if (composition != null && composition.namedRatio >= rules.minNamedRatio) {
            composition.shopHits.distinct().forEach { name ->
                val core = name in composition.coreUnits
                actions.add(Action(ActionType.BUY, if (core) 1 else 2,
                    if (core) "商店出现候选阵容核心棋子 " + name else "商店出现候选阵容可用棋子 " + name, name))
            }
            if (state.gold != null && state.gold >= rules.rollGold &&
                state.level != null && targetLevel != null &&
                state.level >= targetLevel && composition.missingCore.isNotEmpty()
            ) {
                val missing = composition.missingCore.take(3).joinToString("、")
                val augment = composition.augmentHits.takeIf { it.isNotEmpty() }?.joinToString("、")
                val suffix = if (augment != null && composition.style == "reroll") {
                    "；已识别刷新类强化符文：" + augment
                } else ""
                actions.add(Action(ActionType.ROLL, 2,
                    "金币 " + state.gold + " 达到参考搜牌线 " + rules.rollGold +
                        "，等级已达标，仍缺核心 " + missing + suffix))
            }
        }

        if (state.gold != null && (state.health == null || state.health >= rules.hpDanger)) {
            val interest = minOf(state.gold / 10, rules.interestCap)
            val reason = if (state.gold >= 10) {
                "金币 " + state.gold + "，按当前规则利息约 +" + interest + "；血量安全时优先保留经济"
            } else {
                "金币 " + state.gold + "，先积累到 10 金币档位再考虑利息"
            }
            actions.add(Action(ActionType.SAVE, 3, reason))
        }
        return actions.distinctBy { it.type to it.target }
            .sortedWith(compareBy<Action> { it.priority }.thenBy { it.type.name }.thenBy { it.target ?: "" })
    }

    fun isVerifiedForJccCnS19_2d(rules: Rules): Boolean =
        rules.verifiedForTarget &&
            rules.gameSetId == "19" &&
            rules.gamePatch == "19.2d" &&
            rules.locale == "zh_CN" &&
            rules.region == "CN" &&
            !rules.sourceRef.isNullOrBlank()

    private fun parseStage(stage: String?): Pair<Int, Int>? {
        val match = Regex("(\\d+)\\s*-\\s*(\\d+)").find(stage.orEmpty()) ?: return null
        val round = match.groupValues[1].toIntOrNull() ?: return null
        val phase = match.groupValues[2].toIntOrNull() ?: return null
        if (round !in 1..9 || phase !in 1..7) return null
        return round to phase
    }
}
