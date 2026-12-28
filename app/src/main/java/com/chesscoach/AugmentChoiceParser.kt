package com.chesscoach

/**
 * Conservative parser for a three-choice augment screen.
 *
 * The caller supplies the current-season CN augment alias -> stable ID map.
 * We deliberately do not infer a choice from an icon or arbitrary OCR text:
 * only catalogued names with adequate OCR confidence are accepted.
 */
data class AugmentChoice(
    val slot: Int,
    val augmentId: String,
    val displayName: String,
    val confidence: Float
)

data class AugmentChoiceResult(
    val choices: List<AugmentChoice>,
    val complete: Boolean,
    val reason: String?
)

object AugmentChoiceParser {
    private const val MIN_TEXT_CONFIDENCE = 0.78f

    /**
     * aliases maps season-specific displayed names/aliases to stable augment IDs.
     * The three cards are clustered by their horizontal OCR positions, so
     * descriptions on the same card do not become extra choices.
     */
    fun parse(
        lines: List<OcrLine>,
        imageWidth: Int,
        aliases: Map<String, String>
    ): AugmentChoiceResult {
        if (imageWidth <= 0) return AugmentChoiceResult(emptyList(), false, "画面尺寸无效")
        if (aliases.isEmpty()) return AugmentChoiceResult(emptyList(), false, "当前赛季强化符文词库缺失")

        val normalizedAliases = aliases.entries
            .mapNotNull { (name, id) ->
                val key = normalize(name)
                if (key.length < 2 || id.isBlank()) null else Triple(key, id, name)
            }
            .sortedByDescending { it.first.length }

        data class Hit(val x: Float, val id: String, val name: String, val confidence: Float)
        val hits = lines.mapNotNull { line ->
            if (line.confidence < MIN_TEXT_CONFIDENCE) return@mapNotNull null
            val text = normalize(line.text)
            if (text.isBlank()) return@mapNotNull null
            val alias = normalizedAliases.firstOrNull { (key, _, _) -> text.contains(key) }
                ?: return@mapNotNull null
            val x = ((line.left + line.right) / 2f / imageWidth).coerceIn(0f, 1f)
            Hit(x, alias.second, alias.third, line.confidence)
        }.sortedBy { it.x }

        if (hits.isEmpty()) return AugmentChoiceResult(emptyList(), false, "未匹配到当前赛季强化符文名称")

        // Collapse repeated OCR detections of the same title/name on a card.
        val byId = hits.groupBy { it.id }.values.map { same ->
            same.maxBy { it.confidence }
        }.sortedBy { it.x }

        // Three options must occupy three distinct horizontal card regions.
        // A wide separation threshold avoids treating title + description as
        // separate cards while remaining resolution-independent.
        val groups = mutableListOf<MutableList<Hit>>()
        for (hit in byId) {
            val last = groups.lastOrNull()
            if (last == null || hit.x - last.map { it.x }.average().toFloat() > 0.16f) {
                groups.add(mutableListOf(hit))
            } else {
                last.add(hit)
            }
        }
        if (groups.size != 3) {
            return AugmentChoiceResult(
                groups.mapIndexedNotNull { index, group ->
                    val best = group.maxBy { it.confidence }
                    AugmentChoice(index, best.id, best.name, best.confidence)
                },
                false,
                "只可靠定位到${groups.size}个选项区域，需要完整识别三个选项"
            )
        }

        val choices = groups.mapIndexed { index, group ->
            val best = group.maxBy { it.confidence }
            AugmentChoice(index, best.id, best.name, best.confidence)
        }
        if (choices.map { it.augmentId }.distinct().size != 3) {
            return AugmentChoiceResult(choices, false, "三个选项存在重复识别，暂不推荐")
        }
        return AugmentChoiceResult(choices, true, null)
    }

    private fun normalize(value: String): String =
        value.lowercase()
            .replace(Regex("[\\s\\p{Punct}，。！？、；：‘’“”【】（）《》·]+"), "")
}
