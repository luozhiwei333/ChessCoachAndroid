package com.chesscoach

/** Conservative parser for the three horizontal augment cards. */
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

        // OCR can split a card title across lines. Merge only within its normalized column.
        val slotLines = (0 until SLOT_COUNT).associateWith { slot ->
            lines.filter { line ->
                if (line.confidence < MIN_TEXT_CONFIDENCE) return@filter false
                val centerX = (line.left + line.right) / 2f / imageWidth
                if (centerX !in 0f..1f) return@filter false
                (centerX * SLOT_COUNT).toInt().coerceIn(0, SLOT_COUNT - 1) == slot
            }.sortedWith(compareBy<OcrLine> { it.top }.thenBy { it.left })
        }

        val hits = mutableListOf<Hit>()
        val ambiguousSlots = mutableListOf<Int>()
        for (slot in 0 until SLOT_COUNT) {
            val cardLines = slotLines[slot].orEmpty()
            if (cardLines.isEmpty()) continue
            val combinedText = normalize(cardLines.joinToString("") { it.text })
            val matches = catalog.filter { (key, _, _) -> combinedText.contains(key) }
            if (matches.map { it.second }.distinct().size > 1) {
                ambiguousSlots.add(slot + 1)
                continue
            }
            val match = matches.firstOrNull() ?: continue
            hits.add(Hit(slot, match.second, match.third, cardLines.minOf { it.confidence }))
        }
        if (hits.isEmpty() && ambiguousSlots.isEmpty()) {
            return AugmentChoiceResult(emptyList(), false, "未匹配到当前赛季强化符文名称")
        }
        if (ambiguousSlots.isNotEmpty()) return AugmentChoiceResult(
            hits.map { AugmentChoice(it.slot, it.id, it.name, it.confidence) },
            false,
            "第${ambiguousSlots.joinToString("、")}个卡片区域出现多个符文名称，暂不判定"
        )
        val choices = hits.map { AugmentChoice(it.slot, it.id, it.name, it.confidence) }
        if (choices.map { it.augmentId }.distinct().size != choices.size) {
            return AugmentChoiceResult(choices, false, "不同卡片识别到相同符文ID，暂不推荐")
        }
        if (choices.size != SLOT_COUNT) return AugmentChoiceResult(
            choices, false, "只可靠识别到${choices.size}个卡片，需要完整识别三个选项"
        )
        return AugmentChoiceResult(choices.sortedBy { it.slot }, true, null)
    }


    /**
     * Fuses OCR card-title reads with per-card icon-template results.
     * Visual results are accepted only when the template matcher passes both
     * absolute-score and runner-up-gap thresholds. Conflicting OCR and icon
     * identities are rejected instead of silently preferring either source.
     */
    fun parseWithVisualFallback(
        lines: List<OcrLine>,
        imageWidth: Int,
        aliases: Map<String, String>,
        visualBySlot: Map<Int, AugmentIconMatcher.Result>
    ): AugmentChoiceResult {
        val textResult = parse(lines, imageWidth, aliases)
        if (textResult.complete) {
            val conflict = textResult.choices.firstOrNull { choice ->
                val visual = visualBySlot[choice.slot]?.takeIf { it.reliable }?.best
                visual != null && visual.id != choice.augmentId
            }
            return if (conflict == null) textResult else AugmentChoiceResult(
                textResult.choices, false, "第" + (conflict.slot + 1) + "个符文的文字与图标识别冲突，拒绝猜测"
            )
        }
        if (textResult.reason?.contains("多个符文名称") == true) return textResult
        if (aliases.isEmpty()) return textResult

        val merged = mutableListOf<AugmentChoice>()
        for (slot in 0 until SLOT_COUNT) {
            val textChoice = textResult.choices.firstOrNull { it.slot == slot }
            val visualResult = visualBySlot[slot]
            val visual = visualResult?.takeIf { it.reliable }?.best
            if (textChoice != null) {
                if (visual != null && visual.id != textChoice.augmentId) {
                    return AugmentChoiceResult(
                        merged + textChoice, false,
                        "第" + (slot + 1) + "个符文的文字与图标识别冲突，拒绝猜测"
                    )
                }
                merged.add(textChoice)
                continue
            }
            if (visual == null) continue
            val catalogName = aliases.entries.firstOrNull { it.value == visual.id }?.key
                ?: continue
            merged.add(AugmentChoice(slot, visual.id, catalogName, visual.score))
        }
        if (merged.map { it.augmentId }.distinct().size != merged.size) {
            return AugmentChoiceResult(merged, false, "不同卡片识别到相同符文ID，暂不推荐")
        }
        if (merged.size != SLOT_COUNT) {
            return AugmentChoiceResult(
                merged.sortedBy { it.slot }, false,
                "文字与可靠图标合并后仍只识别到" + merged.size + "个选项；其余卡片保持未知"
            )
        }
        return AugmentChoiceResult(merged.sortedBy { it.slot }, true, null)
    }

    private fun normalize(value: String): String = value.lowercase()
        .replace(Regex("[\\s\\p{Punct}，。！？、；：‘’“”【】（）《》·]+"), "")
}
