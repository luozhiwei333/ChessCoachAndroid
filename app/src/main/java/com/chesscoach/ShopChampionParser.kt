package com.chesscoach

/**
 * Converts OCR text into five shop slots only when a version-pinned CN
 * champion catalog identifies exactly one champion in each slot.
 *
 * This parser is intentionally separate from screen-region detection: callers
 * must pass OCR lines from a calibrated shop crop, not arbitrary full-screen text.
 */
object ShopChampionParser {
    data class Result(
        val slots: List<ShopSlotObservation>,
        val complete: Boolean,
        val reason: String
    )

    fun parse(
        lines: List<OcrLine>,
        cropWidth: Int,
        catalog: ChampionCatalog,
        minConfidence: Float = 0.85f
    ): Result {
        if (cropWidth <= 0 || minConfidence !in 0f..1f) {
            return Result(emptyList(), false, "商店识别区域或置信度参数无效")
        }
        val aliases = catalog.nameToEntry().entries
            .sortedByDescending { normalize(it.key).length }
            .filter { normalize(it.key).isNotEmpty() }
        val bySlot = (0..4).map { slot ->
            val left = slot * cropWidth / 5f
            val right = (slot + 1) * cropWidth / 5f
            val matches = lines.asSequence()
                .filter { it.confidence in minConfidence..1f && it.left >= left && it.right <= right &&
                    it.left < it.right && it.top >= 0 && it.top < it.bottom }
                .flatMap { line ->
                    val text = normalize(line.text)
                    aliases.asSequence().filter { (alias, _) ->
                        val normalizedAlias = normalize(alias)
                        if (normalizedAlias.length == 1) {
                            text == normalizedAlias && line.confidence in .90f..1f
                        } else normalizedAlias.isNotEmpty() && text.contains(normalizedAlias)
                    }.map { (_, entry) -> entry to line.confidence }
                }
                .groupBy { it.first.id }
                .map { (_, rows) -> rows.maxBy { it.second } }
            matches
        }

        val slots = bySlot.mapIndexed { index, matches ->
            if (matches.size == 1) {
                val (entry, confidence) = matches.single()
                ShopSlotObservation(index, entry.id, entry.cost, confidence)
            } else {
                ShopSlotObservation(index, null, null, 0f)
            }
        }
        val complete = slots.size == 5 && slots.all { it.unitId != null }
        val reason = when {
            complete -> "五个商店槽位均匹配到唯一国服弈子"
            bySlot.any { it.size > 1 } -> "至少一个槽位匹配到多个不同弈子，拒绝猜测"
            else -> "商店槽位存在未识别弈子"
        }
        return Result(slots, complete, reason)
    }


    /**
     * Converts a geometrically stable five-label row into five diagnostic slots.
     * This does NOT prove the row is the shop; callers must keep it diagnostic-only
     * until the actual shop panel/slot borders have been independently confirmed.
     */
    fun parseStableCandidateRow(
        row: ShopChampionDiagnostics.RowHypothesis,
        minConfidence: Float = 0.85f,
        maxGapVariation: Float = 0.65f,
        maxVerticalSpread: Float = 0.04f
    ): Result {
        if (minConfidence !in 0f..1f || maxGapVariation < 0f ||
            maxVerticalSpread <= 0f || row.candidates.size != 5) {
            return Result(emptyList(), false, "候选行参数无效或不是恰好五个槽位")
        }
        val ordered = row.candidates.sortedBy { it.normalizedCenterX }
        if (ordered.any { it.championId.isBlank() || it.cost !in 1..7 ||
                it.confidence !in minConfidence..1f ||
                it.normalizedCenterX !in 0f..1f || it.normalizedCenterY !in 0f..1f }) {
            return Result(emptyList(), false, "候选行包含低置信度或无效弈子")
        }
        val gaps = (0 until 4).map { ordered[it + 1].normalizedCenterX - ordered[it].normalizedCenterX }
        if (gaps.any { it <= 0.045f } ||
            ordered.last().normalizedCenterX - ordered.first().normalizedCenterX < 0.42f) {
            return Result(emptyList(), false, "五个候选槽位横向间距或覆盖范围异常")
        }
        val meanGap = gaps.average().toFloat()
        val variance = gaps.map { (it - meanGap) * (it - meanGap) }.average().toFloat()
        val cv = if (meanGap > 0f) kotlin.math.sqrt(variance) / meanGap else Float.POSITIVE_INFINITY
        val verticalSpread = ordered.maxOf { it.normalizedCenterY } - ordered.minOf { it.normalizedCenterY }
        if (cv > maxGapVariation || verticalSpread > maxVerticalSpread) {
            return Result(emptyList(), false, "五格几何排列不稳定")
        }
        val slots = ordered.mapIndexed { index, candidate ->
            ShopSlotObservation(index, candidate.championId, candidate.cost, candidate.confidence)
        }
        return Result(slots, true, "五个候选槽位均匹配；仅为稳定候选行，尚未确认商店")
    }

    private fun normalize(value: String): String =
        value.lowercase().replace(Regex("[\\s\\p{Punct}，。！？、；：‘’“”【】（）《》·]+"), "")
}
