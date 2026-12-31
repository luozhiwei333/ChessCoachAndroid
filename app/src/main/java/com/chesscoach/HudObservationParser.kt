package com.chesscoach

/**
 * Engine-neutral OCR line. Coordinates are in the same pixel space as the
 * bitmap passed to the OCR engine, allowing ML Kit and PaddleOCR to share
 * the same conservative game-state parser.
 */
data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val confidence: Float = 0f
)

/**
 * Explicit labels or independent OCR and pixel agreement in the same HUD region.
 * The visual detector alone never confirms a game screen or an economy value.
 */
data class HudObservation(
    val stage: ObservedValue<String>,
    val gold: ObservedValue<Int>,
    val health: ObservedValue<Int>,
    val level: ObservedValue<Int>,
    val experience: ObservedValue<Int>,
    val isLikelyGameScreen: Boolean,
    val recognizedLineCount: Int
)

object HudObservationParser {
    private const val MIN_CONFIDENCE = 0.85f

    private val overlayMarkers = listOf(
        "金铲铲AI棋手", "疑似对局画面", "未确认处于真实对局画面",
        "关键数据缺失", "暂不编造", "商店买卖", "棋子管理",
        "经济升级", "装备分配", "阵容规划", "站位调整",
        "已暂停运营建议", "请回到对局棋盘", "第十版", "第十一版"
    )

    private val gameMarkers = listOf(
        "商店", "刷新", "购买经验", "买经验", "备战席", "羁绊",
        "装备", "选秀", "强化符文", "棋子", "弈子", "出售",
        "等待战斗结束", "金币", "等级"
    )

    fun parse(lines: List<OcrLine>, imageWidth: Int, imageHeight: Int, nowMs: Long): HudObservation =
        parseFrame(lines, imageWidth, imageHeight, nowMs, "", null)

    internal fun parseFrame(
        lines: List<OcrLine>, imageWidth: Int, imageHeight: Int, nowMs: Long,
        frameId: String, visual: MobileHudEvidence?
    ): HudObservation {
        val clean = lines.filterNot { line ->
            overlayMarkers.any { marker -> line.text.contains(marker, ignoreCase = true) }
        }
        val stage = parseStage(clean, imageWidth, imageHeight, nowMs)
        // A stage badge alone is insufficient to confirm a live game screen.
        val likelyGame = stage.isReliable(MIN_CONFIDENCE) && clean.any { line ->
            line.confidence in MIN_CONFIDENCE..1f && gameMarkers.any { line.text.contains(it) }
        }
        val pixels = visual?.takeIf { likelyGame && it.matches(frameId, imageWidth, imageHeight) }
        val matches = pixels?.let { MobileHudConsensus.confirm(clean, imageWidth, imageHeight, it) }
        val gold = parseLabelledInt(clean, listOf("金币", "金钱"), 0..200, nowMs, pixels?.gold, matches?.gold)
        val health = parseLabelledInt(clean, listOf("生命值", "血量"), 0..100, nowMs)
        val level = parseLabelledInt(clean, listOf("等级", "人口"), 1..11, nowMs, pixels?.level, matches?.level)
        val experience = parseLabelledInt(clean, listOf("经验"), 0..100, nowMs, pixels?.experience, matches?.xp)

        return HudObservation(stage, gold, health, level, experience, likelyGame, clean.size)
    }

    private fun parseStage(
        lines: List<OcrLine>,
        width: Int,
        height: Int,
        nowMs: Long
    ): ObservedValue<String> {
        if (width <= 0 || height <= 0) return unknown(nowMs)
        val pattern = Regex("(?:阶段\\s*)?([1-9]\\s*[-－.]\\s*[1-7])")
        val candidates = lines.mapNotNull { line ->
            if (line.left < 0 || line.top < 0 || line.right > width || line.bottom > height ||
                line.left >= line.right || line.top >= line.bottom) return@mapNotNull null
            val centerY = (line.top + line.bottom) / 2f / height
            val centerX = (line.left + line.right) / 2f / width
            // The game stage badge is in the top HUD band on the captured 1280x576 frame.
            // Keep this normalized so the same ROI works for the 2x retry bitmap.
            if (centerY !in 0.0f..0.15f || centerX !in 0.12f..0.88f) return@mapNotNull null
            if (!line.confidence.isFinite() || line.confidence !in MIN_CONFIDENCE..1f) {
                return@mapNotNull null
            }
            val match = pattern.matchEntire(line.text.trim()) ?: return@mapNotNull null
            val stage = match.groupValues[1].filterNot(Char::isWhitespace).replace('－', '-').replace('.', '-')
            stage to line.confidence
        }
        val stage = candidates.map { it.first }.distinct().singleOrNull() ?: return unknown(nowMs)
        return observed(stage, candidates.minOf { it.second }, nowMs)
    }

    private fun parseLabelledInt(
        lines: List<OcrLine>,
        labels: List<String>,
        allowed: IntRange,
        nowMs: Long,
        pixelValue: Int? = null,
        corroborated: MobileHudConsensus.Match? = null
    ): ObservedValue<Int> {
        val labelPattern = labels.joinToString("|") { Regex.escape(it) }
        val after = Regex("(?:$labelPattern)\\s*[:：]?\\s*(\\d{1,3})", RegexOption.IGNORE_CASE)
        val before = Regex("(\\d{1,3})\\s*(?:$labelPattern)", RegexOption.IGNORE_CASE)
        val votes = lines.mapNotNull { line ->
            if (line.confidence !in MIN_CONFIDENCE..1f) return@mapNotNull null
            val text = line.text.trim()
            // Reject prices and offers such as "购买经验 4" and "获得 10 金币".
            val match = after.matchEntire(text) ?: before.matchEntire(text) ?: return@mapNotNull null
            val value = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            MobileHudConsensus.Match(value, line.confidence)
        } + listOfNotNull(corroborated)
        val value = votes.map { it.value }.distinct().singleOrNull() ?: return unknown(nowMs)
        if (value !in allowed || (pixelValue != null && pixelValue != value)) return unknown(nowMs)
        return observed(value, votes.minOf { it.confidence }, nowMs)
    }

    private fun <T> observed(value: T, confidence: Float, nowMs: Long) =
        ObservedValue(value, confidence, ObservationSource.OCR, nowMs)

    private fun <T> unknown(nowMs: Long) =
        ObservedValue<T>(null, 0f, ObservationSource.OCR, nowMs)
}
