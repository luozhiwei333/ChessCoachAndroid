package com.chesscoach

import com.chesscoach.MobileHudCrop.Field

/** Locate missing lines only. All extra reads use the original capture, never an old crop. */
internal object MobileHudRetry {
    // Do not start optional native work near the agent's 1.5 s freshness boundary.
    private const val MAX_START_AGE_MS = 1_150L
    private const val EXTRA_BUDGET_MS = 200L

    suspend fun readMissing(
        lines: List<OcrLine>,
        width: Int,
        height: Int,
        frameId: String,
        pixels: MobileHudEvidence,
        capturedAtMs: Long,
        now: () -> Long,
        active: () -> Boolean,
        recognize: suspend (MobileHudCrop) -> Pair<String, Float>?
    ): List<OcrLine> {
        if (!pixels.matches(frameId, width, height) || !active()) return emptyList()
        val start = now()
        if (start - capturedAtMs !in 0L..MAX_START_AGE_MS) return emptyList()
        val scale = width / pixels.width
        val result = mutableListOf<OcrLine>()
        val missing = listOfNotNull(
            Field.GOLD.takeIf { pixels.gold != null },
            Field.LEVEL.takeIf { pixels.level != null },
            Field.XP.takeIf { pixels.experience != null && pixels.target != null }
        ).filterNot { MobileHudConsensus.hasLine(it, lines, width, height) }
        val hasAnchor = MobileHudConsensus.hasLine(Field.PURCHASE, lines, width, height)
        if (pixels.gold == null && pixels.level == null && pixels.experience == null) return emptyList()
        val fields = if (hasAnchor) missing else listOf(Field.PURCHASE) + missing
        for (field in fields) {
            if (!active()) return emptyList()
            val time = now()
            if (time - start !in 0L until EXTRA_BUDGET_MS ||
                time - capturedAtMs !in 0L..MAX_START_AGE_MS) break
            val value = when (field) {
                Field.PURCHASE -> 1
                Field.GOLD -> pixels.gold
                Field.LEVEL -> pixels.level
                Field.XP -> pixels.experience
            }
            val crop = MobileHudCrop.forField(field, pixels.width, pixels.height, value) ?: continue
            val reading = recognize(crop)
            val line = reading?.let { (text, confidence) ->
                OcrLine(text, crop.left * scale, crop.top * scale,
                    crop.right * scale, crop.bottom * scale, confidence)
            }
            // Never feed arbitrary model output into stage, labels or the shop.
            if (line == null || !MobileHudConsensus.hasLine(field, listOf(line), width, height)) {
                if (field == Field.PURCHASE) break
                continue
            }
            result.add(line)
        }
        if (!active() || now() - capturedAtMs !in 0L..1_500L) return emptyList()
        return result
    }
}
