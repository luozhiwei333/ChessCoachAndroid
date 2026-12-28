package com.chesscoach

import kotlin.math.sqrt

/**
 * Blurred 16x16 grayscale nearest-neighbour matcher adapted from
 * zhansan379/jcc_s18/core/hero_match.py (MIT).
 * Only templates captured from the matching JCC CN patch/render are valid.
 */
object ChampionPortraitMatcher {
    const val DEFAULT_MIN_SCORE = 0.94f
    const val DEFAULT_MIN_GAP = 0.03f

    data class ImageData(val width: Int, val height: Int, val argb: IntArray) {
        init { require(width > 0 && height > 0 && argb.size == width * height) }
    }
    internal data class Descriptor(val values: FloatArray)
    class Template internal constructor(
        val championId: String, val championName: String, val starLevel: Int?,
        internal val descriptor: Descriptor
    )
    data class Candidate(val championId: String, val championName: String, val starLevel: Int?, val score: Float)
    data class Result(val candidates: List<Candidate>, val reliable: Boolean, val reason: String?) {
        val best: Candidate? get() = candidates.firstOrNull()
        val gap: Float get() = if (candidates.size > 1) candidates[0].score - candidates[1].score else 1f
    }

    fun createTemplate(id: String, name: String, image: ImageData, starLevel: Int? = null): Template? {
        require(id.isNotBlank() && name.isNotBlank() && (starLevel == null || starLevel in 1..3))
        return describe(image)?.let { Template(id, name, starLevel, it) }
    }

    fun match(
        query: ImageData, templates: List<Template>, expectedStarLevel: Int? = null,
        topK: Int = 3, minScore: Float = DEFAULT_MIN_SCORE, minGap: Float = DEFAULT_MIN_GAP
    ): Result {
        require(expectedStarLevel == null || expectedStarLevel in 1..3)
        require(topK > 0 && minScore in -1f..1f && minGap in 0f..2f)
        val q = describe(query) ?: return Result(emptyList(), false, "棋子图像裁剪无效")
        if (templates.isEmpty()) return Result(emptyList(), false, "缺少当前国服赛季棋子模板")
        val eligible = templates.filter { expectedStarLevel == null || it.starLevel == expectedStarLevel }
        if (eligible.isEmpty()) return Result(emptyList(), false, "缺少对应星级模板")
        val ranked = eligible.groupBy { it.championId }.map { (_, variants) ->
            variants.map { Candidate(it.championId, it.championName, it.starLevel, cosine(q, it.descriptor)) }
                .maxBy { it.score }
        }.sortedByDescending { it.score }.take(topK)
        val best = ranked.firstOrNull()
        val gap = if (ranked.size > 1) ranked[0].score - ranked[1].score else 1f
        val reliable = best != null && best.score >= minScore && gap >= minGap
        val reason = when {
            best == null -> "没有可比较模板"
            best.score < minScore -> "相似度不足，保持未知"
            gap < minGap -> "候选分差不足，保持未知"
            else -> "模板匹配通过阈值"
        }
        return Result(ranked, reliable, reason)
    }

    private fun describe(image: ImageData): Descriptor? {
        val n = 16
        val raw = FloatArray(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            val sx = ((x + 0.5f) * image.width / n).toInt().coerceIn(0, image.width - 1)
            val sy = ((y + 0.5f) * image.height / n).toInt().coerceIn(0, image.height - 1)
            val p = image.argb[sy * image.width + sx]
            val a = ((p ushr 24) and 255) / 255f
            val r = ((p ushr 16) and 255) * a
            val g = ((p ushr 8) and 255) * a
            val b = (p and 255) * a
            raw[y * n + x] = 0.299f * r + 0.587f * g + 0.114f * b
        }
        val blur = FloatArray(raw.size)
        for (y in 0 until n) for (x in 0 until n) {
            var sum = 0f
            var count = 0
            for (dy in -1..1) for (dx in -1..1) {
                sum += raw[(y + dy).coerceIn(0, n - 1) * n + (x + dx).coerceIn(0, n - 1)]
                count++
            }
            blur[y * n + x] = sum / count
        }
        val mean = blur.average().toFloat()
        var norm2 = 0f
        for (i in blur.indices) { blur[i] -= mean; norm2 += blur[i] * blur[i] }
        val norm = sqrt(norm2)
        if (norm < 1e-5f) return null
        for (i in blur.indices) blur[i] /= norm
        return Descriptor(blur)
    }

    private fun cosine(a: Descriptor, b: Descriptor): Float {
        var dot = 0f
        for (i in a.values.indices) dot += a.values[i] * b.values[i]
        return dot.coerceIn(-1f, 1f)
    }
}
