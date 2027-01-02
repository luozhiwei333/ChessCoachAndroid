package com.chesscoach

/**
 * Same-frame, calibrated OCR coverage for incomplete shop rows. Missing OCR is
 * never evidence of an empty/sold slot. This does not produce FrameShopEvidence.
 */
internal object ShopNameCoverage {
    data class Key(val championId: String, val cost: Int)
    enum class State { EXACT, NO_LABEL, WEAK, AMBIGUOUS, UNRENDERED }
    data class Slot(val index: Int, val state: State, val key: Key? = null)
    enum class FirstLabelChange { ABSENT_WITH_OTHERS_UNCHANGED, UNCHANGED, INCONCLUSIVE }

    data class Result(val slots: List<Slot>) {
        fun exactQuote(): List<Key>? =
            slots.takeIf { it.map { slot -> slot.index } == (0..4).toList() && it.all { slot ->
                slot.state == State.EXACT && slot.key != null
            } }?.mapNotNull { it.key }

        fun compareFirstAfter(before: List<Key>, selected: Int = 0): FirstLabelChange {
            if (selected !in 0..4 || before.size != 5 || slots.map { it.index } != (0..4).toList() ||
                (0..4).any { it != selected && (slots[it].state != State.EXACT || slots[it].key != before[it]) })
                return FirstLabelChange.INCONCLUSIVE
            return when {
                slots[selected].state == State.NO_LABEL -> FirstLabelChange.ABSENT_WITH_OTHERS_UNCHANGED
                slots[selected].state == State.EXACT && slots[selected].key == before[selected] -> FirstLabelChange.UNCHANGED
                else -> FirstLabelChange.INCONCLUSIVE
            }
        }
    }

    fun inspect(
        candidates: List<ShopChampionDiagnostics.Candidate>,
        calibration: ShopRegionCalibration,
        width: Int, height: Int, gameBuild: String,
        quality: ShopSlotVisualQuality.Result
    ): Result? {
        val xs = calibration.slotCentersX
        val y = calibration.slotCenterY
        val halfX = calibration.slotHalfWidth
        val halfY = calibration.slotHalfHeight
        if (!calibration.verifiedOnDevice || calibration.calibrationId.isBlank() ||
            gameBuild.isBlank() || calibration.gameBuild != gameBuild || width <= 0 || height <= 0 ||
            !calibration.screenAspectRatio.isFinite() || calibration.screenAspectRatio <= 1f ||
            kotlin.math.abs(width.toFloat() / height - calibration.screenAspectRatio) > .04f ||
            xs.size != 5 || halfX !in .001f..0.2f || halfY !in .001f..0.2f ||
            calibration.roiLeft !in 0f..1f || calibration.roiTop !in 0f..1f ||
            calibration.roiRight !in 0f..1f || calibration.roiBottom !in 0f..1f ||
            calibration.roiLeft >= calibration.roiRight || calibration.roiTop >= calibration.roiBottom ||
            y - halfY < calibration.roiTop || y + halfY > calibration.roiBottom ||
            !y.isFinite() || xs.any { !it.isFinite() || it !in calibration.roiLeft..calibration.roiRight } ||
            xs.zipWithNext().any { (a, b) -> b - a < 2 * halfX } ||
            quality.slots.map { it.index }.sorted() != (0..4).toList()
        ) return null

        fun positions(c: ShopChampionDiagnostics.Candidate): List<Int> {
            if (c.normalizedCenterX !in calibration.roiLeft..calibration.roiRight ||
                c.normalizedCenterY !in calibration.roiTop..calibration.roiBottom ||
                kotlin.math.abs(c.normalizedCenterY - y) > halfY) return emptyList()
            return xs.indices.filter { kotlin.math.abs(c.normalizedCenterX - xs[it]) <= halfX }
        }
        val mapped = candidates.map { it to positions(it) }.filter { it.second.isNotEmpty() }
        return Result(xs.indices.map { index ->
            val q = quality.slots.single { it.index == index }
            val hits = mapped.filter { index in it.second }
            val keys = hits.map { Key(it.first.championId, it.first.cost) }.distinct()
            when {
                q.appearsUnrendered || q.sampleCount <= 0 -> Slot(index, State.UNRENDERED)
                hits.isEmpty() -> Slot(index, State.NO_LABEL)
                hits.any { it.second.size != 1 } || keys.size > 1 -> Slot(index, State.AMBIGUOUS)
                keys.single().championId.isBlank() || keys.single().cost !in 1..7 ->
                    Slot(index, State.WEAK)
                hits.none { it.first.matchMethod == "exact" && it.first.confidence in .85f..1f } ->
                    Slot(index, State.WEAK)
                else -> Slot(index, State.EXACT, keys.single())
            }
        })
    }
}
