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
            .filter { normalize(it.key).length >= 2 }
        val bySlot = (0..4).map { slot ->
            val left = slot * cropWidth / 5f
            val right = (slot + 1) * cropWidth / 5f
            val matches = lines.asSequence()
                .filter { it.confidence >= minConfidence && it.left >= left && it.right <= right }
                .flatMap { line ->
                    val text = normalize(line.text)
                    aliases.asSequence().filter { (alias, _) ->
                        val normalizedAlias = normalize(alias)
                        normalizedAlias.isNotEmpty() && text.contains(normalizedAlias)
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

    private fun normalize(value: String): String =
        value.lowercase().replace(Regex("[\\s\\p{Punct}，。！？、；：‘’“”【】（）《》·]+"), "")
}
