package com.chesscoach

import kotlin.math.sqrt

/**
 * Lanczos 16x16 grayscale + Gaussian blur descriptor adapted from
 * zhansan379/jcc_s18/core/hero_names.py (MIT).
 * Only templates captured from the matching JCC CN patch/render are valid.
 */
object ChampionPortraitMatcher {
    const val DEFAULT_MIN_SCORE = 0.94f
    const val DEFAULT_MIN_GAP = 0.03f

    data class ImageData(val width: Int, val height: Int, val argb: IntArray) {
        init { require(width > 0 && height > 0 && argb.size.toLong() == width.toLong() * height) }
    }
    internal data class Descriptor(val values: FloatArray)
    class Template internal constructor(
        val championId: String, val championName: String, val starLevel: Int?,
        internal val descriptor: Descriptor
    )
    data class Candidate(val championId: String, val championName: String, val starLevel: Int?, val score: Float)
    data class Result(val candidates: List<Candidate>, val reliable: Boolean, val reason: String?,
        val gap: Float = if (candidates.size > 1) candidates[0].score - candidates[1].score else 1f
    ) {
        val best: Candidate? get() = candidates.firstOrNull()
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
        if (templates.isEmpty()) return Result(emptyList(), false, "缺少当前国服赛季棋子模板")
        val eligible = templates.filter { expectedStarLevel == null || it.starLevel == expectedStarLevel }
        if (eligible.isEmpty()) return Result(emptyList(), false, "缺少对应星级模板")
        val q = describe(query) ?: return Result(emptyList(), false, "棋子图像裁剪无效")
        val ranked = eligible.groupBy { it.championId }.map { (_, variants) ->
            variants.map { Candidate(it.championId, it.championName, it.starLevel, cosine(q, it.descriptor)) }
                .maxBy { it.score }
        }.sortedByDescending { it.score }
        val best = ranked.firstOrNull()
        val gap = if (ranked.size > 1) ranked[0].score - ranked[1].score else 1f
        val reliable = best != null && best.score >= minScore && gap >= minGap
        val reason = when {
            best == null -> "没有可比较模板"
            best.score < minScore -> "相似度不足，保持未知"
            gap < minGap -> "候选分差不足，保持未知"
            else -> "模板匹配通过阈值"
        }
        // Limit output only after checking the closest competing identity.
        return Result(ranked.take(topK), reliable, reason, gap)
    }

    /**
     * Reproduces the upstream descriptor order: grayscale -> Lanczos 16x16
     * resize -> Gaussian blur (sigma 1.4) -> zero-mean/unit-variance vector.
     * The 0.94 cutoff is an upstream starting point, not a JCC CN calibration.
     */
    private fun describe(image: ImageData): Descriptor? {
        val gray = FloatArray(image.width * image.height)
        for (i in gray.indices) {
            val p = image.argb[i]
            val alpha = ((p ushr 24) and 255) / 255f
            val r = ((p ushr 16) and 255) * alpha
            val g = ((p ushr 8) and 255) * alpha
            val b = (p and 255) * alpha
            gray[i] = 0.299f * r + 0.587f * g + 0.114f * b
        }
        val resized = resizeLanczos(gray, image.width, image.height, 16, 16)
        val blurred = gaussianBlur(resized, 16, 16, sigma = 1.4f)
        val mean = blurred.average().toFloat()
        var variance = 0f
        for (value in blurred) {
            val delta = value - mean
            variance += delta * delta
        }
        val std = kotlin.math.sqrt(variance / blurred.size)
        if (std < 1e-5f) return null
        for (i in blurred.indices) blurred[i] = (blurred[i] - mean) / std
        return Descriptor(blurred)
    }

    /** Separable Lanczos-3 resampling, including anti-alias widening on downscale. */
    private fun resizeLanczos(
        source: FloatArray, sourceWidth: Int, sourceHeight: Int,
        targetWidth: Int, targetHeight: Int
    ): FloatArray {
        val scaleX = sourceWidth.toFloat() / targetWidth
        val filterScaleX = maxOf(1f, scaleX)
        val temp = FloatArray(sourceHeight * targetWidth)
        for (y in 0 until sourceHeight) for (x in 0 until targetWidth) {
            val center = (x + 0.5f) * scaleX - 0.5f
            val support = 3f * filterScaleX
            val first = kotlin.math.floor(center - support).toInt()
            val last = kotlin.math.ceil(center + support).toInt()
            var sum = 0f
            var weightSum = 0f
            for (sx in first..last) {
                val distance = (center - sx) / filterScaleX
                val weight = lanczos(distance)
                if (weight == 0f) continue
                val clampedX = sx.coerceIn(0, sourceWidth - 1)
                sum += source[y * sourceWidth + clampedX] * weight
                weightSum += weight
            }
            temp[y * targetWidth + x] = if (kotlin.math.abs(weightSum) < 1e-6f) 0f else sum / weightSum
        }

        val scaleY = sourceHeight.toFloat() / targetHeight
        val filterScaleY = maxOf(1f, scaleY)
        val output = FloatArray(targetWidth * targetHeight)
        for (y in 0 until targetHeight) {
            val center = (y + 0.5f) * scaleY - 0.5f
            val support = 3f * filterScaleY
            val first = kotlin.math.floor(center - support).toInt()
            val last = kotlin.math.ceil(center + support).toInt()
            for (x in 0 until targetWidth) {
                var sum = 0f
                var weightSum = 0f
                for (sy in first..last) {
                    val distance = (center - sy) / filterScaleY
                    val weight = lanczos(distance)
                    if (weight == 0f) continue
                    val clampedY = sy.coerceIn(0, sourceHeight - 1)
                    sum += temp[clampedY * targetWidth + x] * weight
                    weightSum += weight
                }
                output[y * targetWidth + x] =
                    if (kotlin.math.abs(weightSum) < 1e-6f) 0f else sum / weightSum
            }
        }
        return output
    }

    private fun lanczos(value: Float): Float {
        val x = kotlin.math.abs(value)
        if (x < 1e-6f) return 1f
        if (x >= 3f) return 0f
        val pix = Math.PI.toFloat() * x
        val a = kotlin.math.sin(pix) / pix
        val b = kotlin.math.sin(pix / 3f) / (pix / 3f)
        return a * b
    }

    private fun gaussianBlur(
        source: FloatArray, width: Int, height: Int, sigma: Float
    ): FloatArray {
        val radius = kotlin.math.ceil(3f * sigma).toInt()
        val kernel = FloatArray(radius * 2 + 1)
        var total = 0f
        for (i in -radius..radius) {
            val weight = kotlin.math.exp(-(i * i) / (2f * sigma * sigma))
            kernel[i + radius] = weight
            total += weight
        }
        for (i in kernel.indices) kernel[i] /= total
        val horizontal = FloatArray(source.size)
        for (y in 0 until height) for (x in 0 until width) {
            var value = 0f
            for (k in -radius..radius) {
                val sx = (x + k).coerceIn(0, width - 1)
                value += source[y * width + sx] * kernel[k + radius]
            }
            horizontal[y * width + x] = value
        }
        val output = FloatArray(source.size)
        for (y in 0 until height) for (x in 0 until width) {
            var value = 0f
            for (k in -radius..radius) {
                val sy = (y + k).coerceIn(0, height - 1)
                value += horizontal[sy * width + x] * kernel[k + radius]
            }
            output[y * width + x] = value
        }
        return output
    }

    private fun cosine(a: Descriptor, b: Descriptor): Float {
        var dot = 0f
        for (i in a.values.indices) dot += a.values[i] * b.values[i]
        // Upstream desc() standardizes to unit variance (not unit L2 norm),
        // so similarity is mean(product), not the raw dot product.
        return (dot / a.values.size.coerceAtLeast(1)).coerceIn(-1f, 1f)
    }
}
