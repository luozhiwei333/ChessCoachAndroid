package com.chesscoach

/**
 * Final safety gate between a proposed plan and the overlay.
 *
 * This class does not invent strategy. It only rejects plans whose source
 * snapshot is stale, incomplete, or does not contain the target being acted on.
 */
object DecisionPlanValidator {
    private const val MAX_SNAPSHOT_AGE_MS = 3_000L

    fun validate(
        plan: DecisionPlan,
        snapshot: GameSnapshot,
        nowMs: Long,
        minConfidence: Float = 0.85f
    ): List<String> {
        val missing = linkedSetOf<String>()
        if (nowMs < snapshot.capturedAtMs ||
            nowMs - snapshot.capturedAtMs > MAX_SNAPSHOT_AGE_MS
        ) {
            missing += "对局画面已过期，需要重新识别"
        }
        if (plan.basedOnSnapshotAtMs != snapshot.capturedAtMs) {
            missing += "建议与当前识别画面不匹配"
        }
        if (plan.confidence < minConfidence) {
            missing += "决策置信度不足"
        }
        if (!snapshot.hasReliableEconomy(minConfidence)) {
            missing += "阶段、等级、金币或血量尚未可靠识别"
        }
        missing += plan.missingInformation

        plan.actions.forEach { action ->
            when (action.type) {
                CoachActionType.BUY_UNIT -> {
                    val target = snapshot.shop.firstOrNull {
                        it.unitId == action.targetId &&
                            it.confidence >= minConfidence
                    }
                    if (snapshot.shop.size != 5 || target == null) {
                        missing += "商店五个位置或目标弈子尚未可靠识别"
                    }
                }
                CoachActionType.SELL_UNIT -> {
                    val targetExists = snapshot.boardUnits.any {
                        it.unitId == action.targetId
                    } || snapshot.benchUnits.any {
                        it.unitId == action.targetId
                    }
                    if (action.targetId.isNullOrBlank() || !targetExists) {
                        missing += "待出售弈子未在棋盘或备战席中确认"
                    }
                }
                CoachActionType.EQUIP_ITEM -> {
                    if (snapshot.inventoryItemIds.isEmpty() ||
                        snapshot.boardUnits.none { it.unitId == action.targetId }
                    ) {
                        missing += "装备库存或装备目标弈子未确认"
                    }
                }
                CoachActionType.MOVE_UNIT -> {
                    if (snapshot.boardUnits.none { it.unitId == action.targetId }) {
                        missing += "待调整站位的弈子未在棋盘中确认"
                    }
                }
                CoachActionType.LEVEL_UP,
                CoachActionType.REROLL,
                CoachActionType.HOLD_GOLD -> Unit
                CoachActionType.SCOUT_OPPONENT -> {
                    if (action.targetId.isNullOrBlank()) {
                        missing += "侦察建议必须明确指定对手"
                    }
                }
                CoachActionType.NO_ACTION -> Unit
            }
        }
        return missing.toList()
    }

    fun isSafeToShowAsInstruction(
        plan: DecisionPlan,
        snapshot: GameSnapshot,
        nowMs: Long,
        minConfidence: Float = 0.85f
    ): Boolean = validate(plan, snapshot, nowMs, minConfidence).isEmpty()
}
