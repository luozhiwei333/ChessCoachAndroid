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
        val normalizedBoxHeight: Float = 0f,
        val matchMethod: String = "exact",
        val identityScore: Float = 1f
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
        // Normalize each alias once per frame, never once per alias per OCR line.
        // Preserve collisions between champions instead of overwriting by key.
        val aliases = catalog.entries.flatMap { entry ->
            (entry.aliases + entry.name).map { normalize(it) }.distinct()
                .filter { it.isNotEmpty() }.map { it to entry }
        }
        return lines.mapNotNull { line ->
            if (!line.confidence.isFinite() || line.confidence !in minConfidence..1f ||
                line.left < 0 || line.top < 0 || line.right > imageWidth || line.bottom > imageHeight ||
                line.left >= line.right || line.top >= line.bottom) return@mapNotNull null
            val text = normalize(line.text)
            // Actual S19 includes 蔚、烬、霞、洛. Single glyphs are eligible
            // only as whole labels with the stricter confidence floor.
            if (text.length == 1 && line.confidence < .90f) return@mapNotNull null
            val match = findChampionMatch(text, aliases) ?: return@mapNotNull null
            Candidate(
                championId = match.entry.id,
                championName = match.entry.name,
                cost = match.entry.cost,
                normalizedCenterX = ((line.left.toFloat() + line.right) / 2f / imageWidth).coerceIn(0f, 1f),
                normalizedCenterY = ((line.top.toFloat() + line.bottom) / 2f / imageHeight).coerceIn(0f, 1f),
                confidence = (line.confidence * match.identityScore).coerceIn(0f, 1f),
                text = line.text,
                normalizedBoxWidth = ((line.right - line.left).coerceAtLeast(0)).toFloat() / imageWidth,
                normalizedBoxHeight = ((line.bottom - line.top).coerceAtLeast(0)).toFloat() / imageHeight,
                matchMethod = match.method,
                identityScore = match.identityScore
            )
        }
    }

    /**
     * Candidate rows must overlap one of the broad upper/lower shop search bands.
     * The upper band includes the elevated five-card shop layout observed in the
     * user's S19 recording (champion labels around y=0.38). These are still only
     * search bands, not a confirmed shop classification.
     */
    fun keepRowsInCandidateBands(
        rows: List<RowHypothesis>,
        upperStart: Float = 0.08f,
        upperEnd: Float = 0.50f,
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

    private data class ChampionTextMatch(
        val entry: ChampionCatalogEntry,
        val method: String,
        val identityScore: Float
    )

    /**
     * Whole normalized label matching remains primary; a uniquely embedded alias
     * is diagnostic-only. A one-edit fallback is allowed
     * only for aliases of 3+ characters and only when one champion is uniquely
     * closest. Fuzzy matches are down-weighted rather than treated as exact.
     */
    private fun findChampionMatch(
        text: String,
        aliases: List<Pair<String, ChampionCatalogEntry>>
    ): ChampionTextMatch? {
        // Only a complete normalized label can supply exact trial identity.
        val wholeMatches = aliases.filter { (alias, _) -> alias == text }
            .map { it.second }.distinctBy { it.id }
        if (wholeMatches.size > 1) return null
        wholeMatches.singleOrNull()?.let { return ChampionTextMatch(it, "exact", 1f) }

        val containedMatches = aliases.filter { (key, _) ->
            key.length >= 2 && text.contains(key)
        }.map { it.second }.distinctBy { it.id }
        if (containedMatches.size > 1) return null
        // Do not promote concatenated OCR to verified shop evidence (0.85 floor).
        containedMatches.singleOrNull()?.let {
            return ChampionTextMatch(it, "contained_alias", 0.80f)
        }

        val bestByChampion = mutableMapOf<String, Pair<ChampionCatalogEntry, Int>>()
        for ((key, entry) in aliases) {
            if (key.length < 3 || text.isEmpty()) continue
            var bestDistance = 2
            val lengths = (key.length - 1..key.length + 1).filter { it > 0 }
            for (windowLength in lengths) {
                if (windowLength > text.length) continue
                for (start in 0..text.length - windowLength) {
                    val distance = levenshteinAtMostOne(key, text.substring(start, start + windowLength))
                    if (distance < bestDistance) bestDistance = distance
                    if (bestDistance == 0) break
                }
                if (bestDistance == 0) break
            }
            if (bestDistance <= 1) {
                val previous = bestByChampion[entry.id]
                if (previous == null || bestDistance < previous.second) {
                    bestByChampion[entry.id] = entry to bestDistance
                }
            }
        }
        if (bestByChampion.isEmpty()) return null
        val bestDistance = bestByChampion.values.minOf { it.second }
        val winners = bestByChampion.values.filter { it.second == bestDistance }
        if (winners.size != 1) return null
        return ChampionTextMatch(winners.single().first, "fuzzy_1_edit", 0.88f)
    }

    /** Returns 0, 1, or 2 (meaning more than one edit is required). */
    private fun levenshteinAtMostOne(a: String, b: String): Int {
        if (kotlin.math.abs(a.length - b.length) > 1) return 2
        var i = 0
        var j = 0
        var edits = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) {
                i++
                j++
            } else {
                edits++
                if (edits > 1) return 2
                when {
                    a.length > b.length -> i++
                    b.length > a.length -> j++
                    else -> { i++; j++ }
                }
            }
        }
        if (i < a.length || j < b.length) edits++
        return if (edits <= 1) edits else 2
    }

    private val separators = Regex("[\\s\\p{Punct}，。！？、；：‘’“”【】（）《》·]+")

    internal fun normalize(value: String): String = value.lowercase().replace(separators, "")
}
