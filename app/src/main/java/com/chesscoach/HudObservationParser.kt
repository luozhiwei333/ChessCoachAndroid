package com.chesscoach

import android.graphics.Rect
import com.google.mlkit.vision.text.Text

/**
 * Conservative HUD parser.
 *
 * Coordinates are normalized against the actual captured bitmap, not fixed
 * pixel thresholds. Only explicitly labelled numeric values are accepted;
 * unlabelled numbers elsewhere on the screen are deliberately ignored.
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

    fun parse(lines: List<Text.Line>, imageWidth: Int, imageHeight: Int, nowMs: Long): HudObservation {
        val clean = lines.filterNot { line ->
            overlayMarkers.any { marker -> line.text.contains(marker, ignoreCase = true) }
        }
        val stage = parseStage(clean, imageWidth, imageHeight, nowMs)
        val gold = parseLabelledInt(clean, listOf("金币", "金钱"), 0..200, nowMs)
        val health = parseLabelledInt(clean, listOf("生命值", "血量"), 0..100, nowMs)
        val level = parseLabelledInt(clean, listOf("等级", "人口"), 1..11, nowMs)
        val experience = parseLabelledInt(clean, listOf("经验"), 0..100, nowMs)
        val text = clean.joinToString("\n") { it.text }
        // A narrow stage badge is a strong signal even when ML Kit returns one line.
        val likelyGame = stage.isReliable(MIN_CONFIDENCE) &&
            (gameMarkers.any { text.contains(it, ignoreCase = true) } || clean.isNotEmpty())

        return HudObservation(
            stage, gold, health, level, experience, likelyGame, clean.size
        )
    }

    private fun parseStage(
        lines: List<Text.Line>,
        width: Int,
        height: Int,
        nowMs: Long
    ): ObservedValue<String> {
        if (width <= 0 || height <= 0) return unknown(nowMs)
        val pattern = Regex("(?:阶段\\s*)?([1-6]\\s*[-－]\\s*[1-7])")
        val candidate = lines.firstNotNullOfOrNull { line ->
            val box = line.boundingBox ?: return@firstNotNullOfOrNull null
            val centerY = (box.top + box.bottom) / 2f / height
            val centerX = (box.left + box.right) / 2f / width
            // Stage HUD is expected in the upper band; use proportions so
            // portrait/landscape and different capture sizes share one rule.
            // On the 1280x576 mobile landscape capture, the stage badge is near
            // the bottom-center (around y=0.90), not the top.
            if (centerY !in 0.18f..0.98f || centerX !in 0.12f..0.88f) return@firstNotNullOfOrNull null
            val match = pattern.find(line.text) ?: return@firstNotNullOfOrNull null
            match.groupValues[1].replace(" ", "").replace('－', '-')
        }
        return if (candidate != null) observed(candidate, 0.92f, nowMs) else unknown(nowMs)
    }

    private fun parseLabelledInt(
        lines: List<Text.Line>,
        labels: List<String>,
        allowed: IntRange,
        nowMs: Long
    ): ObservedValue<Int> {
        val labelPattern = labels.joinToString("|") { Regex.escape(it) }
        val after = Regex("(?:$labelPattern)\\s*[:：]?\\s*(\\d{1,3})", RegexOption.IGNORE_CASE)
        val before = Regex("(\\d{1,3})\\s*(?:$labelPattern)", RegexOption.IGNORE_CASE)
        for (line in lines) {
            val match = after.find(line.text) ?: before.find(line.text) ?: continue
            val value = match.groupValues[1].toIntOrNull() ?: continue
            if (value in allowed) return observed(value, 0.90f, nowMs)
        }
        return unknown(nowMs)
    }

    private fun <T> observed(value: T, confidence: Float, nowMs: Long) =
        ObservedValue(value, confidence, ObservationSource.OCR, nowMs)

    private fun <T> unknown(nowMs: Long) =
        ObservedValue<T>(null, 0f, ObservationSource.OCR, nowMs)
}
