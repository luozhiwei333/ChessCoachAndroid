package com.chesscoach

/**
 * Structured, time-stamped observations used by the strategy engine.
 *
 * Recognition must preserve uncertainty: a missing or low-confidence value
 * must never be silently converted into a guessed game value.
 */
enum class ObservationSource {
    OCR,
    TEMPLATE_MATCH,
    OBJECT_DETECTION,
    USER_CONFIRMED
}

data class ObservedValue<T>(
    val value: T?,
    val confidence: Float,
    val source: ObservationSource,
    val capturedAtMs: Long
) {
    init {
        require(confidence in 0f..1f) { "confidence must be between 0 and 1" }
        require(capturedAtMs >= 0L) { "capturedAtMs must not be negative" }
    }

    fun isReliable(minConfidence: Float = 0.85f): Boolean =
        value != null && confidence >= minConfidence
}

data class BoardPosition(
    val row: Int,
    val column: Int
) {
    init {
        require(row >= 0)
        require(column >= 0)
    }
}

data class UnitObservation(
    val unitId: String,
    val starLevel: Int,
    val position: BoardPosition?,
    val itemIds: List<String> = emptyList(),
    val isOnBoard: Boolean
) {
    init {
        require(unitId.isNotBlank())
        require(starLevel in 1..3)
    }
}

data class ShopSlotObservation(
    val slotIndex: Int,
    val unitId: String?,
    val cost: Int?,
    val confidence: Float
) {
    init {
        require(slotIndex in 0..4)
        require(cost == null || cost in 1..7)
        require(confidence in 0f..1f)
    }
}

data class GameSnapshot(
    val capturedAtMs: Long,
    val stage: ObservedValue<String>,
    val playerLevel: ObservedValue<Int>,
    val experience: ObservedValue<Int>,
    val gold: ObservedValue<Int>,
    val health: ObservedValue<Int>,
    val shop: List<ShopSlotObservation>,
    val boardUnits: List<UnitObservation>,
    val benchUnits: List<UnitObservation>,
    val inventoryItemIds: List<String>,
    val augmentIds: List<String>,
    val activeTraitIds: List<String>,
    val isCombat: ObservedValue<Boolean>
) {
    init {
        require(capturedAtMs >= 0L)
        require(shop.size <= 5)
        require(shop.map { it.slotIndex }.distinct().size == shop.size)
    }

    /**
     * A snapshot is decision-ready only when the economy and round context
     * are reliable. Board/shop completeness is checked separately per action.
     */
    fun hasReliableEconomy(minConfidence: Float = 0.85f): Boolean =
        stage.isReliable(minConfidence) &&
            playerLevel.isReliable(minConfidence) &&
            gold.isReliable(minConfidence) &&
            health.isReliable(minConfidence)
}

enum class CoachActionType {
    BUY_UNIT,
    SELL_UNIT,
    LEVEL_UP,
    REROLL,
    EQUIP_ITEM,
    MOVE_UNIT,
    HOLD_GOLD,
    SCOUT_OPPONENT,
    NO_ACTION
}

data class CoachAction(
    val type: CoachActionType,
    val targetId: String? = null,
    val quantity: Int? = null,
    val explanation: String,
    val requiresUserConfirmation: Boolean = true
)

data class DecisionPlan(
    val basedOnSnapshotAtMs: Long,
    val confidence: Float,
    val actions: List<CoachAction>,
    val missingInformation: List<String> = emptyList(),
    val rationale: String
) {
    init {
        require(basedOnSnapshotAtMs >= 0L)
        require(confidence in 0f..1f)
    }

    val isActionable: Boolean
        get() = confidence >= 0.85f && missingInformation.isEmpty()
}
