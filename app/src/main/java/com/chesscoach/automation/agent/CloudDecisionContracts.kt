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
                } else if (oldGoldValue - newGoldValue == costValue) {
                    ActionVerification(VerificationStatus.CONFIRMED, "gold_delta_matches_observed_shop_cost")
                } else {
                    ActionVerification(VerificationStatus.NOT_CONFIRMED, "purchase_cost_delta_mismatch")
                }
            }
            GameActionType.BUY_XP -> {
                val oldGold = before.gold?.value
                val newGold = after.gold?.value
                if (oldGold == null || newGold == null) ActionVerification(VerificationStatus.INCONCLUSIVE, "gold_delta_unknown")
                else if (newGold < oldGold) ActionVerification(VerificationStatus.CONFIRMED, "gold_decreased_after_xp_purchase")
                else ActionVerification(VerificationStatus.NOT_CONFIRMED, "xp_purchase_not_reflected")
            }
            GameActionType.REFRESH_SHOP -> {
                if (before.shop.size != 5 || after.shop.size != 5) ActionVerification(VerificationStatus.INCONCLUSIVE, "shop_not_fully_observed")
                else if (before.shop.map { it.championId?.value } != after.shop.map { it.championId?.value }) {
                    ActionVerification(VerificationStatus.CONFIRMED, "shop_contents_changed")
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