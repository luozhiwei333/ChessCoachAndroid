package com.chesscoach

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Kotlin port of the scale-normalized augment-icon shape matcher from
 * zhansan379/jcc_s18/core/augments.py (MIT).
 *
 * The matcher is deliberately data-agnostic: current S19 CN templates must be
 * supplied separately and pinned to the exact JCC CN patch. S18 templates are
 * not bundled or silently reused for S19.
 */
object AugmentIconMatcher {
    const val DEFAULT_MIN_SCORE = 0.80f
    const val DEFAULT_MIN_GAP = 0.03f
    const val QUERY_SIZE = 128
    const val NORMALIZED_SIZE = 64

    enum class ReferenceKind { TRANSPARENT_ALPHA, IN_GAME_GOLD }

    data class Template(
        val id: String,
        val name: String,
        val normalizedMask: BooleanArray
    ) {
        init {
            require(id.isNotBlank() && name.isNotBlank())
            require(normalizedMask.size == NORMALIZED_SIZE * NORMALIZED_SIZE)
        }
    }

    data class Candidate(val id: String, val name: String, val score: Float)

    data class Result(
        val candidates: List<Candidate>,
        val reliable: Boolean,
        val reason: String
    ) {
        val best: Candidate? get() = candidates.firstOrNull()
        val gap: Float get() = if (candidates.size >= 2) candidates[0].score - candidates[1].score else 1f
    }

    /** Build a query mask from the gold/bright icon pattern in an in-game crop. */
    fun queryMask(width: Int, height: Int, argb: IntArray): BooleanArray? {
        if (width <= 0 || height <= 0 || argb.size != width * height) return null
        val mask = BooleanArray(QUERY_SIZE * QUERY_SIZE)
        for (y in 0 until QUERY_SIZE) {
            val sy = ((y + 0.5f) * height / QUERY_SIZE).toInt().coerceIn(0, height - 1)
            for (x in 0 until QUERY_SIZE) {
                val sx = ((x + 0.5f) * width / QUERY_SIZE).toInt().coerceIn(0, width - 1)
                val p = argb[sy * width + sx]
                val r = (p ushr 16) and 0xff
                val g = (p ushr 8) and 0xff
                val b = p and 0xff
                val mx = max(r, max(g, b))
                mask[y * QUERY_SIZE + x] =
                    (r > 85 && r > b + 15 && g > 55) || mx > 200
            }
        }
        val closed = erode(dilate(mask, QUERY_SIZE), QUERY_SIZE)
        val opened = dilate(erode(closed, QUERY_SIZE), QUERY_SIZE)
        return normalize(opened, QUERY_SIZE, QUERY_SIZE, NORMALIZED_SIZE)
    }

    /** Build a reference mask from either transparent PNG alpha or an in-game RGB template. */
    fun referenceMask(
        width: Int,
        height: Int,
        argb: IntArray,
        kind: ReferenceKind
    ): BooleanArray? {
        if (width <= 0 || height <= 0 || argb.size != width * height) return null
        val mask = BooleanArray(width * height)
        for (i in argb.indices) {
            val p = argb[i]
            mask[i] = when (kind) {
                ReferenceKind.TRANSPARENT_ALPHA -> ((p ushr 24) and 0xff) > 110
                ReferenceKind.IN_GAME_GOLD -> {
                    val r = (p ushr 16) and 0xff
                    val g = (p ushr 8) and 0xff
                    val b = p and 0xff
                    val mx = max(r, max(g, b))
                    (r > 85 && r > b + 15 && g > 55) || mx > 200
                }
            }
        }
        val prepared = if (kind == ReferenceKind.TRANSPARENT_ALPHA) {
            erode(dilate(mask, width, height), width, height)
        } else {
            val closed = erode(dilate(mask, width, height), width, height)
            dilate(erode(closed, width, height), width, height)
        }
        return normalize(prepared, width, height, NORMALIZED_SIZE)
    }

    fun match(
        queryMask: BooleanArray,
        templates: List<Template>,
        topK: Int = 3,
        minScore: Float = DEFAULT_MIN_SCORE,
        minGap: Float = DEFAULT_MIN_GAP
    ): Result {
        require(queryMask.size == NORMALIZED_SIZE * NORMALIZED_SIZE)
        require(topK > 0 && minScore in 0f..1f && minGap in 0f..1f)
        if (templates.isEmpty()) return Result(emptyList(), false, "当前版本没有可用的符文图标模板")
        val ranked = templates.map { template ->
            Candidate(
                template.id,
                template.name,
                shiftedIou(queryMask, template.normalizedMask, NORMALIZED_SIZE, 3)
            )
        }.sortedByDescending { it.score }.take(topK)
        val best = ranked.firstOrNull()
        val gap = if (ranked.size >= 2) ranked[0].score - ranked[1].score else 1f
        val reliable = best != null && best.score >= minScore && gap >= minGap
        val reason = when {
            best == null -> "没有可比较的符文模板"
            best.score < minScore -> "最高图标相似度不足，拒绝猜测"
            gap < minGap -> "前两名图标分数过近，无法可靠区分"
            else -> "图标形状匹配通过阈值"
        }
        return Result(ranked, reliable, reason)
    }

    /** Scale-normalize the foreground bounding box before comparing shape. */
    fun normalize(mask: BooleanArray, width: Int, height: Int, size: Int = NORMALIZED_SIZE): BooleanArray? {
        if (width <= 0 || height <= 0 || mask.size != width * height || size <= 0) return null
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) for (x in 0 until width) {
            if (mask[y * width + x]) {
                minX = min(minX, x)
                minY = min(minY, y)
                maxX = max(maxX, x)
                maxY = max(maxY, y)
            }
        }
        if (maxX < minX || maxY < minY) return null
        val cropW = maxX - minX + 1
        val cropH = maxY - minY + 1
        if (cropW * cropH < 10) return null
        val scale = size.toFloat() / max(cropW, cropH)
        val outW = max(1, (cropW * scale).roundToInt())
        val outH = max(1, (cropH * scale).roundToInt())
        val offsetX = (size - outW) / 2
        val offsetY = (size - outH) / 2
        val out = BooleanArray(size * size)
        for (dy in 0 until outH) {
            val sy = minY + ((dy + 0.5f) * cropH / outH - 0.5f).coerceIn(0f, (cropH - 1).toFloat())
            val y0 = sy.toInt()
            val y1 = min(maxY, y0 + 1)
            val fy = sy - y0
            for (dx in 0 until outW) {
                val sx = minX + ((dx + 0.5f) * cropW / outW - 0.5f).coerceIn(0f, (cropW - 1).toFloat())
                val x0 = sx.toInt()
                val x1 = min(maxX, x0 + 1)
                val fx = sx - x0
                val a = if (mask[y0 * width + x0]) 1f else 0f
                val b = if (mask[y0 * width + x1]) 1f else 0f
                val c = if (mask[y1 * width + x0]) 1f else 0f
                val d = if (mask[y1 * width + x1]) 1f else 0f
                val top = a * (1f - fx) + b * fx
                val bottom = c * (1f - fx) + d * fx
                out[(offsetY + dy) * size + offsetX + dx] =
                    (top * (1f - fy) + bottom * fy) > (110f / 255f)
            }
        }
        return out
    }

    /** Maximum IoU over small translations, matching the upstream ±3px tolerance. */
    fun shiftedIou(query: BooleanArray, reference: BooleanArray, size: Int = NORMALIZED_SIZE, radius: Int = 3): Float {
        require(query.size == size * size && reference.size == size * size)
        require(radius >= 0)
        val qArea = query.count { it }
        val rArea = reference.count { it }
        if (qArea == 0 || rArea == 0) return 0f
        var best = 0f
        for (dy in -radius..radius) for (dx in -radius..radius) {
            var intersection = 0
            for (y in 0 until size) {
                val ry = y + dy
                if (ry !in 0 until size) continue
                for (x in 0 until size) {
                    if (!query[y * size + x]) continue
                    val rx = x + dx
                    if (rx in 0 until size && reference[ry * size + rx]) intersection++
                }
            }
            val union = qArea + rArea - intersection
            if (union > 0) best = max(best, intersection.toFloat() / union)
        }
        return best
    }

    private fun dilate(input: BooleanArray, width: Int, height: Int = width): BooleanArray =
        morph(input, width, height, dilate = true)

    private fun erode(input: BooleanArray, width: Int, height: Int = width): BooleanArray =
        morph(input, width, height, dilate = false)

    private fun morph(input: BooleanArray, width: Int, height: Int, dilate: Boolean): BooleanArray {
        val out = BooleanArray(input.size)
        for (y in 0 until height) for (x in 0 until width) {
            var value = !dilate
            for (dy in 0..1) for (dx in 0..1) {
                val xx = x + dx
                val yy = y + dy
                val sample = xx < width && yy < height && input[yy * width + xx]
                if (dilate) value = value || sample else value = value && sample
            }
            out[y * width + x] = value
        }
        return out
    }
}
