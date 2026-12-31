package com.chesscoach

import com.chesscoach.MobileHudCrop.Field

/**
 * One capture only. Pixel candidates do not assert game state or get assigned
 * synthetic confidence. OCR must independently read the counter in its own box.
 */
internal data class MobileHudEvidence(
    val frameId: String,
    val width: Int,
    val height: Int,
    val gold: Int?,
    val level: Int?,
    val experience: Int?,
    val target: Int?,
    val ringHealth: Int?
) {
    companion object {
        fun scan(frameId: String, width: Int, height: Int, pixels: IntArray): MobileHudEvidence? {
            if (frameId.isBlank()) return null
            val r = MobileHudReader.read(width, height, pixels)
            if (!r.supported) return null
            return MobileHudEvidence(frameId, width, height, r.gold, r.level,
                r.experience, r.experienceTarget, r.ringHealth)
        }
    }

    fun matches(expectedId: String, w: Int, h: Int): Boolean =
        frameId.isNotBlank() && frameId == expectedId && width >= 1200 && height >= 540 &&
            kotlin.math.abs(width * 9.0 / (height * 20.0) - 1) <= 0.005 &&
            ((width == w && height == h) ||
                (width * 2L == w.toLong() && height * 2L == h.toLong()))

    // Only the full local log contains the readings. The safe export gets presence flags.
    fun availability(hud: HudObservation): String {
        fun bit(value: Any?) = if (value == null) '0' else '1'
        return "hud_pixels_g" + bit(gold) + "l" + bit(level) + "x" + bit(experience) +
            "h" + bit(ringHealth) + "_ocr_s" + bit(hud.stage.value) + "g" + bit(hud.gold.value) +
            "l" + bit(hud.level.value) + "x" + bit(hud.experience.value) + "h" + bit(hud.health.value)
    }
}

/** Coordinates are fractions of the actual OCR bitmap, including the 2x retry. */
internal object MobileHudConsensus {
    private val buyXp = Regex("""(?:购买经验|买经验)""")
    private val goldPattern = Regex("""[·•]?([0-9]{1,3})""")
    private val levelPattern = Regex("""([0-9]{1,2})""")
    private val xpPattern = Regex("""([0-9]{1,2})[/／]([0-9]{1,2})""")

    private data class Region(val x: Double, val y: Double, val dx: Double, val dy: Double) {
        fun contains(line: OcrLine, w: Int, h: Int): Boolean {
            if (line.left < 0 || line.top < 0 || line.left >= line.right || line.top >= line.bottom ||
                line.right > w || line.bottom > h || line.confidence !in 0.90f..1f) return false
            val cx = (line.left.toDouble() + line.right) / (2 * w.toDouble())
            val cy = (line.top.toDouble() + line.bottom) / (2 * h.toDouble())
            return kotlin.math.abs(cx - x) <= dx && kotlin.math.abs(cy - y) <= dy &&
                (line.right - line.left) / w.toDouble() <= 4 * dx &&
                (line.bottom - line.top) / h.toDouble() <= 4 * dy
        }
    }

    private val purchase = Region(.082, .904, .026, .026)
    private val coin = Region(.938, .886, .021, .025)
    private val badge = Region(.121, .952, .010, .021)
    private val fraction = Region(.082, .780, .019, .020)

    fun hasLine(field: Field, lines: List<OcrLine>, width: Int, height: Int): Boolean {
        val (region, pattern) = when (field) {
            Field.PURCHASE -> purchase to buyXp
            Field.GOLD -> coin to goldPattern
            Field.LEVEL -> badge to levelPattern
            Field.XP -> fraction to xpPattern
        }
        return lines.any { region.contains(it, width, height) &&
            pattern.matches(it.text.filterNot(Char::isWhitespace)) }
    }

    data class Match(val value: Int, val confidence: Float)
    data class Result(val gold: Match?, val level: Match?, val xp: Match?)

    fun confirm(lines: List<OcrLine>, width: Int, height: Int, pixels: MobileHudEvidence): Result? {
        fun matches(region: Region, pattern: Regex) = lines.mapNotNull { line ->
            if (!region.contains(line, width, height)) return@mapNotNull null
            val text = line.text.filterNot(Char::isWhitespace)
            val groups = pattern.matchEntire(text)?.groupValues ?: return@mapNotNull null
            groups to line.confidence
        }
        val anchor = matches(purchase, buyXp).maxOfOrNull { it.second } ?: return null
        fun confirm(
            region: Region, pattern: Regex, expected: Int?, denominator: Int? = null
        ): Match? {
            if (expected == null) return null
            val votes = matches(region, pattern)
            if (votes.isEmpty() || votes.any { (parts, _) ->
                parts[1] != expected.toString() ||
                    (denominator != null && parts[2] != denominator.toString())
            }) return null
            return Match(expected, minOf(anchor, votes.minOf { it.second }))
        }
        val validFraction = pixels.experience != null && pixels.target != null &&
            pixels.target in 1..99 && pixels.experience in 0 until pixels.target
        // HP is deliberately not promoted. A yellow ring has not proved ownership.
        return Result(
            confirm(coin, goldPattern, pixels.gold?.takeIf { it in 0..200 }),
            confirm(badge, levelPattern, pixels.level?.takeIf { it in 1..10 }),
            if (validFraction) confirm(fraction, xpPattern, pixels.experience, pixels.target) else null
        )
    }
}
