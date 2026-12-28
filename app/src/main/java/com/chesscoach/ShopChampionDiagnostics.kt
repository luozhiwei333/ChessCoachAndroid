package com.chesscoach

/**
 * Screen-wide diagnostic only: finds OCR lines that resemble known S19 CN
 * champion names and records normalized coordinates. It deliberately does
 * not classify a line as a shop slot; board/bench/opponent text can match too.
 */
object ShopChampionDiagnostics {
    data class Candidate(
        val championId: String,
        val championName: String,
        val cost: Int,
        val normalizedCenterX: Float,
        val normalizedCenterY: Float,
        val confidence: Float,
        val text: String,
        val normalizedBoxWidth: Float = 0f,
        val normalizedBoxHeight: Float = 0f
    )

    data class RowHypothesis(
        val candidates: List<Candidate>,
        val normalizedCenterY: Float,
        val verticalBand: String,
        val spacingCoefficientOfVariation: Float
    )

    fun findCandidates(
        lines: List<OcrLine>,
        imageWidth: Int,
        imageHeight: Int,
        catalog: ChampionCatalog,
        minConfidence: Float = 0.70f
    ): List<Candidate> {
        if (imageWidth <= 0 || imageHeight <= 0 || minConfidence !in 0f..1f) return emptyList()
        val aliases = catalog.nameToEntry().entries
            .sortedByDescending { normalize(it.key).length }
            .filter { normalize(it.key).length >= 2 }
        return lines.mapNotNull { line ->
            if (line.confidence < minConfidence) return@mapNotNull null
            val text = normalize(line.text)
            val match = aliases.firstOrNull { (alias, _) ->
                val key = normalize(alias)
                key.isNotEmpty() && text.contains(key)
            } ?: return@mapNotNull null
            val entry = match.value
            Candidate(
                championId = entry.id,
                championName = entry.name,
                cost = entry.cost,
                normalizedCenterX = ((line.left + line.right) / 2f / imageWidth).coerceIn(0f, 1f),
                normalizedCenterY = ((line.top + line.bottom) / 2f / imageHeight).coerceIn(0f, 1f),
                confidence = line.confidence,
                text = line.text,
                normalizedBoxWidth = ((line.right - line.left).coerceAtLeast(0)).toFloat() / imageWidth,
                normalizedBoxHeight = ((line.bottom - line.top).coerceAtLeast(0)).toFloat() / imageHeight
            )
        }
    }

    /**
     * Candidate rows must overlap one of the broad upper/lower shop search bands.
     * These are still only search bands, not a confirmed shop classification.
     */
    fun keepRowsInCandidateBands(
        rows: List<RowHypothesis>,
        upperStart: Float = 0.08f,
        upperEnd: Float = 0.32f,
        lowerStart: Float = 0.76f,
        lowerEnd: Float = 0.99f
    ): List<RowHypothesis> {
        if (upperStart !in 0f..1f || upperEnd !in 0f..1f ||
            lowerStart !in 0f..1f || lowerEnd !in 0f..1f ||
            upperStart >= upperEnd || lowerStart >= lowerEnd) return emptyList()
        return rows.filter { row ->
            row.normalizedCenterY in upperStart..upperEnd ||
                row.normalizedCenterY in lowerStart..lowerEnd
        }
    }

    /**
     * Produces a weak geometric hypothesis for a five-card horizontal row.
     * This is not proof that the row is the shop: board labels and bench OCR
     * can also form rows. Repeated champion IDs are allowed because geometry
     * identifies separate slots; identity must not be used as a slot count.
     */
    fun findFiveCardRowHypotheses(
        candidates: List<Candidate>,
        maxVerticalSpread: Float = 0.055f,
        minHorizontalSpan: Float = 0.42f,
        maxGapVariation: Float = 0.65f
    ): List<RowHypothesis> {
        if (maxVerticalSpread <= 0f || minHorizontalSpan !in 0f..1f ||
            maxGapVariation < 0f || candidates.size < 5) return emptyList()

        val rows = mutableListOf<RowHypothesis>()
        val seeds = candidates.sortedBy { it.normalizedCenterY }
        for (seed in seeds) {
            val band = seeds.filter {
                kotlin.math.abs(it.normalizedCenterY - seed.normalizedCenterY) <= maxVerticalSpread
            }
            val byX = band.sortedBy { it.normalizedCenterX }
            val distinctX = mutableListOf<Candidate>()
            for (candidate in byX) {
                val previous = distinctX.lastOrNull()
                if (previous == null ||
                    kotlin.math.abs(candidate.normalizedCenterX - previous.normalizedCenterX) > 0.045f) {
                    distinctX.add(candidate)
                } else if (candidate.confidence > previous.confidence) {
                    distinctX[distinctX.lastIndex] = candidate
                }
            }
            if (distinctX.size < 5) continue

            for (start in 0..distinctX.size - 5) {
                val five = distinctX.subList(start, start + 5)
                val gaps = (0 until 4).map {
                    five[it + 1].normalizedCenterX - five[it].normalizedCenterX
                }
                val mean = gaps.average().toFloat()
                if (mean <= 0f || five.last().normalizedCenterX - five.first().normalizedCenterX < minHorizontalSpan) continue
                val variance = gaps.map { (it - mean) * (it - mean) }.average().toFloat()
                val cv = kotlin.math.sqrt(variance) / mean
                if (cv > maxGapVariation) continue
                val centerY = five.map { it.normalizedCenterY }.average().toFloat()
                val bandName = when {
                    centerY < 0.33f -> "top"
                    centerY > 0.67f -> "bottom"
                    else -> "middle"
                }
                val hypothesis = RowHypothesis(five.toList(), centerY, bandName, cv)
                if (rows.none { old ->
                    old.candidates.map { it.normalizedCenterX }.zip(five.map { it.normalizedCenterX })
                        .all { (a, b) -> kotlin.math.abs(a - b) < 0.02f } &&
                        old.candidates.size == five.size &&
                        kotlin.math.abs(old.normalizedCenterY - centerY) < 0.025f
                }) rows.add(hypothesis)
            }
        }
        return rows.sortedWith(compareBy<RowHypothesis> { it.spacingCoefficientOfVariation }
            .thenByDescending { it.candidates.minOf { c -> c.confidence } })
    }

    private fun normalize(value: String): String =
        value.lowercase().replace(Regex("[\\s\\p{Punct}，。！？、；：‘’“”【】（）《》·]+"), "")
}
