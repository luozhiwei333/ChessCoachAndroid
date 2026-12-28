package com.chesscoach

/**
 * Conservative parser for the three horizontal augment cards.
 * Coordinates are normalized by the actual OCR bitmap width.
 */
data class AugmentChoice(val slot: Int, val augmentId: String, val displayName: String, val confidence: Float)
data class AugmentChoiceResult(val choices: List<AugmentChoice>, val complete: Boolean, val reason: String?)

object AugmentChoiceParser {
    private const val MIN_TEXT_CONFIDENCE = 0.78f
    private const val SLOT_COUNT = 3

    fun parse(lines: List<OcrLine>, imageWidth: Int, aliases: Map<String, String>): AugmentChoiceResult {
        if (imageWidth <= 0) return AugmentChoiceResult(emptyList(), false, "画面尺寸无效")
        if (aliases.isEmpty()) return AugmentChoiceResult(emptyList(), false, "当前赛季强化符文词库缺失")
        val catalog = aliases.entries.mapNotNull { (name, id) ->
            val key = normalize(name)
            if (key.length < 2 || id.isBlank()) null else Triple(key, id, name)
        }.sortedByDescending { it.first.length }
        data class Hit(val slot: Int, val id: String, val name: String, val confidence: Float)
        val hits = lines.mapNotNull { line ->
            if (line.confidence < MIN_TEXT_CONFIDENCE) return@mapNotNull null
            val text = normalize(line.text)
            val alias = catalog.firstOrNull { (key, _, _) -> text.contains(key) } ?: return@mapNotNull null
            val centerX = (line.left + line.right) / 2f / imageWidth
            if (centerX !in 0f..1f) return@mapNotNull null
            val slot = (centerX * SLOT_COUNT).toInt().coerceIn(0, SLOT_COUNT - 1)
            Hit(slot, alias.second, alias.third, line.confidence)
        }
        if (hits.isEmpty()) return AugmentChoiceResult(emptyList(), false, "未匹配到当前赛季强化符文名称")

        val choices = mutableListOf<AugmentChoice>()
        val ambiguousSlots = mutableListOf<Int>()
        for (slot in 0 until SLOT_COUNT) {
            val slotHits = hits.filter { it.slot == slot }
            if (slotHits.isEmpty()) continue
            if (slotHits.map { it.id }.distinct().size > 1) { ambiguousSlots.add(slot + 1); continue }
            val best = slotHits.maxBy { it.confidence }
            choices.add(AugmentChoice(slot, best.id, best.name, best.confidence))
        }
        if (ambiguousSlots.isNotEmpty()) return AugmentChoiceResult(
            choices, false, "第${ambiguousSlots.joinToString("、")}个卡片区域出现多个符文名称，暂不判定"
        )
        if (choices.map { it.augmentId }.distinct().size != choices.size) {
            return AugmentChoiceResult(choices, false, "不同卡片识别到相同符文ID，暂不推荐")
        }
        if (choices.size != SLOT_COUNT) return AugmentChoiceResult(
            choices, false, "只可靠识别到${choices.size}个卡片，需要完整识别三个选项"
        )
        return AugmentChoiceResult(choices.sortedBy { it.slot }, true, null)
    }

    private fun normalize(value: String): String = value.lowercase()
        .replace(Regex("[\\s\\p{Punct}，。！？、；：‘’“”【】（）《》·]+"), "")
}
