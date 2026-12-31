package com.chesscoach

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Recognition-only diagnostic crops. No synthetic OCR boxes or action permissions. */
internal object ShopTargetedNameRetry {
    data class Crop(val slot: Int, val left: Int, val top: Int, val right: Int, val bottom: Int)

    fun plan(calibration: ShopRegionCalibration, coverage: ShopNameCoverage.Result,
             candidates: List<ShopChampionDiagnostics.Candidate>, width: Int, height: Int): List<Crop> {
        if (width < 1000 || height <= 0 || !calibration.verifiedOnDevice ||
            calibration.slotCentersX.size != 5 ||
            calibration.slotCentersX.any { it !in 0f..1f } ||
            calibration.slotHalfWidth !in .001f.. .2f || calibration.slotHalfHeight !in .001f.. .2f ||
            calibration.slotCenterY !in 0f.. .5f ||
            !calibration.screenAspectRatio.isFinite() ||
            abs(width.toFloat()/height-calibration.screenAspectRatio) > .04f ||
            coverage.slots.map { it.index } != (0..4).toList()) return emptyList()
        val gaps = calibration.slotCentersX.zipWithNext { a,b -> b-a }.sorted()
        val pitch = (gaps[1]+gaps[2])/2f
        if (pitch !in .10f.. .23f || gaps.any { !it.isFinite() || abs(it-pitch) > .20f*pitch })
            return emptyList()
        val anchors = coverage.slots.filter { it.state == ShopNameCoverage.State.EXACT }.mapNotNull { slot ->
            val key = slot.key ?: return@mapNotNull null
            val candidate = candidates.filter { c ->
                c.championId == key.championId && c.cost == key.cost && c.matchMethod == "exact" &&
                    c.confidence in .90f..1f && c.normalizedBoxWidth in .005f..(.74f*pitch) &&
                    c.normalizedBoxHeight in .01f.. .08f &&
                    abs(c.normalizedCenterX-calibration.slotCentersX[slot.index]) <= calibration.slotHalfWidth &&
                    abs(c.normalizedCenterY-calibration.slotCenterY) <= calibration.slotHalfHeight
            }.singleOrNull() ?: return@mapNotNull null
            (candidate.normalizedCenterX-candidate.normalizedBoxWidth/2f-slot.index*pitch) to
                candidate.normalizedCenterY
        }
        if (anchors.size < 2) return emptyList()
        val xs=anchors.map { it.first }.sorted()
        val ys=anchors.map { it.second }.sorted()
        if (xs.last()-xs.first() > .08f*pitch || ys.last()-ys.first() > .02f) return emptyList()
        val left0=xs[xs.size/2]
        val centerY=ys[ys.size/2]
        // Real long labels need nearly the whole name strip. Keep it separate
        // from the price region which begins near .78 of the measured pitch.
        return coverage.slots.filter { it.state in setOf(ShopNameCoverage.State.NO_LABEL,
            ShopNameCoverage.State.WEAK) }.mapNotNull { slot ->
            val nameLeft=left0+slot.index*pitch
            val left=nameLeft-.035f*pitch
            val right=nameLeft+.71f*pitch
            val top=centerY-.033f
            val bottom=centerY+.033f
            if (left < 0f || right > 1f || top < 0f || bottom > .5f ||
                calibration.slotCentersX[slot.index] !in left..right) return@mapNotNull null
            Crop(slot.index,floor(left*width).toInt(),floor(top*height).toInt(),
                ceil(right*width).toInt(),ceil(bottom*height).toInt())
        }.take(2)
    }

    fun exactCandidate(catalog: ChampionCatalog, reading: Pair<String,Float>?): ShopNameCoverage.Key? {
        if (reading == null || reading.second !in .90f..1f) return null
        // Normalize punctuation/whitespace consistently with the whole-label OCR matcher.
        // No fuzzy/substring candidates are accepted.
        fun normalize(value: String) = value.lowercase()
            .replace(Regex("[\\s\\p{Punct}，。！？、；：‘’“”【】（）《》·]+"), "")
        val text = normalize(reading.first)
        if (text.isBlank()) return null
        val matching = catalog.entries.filter { entry ->
            (entry.aliases+entry.name).any { normalize(it) == text }
        }.distinctBy { it.id }.singleOrNull() ?: return null
        if (matching.id.isBlank() || matching.cost !in 1..7) return null
        return ShopNameCoverage.Key(matching.id,matching.cost)
    }
}
