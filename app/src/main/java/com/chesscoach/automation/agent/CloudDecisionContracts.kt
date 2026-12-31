package com.chesscoach.automation.agent

import java.util.Base64

/**
 * Provider-neutral cloud inference boundary. The Android client packages only the
 * current frame plus a bounded match history; API credentials must live on the
 * server side and must never be embedded in the APK.
 */
data class MatchMemoryEntry(
    val stage: String?,
    val gold: Int?,
    val level: Int?,
    val chosenAugments: List<String>,
    val ownedChampionIds: List<String>,
    val lastConfirmedActions: List<String>
)

data class CloudFramePayload(
    val frameId: String,
    val mimeType: String,
    val base64Data: String,
    val width: Int,
    val height: Int
) {
    init {
        require(frameId.isNotBlank())
        require(mimeType == "image/jpeg" || mimeType == "image/png")
        require(base64Data.isNotBlank())
        require(base64Data.length <= 12_000_000) { "frame_payload_too_large" }
        val decodedSize = try { Base64.getDecoder().decode(base64Data).size } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("invalid_frame_base64")
        }
        require(decodedSize in 1..8_000_000) { "decoded_frame_payload_too_large_or_empty" }
        require(width > 0 && height > 0)
    }
}

data class CloudDecisionRequest(
    val requestId: String,
    val productId: String = "jcc_cn",
    val region: String = "CN",
    val setId: Int = 19,
    val gamePatch: String,
    val locale: String = "zh_CN",
    val frame: FrameDescriptor,
    val frameImage: CloudFramePayload,
    val screenState: GameScreenState,
    val recentMemory: List<MatchMemoryEntry>,
    val observation: GameObservation,
    val allowedActions: Set<GameActionType>
) {
    init {
        require(requestId.isNotBlank())
        require(productId == "jcc_cn" && region == "CN" && setId == 19 && locale == "zh_CN")
        require(gamePatch.isNotBlank())
        require(recentMemory.size <= 30)
        require(frame.frameId == observation.frame.frameId)
        require(frameImage.frameId == frame.frameId)
        require(frameImage.width == frame.width && frameImage.height == frame.height)
    }
}

data class CloudDecisionResponse(
    val requestId: String,
    val action: PlannedGameAction,
    val strategicSummary: String,
    val uncertainty: List<String>,
    val requiresFreshObservation: Boolean
)

fun interface CloudDecisionProvider {
    suspend fun decide(request: CloudDecisionRequest): CloudDecisionResponse
}

enum class ActionExecutionStatus { EXECUTED, REJECTED, FAILED, UNKNOWN }

data class ActionExecutionReport(
    val actionId: String,
    val status: ActionExecutionStatus,
    val beforeFrameId: String,
    val afterFrameId: String?,
    val evidence: String
)

enum class VerificationStatus { CONFIRMED, NOT_CONFIRMED, INCONCLUSIVE }

data class ActionVerification(
    val status: VerificationStatus,
    val reason: String
)

/** Conservative verifier. An executor acknowledgement alone never proves a game action succeeded. */
object ActionResultVerifier {
    fun verify(
        action: PlannedGameAction,
        report: ActionExecutionReport,
        before: GameObservation,
        after: GameObservation?
    ): ActionVerification {
        if (report.actionId != action.actionId) return ActionVerification(VerificationStatus.INCONCLUSIVE, "action_id_mismatch")
        if (action.basedOnFrameId != before.frame.frameId || report.beforeFrameId != before.frame.frameId) {
            return ActionVerification(VerificationStatus.INCONCLUSIVE, "before_frame_provenance_mismatch")
        }
        if (report.status == ActionExecutionStatus.REJECTED || report.status == ActionExecutionStatus.FAILED) {
            return ActionVerification(VerificationStatus.NOT_CONFIRMED, "executor_did_not_complete")
        }
        if (report.status == ActionExecutionStatus.UNKNOWN) return ActionVerification(VerificationStatus.INCONCLUSIVE, "executor_outcome_unknown")
        if (after == null || report.afterFrameId == null) return ActionVerification(VerificationStatus.INCONCLUSIVE, "missing_after_frame")
        if (after.frame.frameId != report.afterFrameId || after.frame.frameId == before.frame.frameId) {
            return ActionVerification(VerificationStatus.INCONCLUSIVE, "after_frame_not_fresh")
        }
        if (after.frame.capturedAtEpochMs <= before.frame.capturedAtEpochMs) {
            return ActionVerification(VerificationStatus.INCONCLUSIVE, "after_frame_timestamp_not_newer")
        }
        if (after.screenState != GameScreenState.IN_GAME) return ActionVerification(VerificationStatus.INCONCLUSIVE, "game_state_changed")
        return when (action.type) {
            GameActionType.BUY_SHOP_SLOT -> {
                val oldStage = before.stage
                val newStage = after.stage
                if (oldStage == null || newStage == null || oldStage.value == null ||
                    oldStage.frameId != before.frame.frameId || newStage.frameId != after.frame.frameId ||
                    oldStage.confidence !in .90f..1f || newStage.confidence !in .90f..1f ||
                    !Regex("[1-9]-[1-7]").matches(oldStage.value) || oldStage.value != newStage.value) {
                    return ActionVerification(VerificationStatus.INCONCLUSIVE, "purchase_stage_unverified_or_changed")
                }
                val slotIndex = action.targetIndex
                val cost = slotIndex?.let { index -> before.shop.firstOrNull { it.slot == index }?.cost }
                val oldGold = before.gold
                val newGold = after.gold
                val costValue = cost?.value
                val oldGoldValue = oldGold?.value
                val newGoldValue = newGold?.value
                if (cost == null || costValue == null || oldGold == null || oldGoldValue == null ||
                    newGold == null || newGoldValue == null ||
                    cost.frameId != before.frame.frameId || oldGold.frameId != before.frame.frameId ||
                    newGold.frameId != after.frame.frameId ||
                    cost.confidence < 0.90f || oldGold.confidence < 0.90f ||
                    newGold.confidence < 0.90f ||
                    costValue !in 1..7 || oldGoldValue < costValue || newGoldValue < 0
                ) {
                    ActionVerification(VerificationStatus.INCONCLUSIVE, "purchase_evidence_incomplete")
                } else if (oldGoldValue - newGoldValue != costValue) {
                    ActionVerification(VerificationStatus.NOT_CONFIRMED, "purchase_cost_delta_mismatch")
                } else {
                    // Gold alone is not proof that the purchased unit entered the
                    // player's board/bench. Require a second, frame-bound identity
                    // signal: the purchased champion's observed owned-unit count
                    // must increase. Empty/partial board evidence stays inconclusive.
                    fun reliableOwnedChampionCounts(observation: GameObservation): Map<String, Int>? {
                        // A list of detected portraits is only partial evidence.
                        // Require explicit full board+bench coverage for this frame.
                        if (!observation.boardEvidenceComplete) return null
                        val ids = observation.board.map { unit ->
                            val champion = unit.championId ?: return null
                            val id = champion.value ?: return null
                            if (id.isBlank() || champion.frameId != observation.frame.frameId ||
                                champion.confidence < 0.90f
                            ) return null
                            id
                        }
                        return ids.groupingBy { it }.eachCount()
                    }
                    val beforeChampion = before.shop.firstOrNull { it.slot == slotIndex }?.championId
                    val championId = beforeChampion?.takeIf {
                        it.frameId == before.frame.frameId && it.confidence in .90f..1f
                    }?.value
                    val oldCounts = reliableOwnedChampionCounts(before)
                    val newCounts = reliableOwnedChampionCounts(after)
                    if (championId.isNullOrBlank() || oldCounts == null || newCounts == null) {
                        ActionVerification(VerificationStatus.INCONCLUSIVE, "purchase_owned_unit_evidence_incomplete")
                    } else if ((newCounts[championId] ?: 0) > (oldCounts[championId] ?: 0)) {
                        ActionVerification(VerificationStatus.CONFIRMED, "gold_delta_and_owned_champion_increase")
                    } else {
                        ActionVerification(VerificationStatus.INCONCLUSIVE, "purchase_owned_champion_increase_not_observed")
                    }
                }
            }
            GameActionType.BUY_XP -> {
                val oldGold = before.gold
                val newGold = after.gold
                val oldXp = before.experience
                val newXp = after.experience
                val oldLevel = before.level
                val newLevel = after.level
                val evidenceIsFreshAndConfident =
                    oldGold?.frameId == before.frame.frameId && newGold?.frameId == after.frame.frameId &&
                    oldXp?.frameId == before.frame.frameId && newXp?.frameId == after.frame.frameId &&
                    oldLevel?.frameId == before.frame.frameId && newLevel?.frameId == after.frame.frameId &&
                    listOf(oldGold, newGold, oldXp, newXp, oldLevel, newLevel).all { it != null && it.confidence >= 0.90f && it.value != null }
                if (!evidenceIsFreshAndConfident) {
                    ActionVerification(VerificationStatus.INCONCLUSIVE, "xp_purchase_evidence_incomplete")
                } else if (newGold!!.value!! < oldGold!!.value!! &&
                    (newXp!!.value!! > oldXp!!.value!! || newLevel!!.value!! > oldLevel!!.value!!)
                ) {
                    ActionVerification(VerificationStatus.CONFIRMED, "gold_and_experience_or_level_delta_observed")
                } else {
                    ActionVerification(VerificationStatus.INCONCLUSIVE, "xp_purchase_effect_not_fully_observed")
                }
            }
            GameActionType.REFRESH_SHOP -> {
                fun completeReliableShop(observation: GameObservation): List<String>? {
                    if (observation.shop.size != 5 || observation.shop.map { it.slot }.toSet() != (0..4).toSet()) return null
                    val ids = observation.shop.sortedBy { it.slot }.map { slot ->
                        val champion = slot.championId ?: return null
                        val id = champion.value ?: return null
                        if (id.isBlank() || champion.frameId != observation.frame.frameId || champion.confidence < 0.90f) return null
                        id
                    }
                    return ids
                }
                val oldShop = completeReliableShop(before)
                val newShop = completeReliableShop(after)
                if (oldShop == null || newShop == null) {
                    ActionVerification(VerificationStatus.INCONCLUSIVE, "shop_evidence_incomplete")
                } else if (oldShop != newShop) {
                    ActionVerification(VerificationStatus.CONFIRMED, "reliable_shop_contents_changed")
                } else ActionVerification(VerificationStatus.INCONCLUSIVE, "shop_change_not_observed")
            }
            GameActionType.CHOOSE_AUGMENT -> ActionVerification(
                VerificationStatus.INCONCLUSIVE,
                "augment_selection_requires_explicit_selected_augment_observation"
            )
            GameActionType.NO_OP -> ActionVerification(VerificationStatus.CONFIRMED, "no_op")
            else -> ActionVerification(VerificationStatus.INCONCLUSIVE, "action_requires_visual_specific_verifier")
        }
    }
}