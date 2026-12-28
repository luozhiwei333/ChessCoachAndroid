package com.chesscoach

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Kotlin port of the three-feature equipment-icon matcher from
 * zhansan379/jcc_s18/core/board_units.py (MIT).
 *
 * It accepts caller-supplied image templates; no old S18 equipment artwork
 * or item names are bundled. The app must supply a version-pinned JCC CN set.
 */
object EquipmentIconMatcher {
    const val SIZE = 56
    const val DEFAULT_MIN_SCORE = 0.55f
    const val DEFAULT_MIN_GAP = 0.03f

    data class ImageData(val width: Int, val height: Int, val argb: IntArray) {
        init { require(width > 0 && height > 0 && argb.size == width * height) }
    }

    internal data class Features(
        val grayNormalized: FloatArray,
        val hsvHistogram: FloatArray,
        val cellsNormalized: FloatArray
    )

    data class Template internal constructor(
        val id: String,
        val name: String,
        internal val features: Features
    ) {
        init { require(id.isNotBlank() && name.isNotBlank()) }
    }

    data class Candidate(val id: String, val name: String, val score: Float)
    data class Result(val candidates: List<Candidate>, val reliable: Boolean, val reason: String?) {
        val best: Candidate? get() = candidates.firstOrNull()
        val gap: Float get() = if (candidates.size > 1) candidates[0].score - candidates[1].score else 1f
    }

    /** Build a template feature vector. Transparent pixels are composited over black. */
    fun createTemplate(id: String, name: String, image: ImageData): Template? {
        val features = extractFeatures(image, trimBlackBorder = false) ?: return null
        return Template(id, name, features)
    }

    /**
     * Match a cropped equipment slot against templates using grayscale NCC,
     * HSV histogram Bhattacharyya coefficient, and 3×3 grayscale-cell similarity.
     * The query's 2px dark frame is removed like the upstream implementation.
     */
    fun match(
        query: ImageData,
        templates: List<Template>,
        topK: Int = 3,
        minScore: Float = DEFAULT_MIN_SCORE,
        minGap: Float = DEFAULT_MIN_GAP
    ): Result {
        require(topK > 0 && minScore in 0f..1f && minGap in 0f..1f)
        if (templates.isEmpty()) return Result(emptyList(), false, "没有当前版本装备图标模板")
        val queryFeatures = extractFeatures(query, trimBlackBorder = true)
            ?: return Result(emptyList(), false, "装备图标裁剪为空或无效")
        val ranked = templates.map { template ->
            Candidate(template.id, template.name, score(queryFeatures, template.features))
        }.sortedByDescending { it.score }.take(topK)
        val best = ranked.firstOrNull()
        val gap = if (ranked.size > 1) ranked[0].score - ranked[1].score else 1f
        val reliable = best != null && best.score >= minScore && gap >= minGap
        val reason = when {
            best == null -> "没有可比较的装备图标"
            best.score < minScore -> "装备图标相似度不足，拒绝猜测"
            gap < minGap -> "前两名装备图标分数过近，无法区分"
            else -> "装备图标匹配通过阈值"
        }
        return Result(ranked, reliable, reason)
    }

    private fun extractFeatures(image: ImageData, trimBlackBorder: Boolean): Features? {
        var left = 0
        var top = 0
        var right = image.width
        var bottom = image.height
        if (trimBlackBorder && image.width > 4 && image.height > 4) {
            left = 2
            top = 2
            right -= 2
            bottom -= 2
        }
        val srcW = right - left
        val srcH = bottom - top
        if (srcW <= 0 || srcH <= 0) return null
        val gray = FloatArray(SIZE * SIZE)
        val hist = FloatArray(26)
        for (y in 0 until SIZE) {
            val sy = ((y + 0.5f) * srcH / SIZE - 0.5f).coerceIn(0f, (srcH - 1).toFloat())
            val y0 = sy.toInt()
            val y1 = min(srcH - 1, y0 + 1)
            val fy = sy - y0
            for (x in 0 until SIZE) {
                val sx = ((x + 0.5f) * srcW / SIZE - 0.5f).coerceIn(0f, (srcW - 1).toFloat())
                val x0 = sx.toInt()
                val x1 = min(srcW - 1, x0 + 1)
                val fx = sx - x0
                val p00 = opaqueRgb(image.argb[(top + y0) * image.width + left + x0])
                val p10 = opaqueRgb(image.argb[(top + y0) * image.width + left + x1])
                val p01 = opaqueRgb(image.argb[(top + y1) * image.width + left + x0])
                val p11 = opaqueRgb(image.argb[(top + y1) * image.width + left + x1])
                val rgb = FloatArray(3)
                for (channel in 0..2) {
                    val a = p00[channel] * (1f - fx) + p10[channel] * fx
                    val b = p01[channel] * (1f - fx) + p11[channel] * fx
                    rgb[channel] = a * (1f - fy) + b * fy
                }
                val r = rgb[0]
                val g = rgb[1]
                val b = rgb[2]
                gray[y * SIZE + x] = 0.299f * r + 0.587f * g + 0.114f * b
                val (hue, saturation) = hueSaturation(r, g, b)
                val hBin = (hue * 18f / 256f).toInt().coerceIn(0, 17)
                val sBin = (saturation * 8f / 256f).toInt().coerceIn(0, 7)
                hist[hBin] += 1f
                hist[18 + sBin] += 1f
            }
        }
        val histSum = hist.sum().coerceAtLeast(1f)
        for (i in hist.indices) hist[i] /= histSum

        val cells = FloatArray(9)
        var cellIndex = 0
        for (cellY in 0..2) for (cellX in 0..2) {
            var sum = 0f
            var count = 0
            for (y in cellY * 18 until (cellY + 1) * 18) {
                for (x in cellX * 18 until (cellX + 1) * 18) {
                    sum += gray[y * SIZE + x]
                    count++
                }
            }
            cells[cellIndex++] = if (count == 0) 0f else sum / count
        }
        normalizeVector(cells)
        normalizeVector(gray)
        return Features(gray, hist, cells)
    }

    private fun score(a: Features, b: Features): Float {
        var ncc = 0f
        for (i in a.grayNormalized.indices) ncc += a.grayNormalized[i] * b.grayNormalized[i]
        var histogram = 0f
        for (i in a.hsvHistogram.indices) histogram += sqrt(a.hsvHistogram[i] * b.hsvHistogram[i])
        var cells = 0f
        for (i in a.cellsNormalized.indices) cells += a.cellsNormalized[i] * b.cellsNormalized[i]
        cells = ((cells / a.cellsNormalized.size) + 1f) / 2f
        return (0.42f * ncc + 0.30f * histogram + 0.28f * cells).coerceIn(0f, 1f)
    }

    private fun normalizeVector(values: FloatArray) {
        val mean = values.average().toFloat()
        var sumSquares = 0f
        for (i in values.indices) {
            values[i] -= mean
            sumSquares += values[i] * values[i]
        }
        val norm = sqrt(sumSquares).coerceAtLeast(1e-6f)
        for (i in values.indices) values[i] /= norm
    }

    private fun opaqueRgb(pixel: Int): FloatArray {
        val alpha = ((pixel ushr 24) and 0xff) / 255f
        return floatArrayOf(
            ((pixel ushr 16) and 0xff) * alpha,
            ((pixel ushr 8) and 0xff) * alpha,
            (pixel and 0xff) * alpha
        )
    }

    /** Returns hue and saturation in the same 0..255 scale as PIL HSV. */
    private fun hueSaturation(r: Float, g: Float, b: Float): Pair<Float, Float> {
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val delta = mx - mn
        val hueDegrees = when {
            delta <= 0f -> 0f
            mx == r -> (60f * (((g - b) / delta) % 6f) + 360f) % 360f
            mx == g -> 60f * ((b - r) / delta + 2f)
            else -> 60f * ((r - g) / delta + 4f)
        }
        val saturation = if (mx <= 0f) 0f else delta / mx
        return (hueDegrees * 255f / 360f) to (saturation * 255f)
    }
}
