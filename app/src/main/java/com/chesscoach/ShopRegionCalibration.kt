package com.chesscoach

import java.util.Collections

/**
 * Explicit gate between screen-wide champion-name hypotheses and shop-slot evidence.
 *
 * A calibration must come from a measured, device/build-specific shop panel.
 * No default coordinates are supplied: until calibration exists, callers cannot
 * promote a five-name row to actionable shop observations.
 */
class ShopRegionCalibration(
    val calibrationId: String,
    val gameBuild: String,
    val screenAspectRatio: Float,
    val roiLeft: Float,
    val roiTop: Float,
    val roiRight: Float,
    val roiBottom: Float,
    slotCentersX: List<Float>,
    val slotCenterY: Float,
    val slotHalfWidth: Float,
    val slotHalfHeight: Float,
    val verifiedOnDevice: Boolean
) {
    /** Defensive immutable snapshot: callers cannot mutate trusted shop geometry after validation. */
    val slotCentersX: List<Float> = Collections.unmodifiableList(slotCentersX.toList())

    fun copy(
        calibrationId: String = this.calibrationId,
        gameBuild: String = this.gameBuild,
        screenAspectRatio: Float = this.screenAspectRatio,
        roiLeft: Float = this.roiLeft,
        roiTop: Float = this.roiTop,
        roiRight: Float = this.roiRight,
        roiBottom: Float = this.roiBottom,
        slotCentersX: List<Float> = this.slotCentersX,
        slotCenterY: Float = this.slotCenterY,
        slotHalfWidth: Float = this.slotHalfWidth,
        slotHalfHeight: Float = this.slotHalfHeight,
        verifiedOnDevice: Boolean = this.verifiedOnDevice
    ) = ShopRegionCalibration(
        calibrationId, gameBuild, screenAspectRatio, roiLeft, roiTop, roiRight, roiBottom,
        slotCentersX, slotCenterY, slotHalfWidth, slotHalfHeight, verifiedOnDevice
    )

    operator fun component1() = calibrationId
    operator fun component2() = gameBuild
    operator fun component3() = screenAspectRatio
    operator fun component4() = roiLeft
    operator fun component5() = roiTop
    operator fun component6() = roiRight
    operator fun component7() = roiBottom
    operator fun component8() = slotCentersX
    operator fun component9() = slotCenterY
    operator fun component10() = slotHalfWidth
    operator fun component11() = slotHalfHeight
    operator fun component12() = verifiedOnDevice

    override fun equals(other: Any?): Boolean = other is ShopRegionCalibration &&
        calibrationId == other.calibrationId && gameBuild == other.gameBuild &&
        screenAspectRatio == other.screenAspectRatio && roiLeft == other.roiLeft &&
        roiTop == other.roiTop && roiRight == other.roiRight && roiBottom == other.roiBottom &&
        slotCentersX == other.slotCentersX && slotCenterY == other.slotCenterY &&
        slotHalfWidth == other.slotHalfWidth && slotHalfHeight == other.slotHalfHeight &&
        verifiedOnDevice == other.verifiedOnDevice

    override fun hashCode(): Int {
        var result = calibrationId.hashCode()
        result = 31 * result + gameBuild.hashCode()
        result = 31 * result + screenAspectRatio.hashCode()
        result = 31 * result + roiLeft.hashCode()
        result = 31 * result + roiTop.hashCode()
        result = 31 * result + roiRight.hashCode()
        result = 31 * result + roiBottom.hashCode()
        result = 31 * result + slotCentersX.hashCode()
        result = 31 * result + slotCenterY.hashCode()
        result = 31 * result + slotHalfWidth.hashCode()
        result = 31 * result + slotHalfHeight.hashCode()
        result = 31 * result + verifiedOnDevice.hashCode()
        return result
    }

    override fun toString(): String = "ShopRegionCalibration(calibrationId=$calibrationId, gameBuild=$gameBuild, screenAspectRatio=$screenAspectRatio, roiLeft=$roiLeft, roiTop=$roiTop, roiRight=$roiRight, roiBottom=$roiBottom, slotCentersX=$slotCentersX, slotCenterY=$slotCenterY, slotHalfWidth=$slotHalfWidth, slotHalfHeight=$slotHalfHeight, verifiedOnDevice=$verifiedOnDevice)"

    data class Validation(
        val accepted: Boolean,
        val reason: String,
        val slots: List<ShopSlotObservation> = emptyList(),
        val calibrationId: String? = null,
        val gameBuild: String? = null,
        val frameId: String? = null
    )

    /**
     * Restricts screen-wide OCR hypotheses to the five measured shop-card centers.
     * This is especially important on the mobile client: the shop is in the upper
     * portion of the landscape frame, while board labels may form a competing row.
     * Identity/confidence checks remain in validate(); this method is geometry only.
     */
    fun matchesCandidateRowGeometry(row: ShopChampionDiagnostics.RowHypothesis): Boolean {
        if (!verifiedOnDevice || slotCentersX.size != 5 ||
            !slotCenterY.isFinite() || !slotHalfWidth.isFinite() || !slotHalfHeight.isFinite() ||
            slotHalfWidth <= 0f || slotHalfHeight <= 0f || row.candidates.size != 5) return false
        val ordered = row.candidates.sortedBy { it.normalizedCenterX }
        return ordered.indices.all { index ->
            val candidate = ordered[index]
            candidate.normalizedCenterX.isFinite() && candidate.normalizedCenterY.isFinite() &&
                kotlin.math.abs(candidate.normalizedCenterX - slotCentersX[index]) <= slotHalfWidth &&
                kotlin.math.abs(candidate.normalizedCenterY - slotCenterY) <= slotHalfHeight
        }
    }

    fun validate(
        row: ShopChampionDiagnostics.RowHypothesis,
        frameId: String,
        actualWidth: Int,
        actualHeight: Int,
        actualGameBuild: String,
        minConfidence: Float = 0.85f
    ): Validation {
        if (frameId.isBlank()) return Validation(false, "缺少原始画面帧标识")
        if (!verifiedOnDevice) return Validation(false, "商店区域尚未经过真机校准")
        if (calibrationId.isBlank() || gameBuild.isBlank() || actualGameBuild.isBlank()) {
            return Validation(false, "缺少游戏构建版本或校准标识")
        }
        if (gameBuild != actualGameBuild) {
            return Validation(false, "当前游戏构建版本与商店校准不一致")
        }
        if (actualWidth <= 0 || actualHeight <= 0 ||
            !screenAspectRatio.isFinite() || screenAspectRatio <= 1f ||
            kotlin.math.abs(actualWidth.toFloat() / actualHeight - screenAspectRatio) > 0.04f) {
            return Validation(false, "当前屏幕方向或宽高比与校准不一致")
        }
        if (roiLeft !in 0f..1f || roiTop !in 0f..1f ||
            roiRight !in 0f..1f || roiBottom !in 0f..1f ||
            roiLeft >= roiRight || roiTop >= roiBottom ||
            listOf(roiLeft, roiTop, roiRight, roiBottom, slotCenterY,
                slotHalfWidth, slotHalfHeight, minConfidence).any { !it.isFinite() } ||
            slotCentersX.size != 5 || slotCentersX.any { !it.isFinite() || it !in roiLeft..roiRight } ||
            slotCentersX != slotCentersX.sorted() ||
            slotCentersX.zipWithNext().any { (left, right) -> right - left < 2f * slotHalfWidth } ||
            slotCenterY - slotHalfHeight < roiTop || slotCenterY + slotHalfHeight > roiBottom ||
            slotHalfWidth <= 0f || slotHalfHeight <= 0f ||
            slotHalfWidth > 0.2f || slotHalfHeight > 0.2f ||
            minConfidence !in 0f..1f) {
            return Validation(false, "校准参数无效")
        }
        if (row.candidates.size != 5) return Validation(false, "候选数量不是五个槽位")
        val ordered = row.candidates.sortedBy { it.normalizedCenterX }
        if (ordered.any {
                !it.normalizedCenterX.isFinite() || !it.normalizedCenterY.isFinite() ||
                    !it.confidence.isFinite() || it.confidence < minConfidence ||
                    it.championId.isBlank() || it.cost !in 1..7
            }) {
            return Validation(false, "候选置信度、弈子身份或费用不可靠")
        }
        val slots = mutableListOf<ShopSlotObservation>()
        for (index in 0 until 5) {
            val candidate = ordered[index]
            val centerX = slotCentersX[index]
            if (candidate.normalizedCenterX !in (centerX - slotHalfWidth)..(centerX + slotHalfWidth) ||
                candidate.normalizedCenterY !in (slotCenterY - slotHalfHeight)..(slotCenterY + slotHalfHeight) ||
                candidate.normalizedCenterX !in roiLeft..roiRight ||
                candidate.normalizedCenterY !in roiTop..roiBottom) {
                return Validation(false, "候选行与已校准商店槽位位置不匹配")
            }
            slots += ShopSlotObservation(index, candidate.championId, candidate.cost, candidate.confidence)
        }
        return Validation(true, "五个候选均落入已验证的商店槽位", slots, calibrationId, gameBuild, frameId)
    }
}
