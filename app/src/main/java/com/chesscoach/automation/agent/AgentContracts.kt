package com.chesscoach.automation.agent

import kotlin.math.roundToInt

/**
 * Adapted domain contracts based on Carey8175/Sunflower's MIT-licensed game-state
 * and Chess models. Old fixed 1024x720 coordinates and ADB controls are intentionally
 * not carried over. See THIRD_PARTY_NOTICES.md and docs/SUNFLOWER_PORTING_NOTES.md.
 */
enum class GameScreenState { UNKNOWN, MAIN_MENU, MODE_SELECT, LOBBY, IN_GAME, RESULT }

data class FrameDescriptor(
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val capturedAtEpochMs: Long,
    val frameId: String
) {
    init { require(width > 0 && height > 0) }
}

data class NormalizedPoint(val x: Float, val y: Float) {
    init { require(x in 0f..1f && y in 0f..1f) }
    fun toPixel(frame: FrameDescriptor): PixelPoint = PixelPoint(
        (x * (frame.width - 1)).roundToInt(),
        (y * (frame.height - 1)).roundToInt()
    )
}

data class PixelPoint(val x: Int, val y: Int)

data class NormalizedRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    init {
        require(left in 0f..1f && top in 0f..1f)
        require(right in 0f..1f && bottom in 0f..1f)
        require(right > left && bottom > top)
    }
    fun center(): NormalizedPoint = NormalizedPoint((left + right) / 2f, (top + bottom) / 2f)
    fun toPixels(frame: FrameDescriptor): PixelRect {
        val l = (left * frame.width).roundToInt().coerceIn(0, frame.width - 1)
        val t = (top * frame.height).roundToInt().coerceIn(0, frame.height - 1)
        val r = (right * frame.width).roundToInt().coerceIn(l + 1, frame.width)
        val b = (bottom * frame.height).roundToInt().coerceIn(t + 1, frame.height)
        return PixelRect(l, t, r, b)
    }
}

data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int)

data class RecognizedValue<T>(
    val value: T?,
    val confidence: Float,
    val source: String,
    val frameId: String
) {
    init { require(confidence in 0f..1f); require(source.isNotBlank()); require(frameId.isNotBlank()) }
}

data class ShopSlotObservation(
    val slot: Int,
    val championId: RecognizedValue<String>?,
    val cost: RecognizedValue<Int>?
) { init { require(slot in 0..4) } }

data class BoardUnitObservation(
    val championId: RecognizedValue<String>?,
    val starLevel: RecognizedValue<Int>?,
    val boardPosition: NormalizedPoint?,
    val benchIndex: Int? = null
) { init { require(starLevel?.value == null || starLevel.value in 1..3); require(benchIndex == null || benchIndex in 0..8) } }

data class GameObservation(
    val frame: FrameDescriptor,
    val screenState: GameScreenState,
    val stage: RecognizedValue<String>?,
    val gold: RecognizedValue<Int>?,
    val health: RecognizedValue<Int>?,
    val level: RecognizedValue<Int>?,
    val experience: RecognizedValue<Int>?,
    val shop: List<ShopSlotObservation>,
    val board: List<BoardUnitObservation>,
    val augmentChoices: List<RecognizedValue<String>?>,
    /**
     * True only when the complete board AND bench observation region was
     * calibrated and scanned for this exact frame, including empty positions.
     * Partial portrait detections must never set this flag.
     */
    val boardEvidenceComplete: Boolean = false
) {
    init {
        require(shop.map { it.slot }.distinct().size == shop.size)
        require(augmentChoices.size <= 3)
        require(gold?.value == null || gold.value >= 0)
        require(health?.value == null || health.value in 0..100)
        require(level?.value == null || level.value in 1..11)
        require(experience?.value == null || experience.value >= 0)
    }
}

enum class GameActionType { BUY_SHOP_SLOT, BUY_XP, REFRESH_SHOP, SELL_BOARD_UNIT, SELL_BENCH_UNIT, MOVE_UNIT, CHOOSE_AUGMENT, EQUIP_ITEM, NO_OP }

data class PlannedGameAction(
    val actionId: String,
    val type: GameActionType,
    val targetIndex: Int? = null,
    val from: NormalizedPoint? = null,
    val to: NormalizedPoint? = null,
    val rationale: String,
    val basedOnFrameId: String
) {
    init { require(actionId.isNotBlank()); require(rationale.isNotBlank()); require(basedOnFrameId.isNotBlank()) }
}

sealed interface ActionGateResult {
    data object Allowed : ActionGateResult
    data class Rejected(val reason: String) : ActionGateResult
}

/** Fail-closed gate: only fresh, in-game, sufficiently grounded actions can reach the executor. */
object ActionPreconditionGate {
    fun validate(
        observation: GameObservation,
        action: PlannedGameAction,
        nowEpochMs: Long,
        maxFrameAgeMs: Long = 1_500L,
        minimumConfidence: Float = 0.90f
    ): ActionGateResult {
        require(maxFrameAgeMs >= 0)
        require(minimumConfidence in 0f..1f)
        if (observation.screenState != GameScreenState.IN_GAME) return ActionGateResult.Rejected("not_in_game")
        if (action.basedOnFrameId != observation.frame.frameId) return ActionGateResult.Rejected("frame_mismatch")
        val age = nowEpochMs - observation.frame.capturedAtEpochMs
        if (age < 0 || age > maxFrameAgeMs) return ActionGateResult.Rejected("stale_frame")
        if (action.type == GameActionType.NO_OP) return ActionGateResult.Allowed
        if (action.type == GameActionType.BUY_SHOP_SLOT) {
            val index = action.targetIndex ?: return ActionGateResult.Rejected("missing_shop_slot")
            val slot = observation.shop.firstOrNull { it.slot == index } ?: return ActionGateResult.Rejected("shop_slot_unobserved")
            val champion = slot.championId ?: return ActionGateResult.Rejected("unknown_champion")
            if (champion.value.isNullOrBlank()) return ActionGateResult.Rejected("unknown_champion")
            if (champion.frameId != observation.frame.frameId) return ActionGateResult.Rejected("stale_champion_observation")
            if (champion.confidence < minimumConfidence) return ActionGateResult.Rejected("low_champion_confidence")
            val cost = slot.cost ?: return ActionGateResult.Rejected("unknown_cost")
            val gold = observation.gold ?: return ActionGateResult.Rejected("unknown_gold")
            if (cost.frameId != observation.frame.frameId) return ActionGateResult.Rejected("stale_cost_observation")
            if (gold.frameId != observation.frame.frameId) return ActionGateResult.Rejected("stale_gold_observation")
            if (cost.value == null || cost.confidence < minimumConfidence) return ActionGateResult.Rejected("unknown_cost")
            if (cost.value !in 1..7) return ActionGateResult.Rejected("invalid_shop_cost")
            if (gold.value == null || gold.confidence < minimumConfidence) return ActionGateResult.Rejected("unknown_gold")
            if (gold.value < cost.value) return ActionGateResult.Rejected("insufficient_gold")
            val stage = observation.stage
            if (stage == null || stage.frameId != observation.frame.frameId ||
                stage.confidence !in minimumConfidence..1f || stage.value == null ||
                !Regex("[1-9]-[1-7]").matches(stage.value))
                return ActionGateResult.Rejected("purchase_stage_unverified")
        }
        if (action.type == GameActionType.MOVE_UNIT) {
            return ActionGateResult.Rejected("move_action_requires_board_identity_verifier")
        }
        if (action.type in setOf(
                GameActionType.BUY_XP,
                GameActionType.REFRESH_SHOP,
                GameActionType.SELL_BOARD_UNIT,
                GameActionType.SELL_BENCH_UNIT,
                GameActionType.EQUIP_ITEM
            )
        ) {
            return ActionGateResult.Rejected("action_preconditions_not_implemented")
        }
        if (action.type == GameActionType.CHOOSE_AUGMENT) {
            val index = action.targetIndex ?: return ActionGateResult.Rejected("missing_augment_index")
            val choice = observation.augmentChoices.getOrNull(index) ?: return ActionGateResult.Rejected("augment_unobserved")
            if (choice?.value.isNullOrBlank() || (choice?.confidence ?: 0f) < minimumConfidence) {
                return ActionGateResult.Rejected("augment_uncertain")
            }
            if (choice.frameId != observation.frame.frameId) return ActionGateResult.Rejected("stale_augment_observation")
        }
        return ActionGateResult.Allowed
    }
}