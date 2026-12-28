package com.chesscoach

/**
 * Connects the existing economy candidate planner to the final safety gate.
 * It deliberately emits only economy actions until shop/board/item recognition
 * is complete; it never fabricates unit-specific buys, sells, or item moves.
 */
object CoachDecisionEngine {
    data class Evaluation(
        val plan: DecisionPlan,
        val validationIssues: List<String>
    ) {
        val safeToShow: Boolean get() = validationIssues.isEmpty()
    }

    fun evaluate(
        snapshot: GameSnapshot,
        nowMs: Long,
        rules: EconomyPlanner.Rules = EconomyPlanner.Rules()
    ): Evaluation {
        val minConfidence = minOf(
            snapshot.stage.confidence,
            snapshot.playerLevel.confidence,
            snapshot.gold.confidence,
            snapshot.health.confidence
        ).coerceIn(0f, 1f)

        val economyReady = snapshot.hasReliableEconomy()
        val actions = if (!economyReady) {
            emptyList()
        } else {
            EconomyPlanner.plan(
                EconomyPlanner.State(
                    snapshot.stage.value,
                    snapshot.playerLevel.value,
                    snapshot.gold.value,
                    snapshot.health.value
                ),
                composition = null,
                rules = rules
            ).mapNotNull { candidate ->
                when (candidate.type) {
                    EconomyPlanner.ActionType.STABILIZE ->
                        CoachAction(
                            CoachActionType.NO_ACTION,
                            explanation = candidate.explanation,
                        )
                    EconomyPlanner.ActionType.LEVEL ->
                        CoachAction(
                            CoachActionType.LEVEL_UP,
                            explanation = candidate.explanation + "；请先确认升级花费和剩余利息"
                        )
                    EconomyPlanner.ActionType.ROLL ->
                        CoachAction(
                            CoachActionType.REROLL,
                            explanation = candidate.explanation + "；当前尚未识别商店和目标弈子，不能据此直接梭哈"
                        )
                    EconomyPlanner.ActionType.SAVE ->
                        CoachAction(
                            CoachActionType.HOLD_GOLD,
                            explanation = candidate.explanation
                        )
                    // BUY is impossible without composition context, but keep
                    // this explicit guard if the planner gains new inputs later.
                    EconomyPlanner.ActionType.BUY -> null
                }
            }
        }

        val plan = DecisionPlan(
            basedOnSnapshotAtMs = snapshot.capturedAtMs,
            confidence = if (economyReady) minConfidence else 0f,
            actions = actions,
            rationale = if (economyReady) {
                "仅根据当前可靠HUD数据生成经济层候选建议；未识别的商店、棋盘、装备和强化符文不参与推断。"
            } else {
                "关键HUD数据不足，不生成升级、刷新或买卖指令。"
            }
        )
        return Evaluation(
            plan = plan,
            validationIssues = DecisionPlanValidator.validate(plan, snapshot, nowMs)
        )
    }
}
