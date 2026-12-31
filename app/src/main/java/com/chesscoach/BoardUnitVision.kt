package com.chesscoach

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Read-only port of the green-health-bar segmentation approach from
 * zhansan379/jcc_s18 (MIT). The Android adaptation consumes MediaProjection
 * ARGB pixels directly, scales thresholds by frame height, and refuses to
 * guess board-vs-bench on the wide mobile layout not calibrated upstream.
 *
 * This first port deliberately reports only visible bar geometry and
 * conservative star-marker estimates. It does not infer champion identities.
 */
object BoardUnitVision {
    enum class Area { BOARD, BENCH, UNKNOWN }

    data class EquipmentBoxCandidate(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    )

    data class UnitCandidate(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val starLevel: Int?,
        val area: Area,
        val confidence: Float,
        val equipmentBoxes: List<EquipmentBoxCandidate> = emptyList()
    )

    data class NormalizedBox(val left: Float, val top: Float, val right: Float, val bottom: Float)

    /**
     * Proportional unit-body crop ported from jcc_s18/core/hero_names.py (MIT).
     * This is geometry only; identity stays unknown until a patch-matched
     * in-game portrait template passes the matcher threshold.
     */
    fun portraitCropBounds(
        unit: UnitCandidate, imageWidth: Int, imageHeight: Int,
        padRatio: Float = 0.10f, aboveBarWidth: Float = 0.10f, belowBarWidth: Float = 1.45f
    ): NormalizedBox? {
        if (imageWidth <= 0 || imageHeight <= 0 || padRatio !in 0f..0.5f ||
            aboveBarWidth !in 0f..1f || belowBarWidth !in 0.1f..3f ||
            unit.left !in 0f..1f || unit.right !in 0f..1f ||
            unit.top !in 0f..1f || unit.bottom !in 0f..1f ||
            unit.right <= unit.left || unit.bottom <= unit.top) return null
        val barLeft = unit.left * imageWidth
        val barTop = unit.top * imageHeight
        val barRight = unit.right * imageWidth
        val barWidth = barRight - barLeft
        if (barWidth < 2f) return null
        val pad = barWidth * padRatio
        val requestedLeft = barLeft - pad
        val requestedRight = barRight + pad
        val requestedTop = barTop - barWidth * aboveBarWidth
        val requestedBottom = barTop + barWidth * belowBarWidth
        // Keep geometry, but never stretch a clipped body into a full template.
        if (requestedLeft < 0f || requestedTop < 0f ||
            requestedRight > imageWidth.toFloat() || requestedBottom > imageHeight.toFloat()) return null
        val left = requestedLeft.toInt()
        val right = requestedRight.toInt()
        val top = requestedTop.toInt()
        val bottom = requestedBottom.toInt()
        if (right <= left || bottom <= top) return null
        return NormalizedBox(left.toFloat() / imageWidth, top.toFloat() / imageHeight,
            right.toFloat() / imageWidth, bottom.toFloat() / imageHeight)
    }

    private data class Segment(
        var left: Int,
        var top: Int,
        var right: Int,
        var bottom: Int,
        var rows: Int
    )

    fun detect(width: Int, height: Int, argb: IntArray): List<UnitCandidate> {
        require(width > 0 && height > 0)
        require(argb.size.toLong() == width.toLong() * height)
        val scale = height / 1097f
        if (scale <= 0f) return emptyList()

        val minWidth = max(8, (55f * scale).toInt())
        val maxWidth = max(minWidth, (150f * scale).toInt())
        val minHeight = max(2, (4f * scale).toInt())
        val maxHeight = max(minHeight + 1, (20f * scale).toInt())
        val minRows = max(2, ceil(4f * scale).toInt())
        val rowGap = max(1, (2f * scale).toInt())
        val closeGap = max(1, (6f * scale).toInt())

        val segments = ArrayList<Segment>()
        for (y in 0 until height) {
            var x = 0
            while (x < width) {
                while (x < width && !isMintGreen(argb[y * width + x])) x++
                if (x >= width) break
                val start = x
                var lastGreen = x
                x++
                while (x < width) {
                    if (isMintGreen(argb[y * width + x])) {
                        lastGreen = x
                        x++
                    } else {
                        var next = x
                        while (next < width && next - x <= closeGap &&
                            !isMintGreen(argb[y * width + next])) next++
                        if (next < width && next - x <= closeGap &&
                            isMintGreen(argb[y * width + next])) {
                            x = next + 1
                            lastGreen = next
                        } else break
                    }
                }
                val end = lastGreen + 1
                val runWidth = end - start
                if (runWidth in minWidth..maxWidth) {
                    val existing = segments.firstOrNull { seg ->
                        y - seg.bottom <= rowGap && y >= seg.bottom &&
                            overlap(seg.left, seg.right, start, end) >
                            0.60f * min(seg.right - seg.left, end - start)
                    }
                    if (existing == null) {
                        segments.add(Segment(start, y, end, y + 1, 1))
                    } else {
                        existing.bottom = y + 1
                        existing.left = min(existing.left, start)
                        existing.right = max(existing.right, end)
                        existing.rows++
                    }
                }
            }
        }

        val isWideMobile = width.toFloat() / height.toFloat() > 2.0f
        val calibratedPcLayout = width.toFloat() / height.toFloat() in 1.65f..1.90f
        val out = ArrayList<UnitCandidate>()
        for (bar in segments) {
            val barHeight = bar.bottom - bar.top
            val barWidth = bar.right - bar.left
            if (barHeight !in minHeight..maxHeight || bar.rows < minRows) continue
            // Keep lower-screen health bars in the candidate set: on wide
            // mobile captures these may be bench units. Their exact area remains
            // UNKNOWN until a JCC CN mobile layout calibration is available.
            if (bar.top.toFloat() / height > 0.94f) continue
            val originalMatch = hasDarkFrame(argb, width, height, bar, scale) &&
                !looksLikePlayerHealthBar(argb, width, height, bar, scale)
            val mobileScore = if (isWideMobile) segmentedMobileScore(argb, width, height, bar) else null
            if (!originalMatch && mobileScore == null) continue

            // Port the upstream star-marker color classifier only on the same
            // calibrated PC aspect-ratio family. The mobile 2.2:1 layout has no
            // validated badge ROI, so it must remain unknown rather than guess.
            val star: Int? = if (calibratedPcLayout) {
                classifyStar(argb, width, height, bar, scale)
            } else null
            val centerY = (bar.top + bar.bottom) * 0.5f / height
            val area = when {
                calibratedPcLayout && centerY >= 0.580f -> Area.BENCH
                calibratedPcLayout -> Area.BOARD
                isWideMobile -> Area.UNKNOWN
                else -> Area.UNKNOWN
            }
            val geometryScore = (0.55f + 0.10f * min(1f, bar.rows / (8f * scale).coerceAtLeast(1f)))
                .coerceIn(0.55f, 0.85f)
            out.add(
                UnitCandidate(
                    left = bar.left.toFloat() / width,
                    top = bar.top.toFloat() / height,
                    right = bar.right.toFloat() / width,
                    bottom = bar.bottom.toFloat() / height,
                    starLevel = star,
                    area = area,
                    confidence = mobileScore ?: (if (star == null) geometryScore * 0.85f else geometryScore),
                    equipmentBoxes = findItemBoxes(argb, width, height, bar, scale)
                )
            )
        }
        return out.sortedWith(compareBy<UnitCandidate> { it.top }.thenBy { it.left })
    }


    /**
     * Port of jcc_s18's dark-frame equipment-square locator. This returns
     * candidate rectangles only; no item identity is assigned without a
     * version-appropriate icon template catalogue.
     */
    private data class PixelBox(val left: Int, val top: Int, val right: Int, val bottom: Int)

    private fun findItemBoxes(
        pixels: IntArray, width: Int, height: Int, bar: Segment, scale: Float
    ): List<EquipmentBoxCandidate> {
        val barHeight = bar.bottom - bar.top
        val minWidth = max(4, (22f * scale).toInt())
        val maxWidth = max(minWidth, (42f * scale).toInt())
        val minHeight = max(4, (24f * scale).toInt())
        val maxHeight = max(minHeight + 1, (46f * scale).toInt())
        val yStart = (bar.bottom + (4f * scale).toInt()).coerceAtLeast(0)
        val yEnd = min(height, bar.bottom + (barHeight * 7f).toInt())
        val xStart = (bar.left - barHeight * 2).coerceAtLeast(0)
        val xEnd = (bar.right + barHeight).coerceAtMost(width)
        if (yStart >= yEnd || xStart >= xEnd) return emptyList()

        val found = mutableListOf<PixelBox>()
        for (y in yStart until (yEnd - minHeight).coerceAtLeast(yStart)) {
            var x = xStart
            while (x < xEnd) {
                while (x < xEnd && maxRgb(pixels[y * width + x]) >= 40) x++
                val start = x
                while (x < xEnd && maxRgb(pixels[y * width + x]) < 40) x++
                val end = x
                if (end - start !in minWidth..maxWidth) continue
                if (found.any { absInt(it.left - start) < max(2, (5f * scale).toInt()) &&
                        absInt(it.top - y) < max(2, (5f * scale).toInt()) }) continue

                var bottom = y
                val scanEnd = min(height, y + maxHeight)
                for (yy in y + 1 until scanEnd) {
                    val leftDark = edgeHasDarkPixel(pixels, width, yy, start - 1, start + 1)
                    val rightDark = edgeHasDarkPixel(pixels, width, yy, end - 2, end)
                    if (!leftDark && !rightDark) break
                    bottom = yy
                }
                if (bottom - y !in minHeight..maxHeight) continue
                if (interiorSaturationStdDev(pixels, width, height, start, y, end, bottom) < 18f) continue
                found.add(PixelBox(start, y, end, bottom + 1))
                if (found.size >= 3) break
            }
            if (found.size >= 3) break
        }
        return found.sortedBy { it.left }.map { box ->
            EquipmentBoxCandidate(
                box.left.toFloat() / width,
                box.top.toFloat() / height,
                box.right.toFloat() / width,
                box.bottom.toFloat() / height
            )
        }
    }

    private fun edgeHasDarkPixel(
        pixels: IntArray, width: Int, y: Int, xStart: Int, xEndInclusive: Int
    ): Boolean {
        for (x in xStart.coerceAtLeast(0)..xEndInclusive.coerceAtMost(width - 1)) {
            if (maxRgb(pixels[y * width + x]) < 40) return true
        }
        return false
    }

    private fun interiorSaturationStdDev(
        pixels: IntArray, width: Int, height: Int,
        left: Int, top: Int, right: Int, bottom: Int
    ): Float {
        val x0 = left + 3
        val x1 = right - 3
        val y0 = top + 3
        val y1 = bottom - 1
        if (x0 >= x1 || y0 >= y1 || x0 < 0 || y0 < 0 || x1 > width || y1 > height) return 0f
        var count = 0
        var sum = 0.0
        var sumSquares = 0.0
        for (y in y0 until y1) for (x in x0 until x1) {
            val p = pixels[y * width + x]
            val saturation = (maxRgb(p) - minRgb(p)).toDouble()
            sum += saturation
            sumSquares += saturation * saturation
            count++
        }
        if (count == 0) return 0f
        val mean = sum / count
        return kotlin.math.sqrt((sumSquares / count - mean * mean).coerceAtLeast(0.0)).toFloat()
    }

    private fun absInt(value: Int): Int = if (value < 0) -value else value

    private fun isMintGreen(pixel: Int): Boolean {
        val r = (pixel shr 16) and 0xff
        val g = (pixel shr 8) and 0xff
        val b = pixel and 0xff
        return g > 150 && g - r > 35 && b > 60
    }

    private fun overlap(a0: Int, a1: Int, b0: Int, b1: Int): Float =
        (min(a1, b1) - max(a0, b0)).coerceAtLeast(0).toFloat()

    /**
     * Compressed mobile footage can brighten the frame and the background behind
     * the star badge. Require a framed, segmented fill instead of accepting an
     * uninterrupted player bar or a cyan placement-grid edge on color alone.
     */
    private fun segmentedMobileScore(
        pixels: IntArray, width: Int, height: Int, bar: Segment
    ): Float? {
        val w = bar.right - bar.left
        val h = bar.bottom - bar.top
        if (w < 0.070f * height || w > 0.098f * height ||
            h < 0.005f * height || h > 0.011f * height) return null
        val pad = ceil(3f * height / 720f).toInt()
        if (bar.left < pad || bar.top < pad || bar.bottom + pad > height) return null

        fun border(y: Int): Boolean {
            var dark = 0
            for (x in bar.left until bar.right) if (maxRgb(pixels[y * width + x]) < 115) dark++
            return dark >= 0.70f * w
        }
        if ((bar.top - pad until bar.top).none { border(it) } ||
            (bar.bottom until bar.bottom + pad).none { border(it) }) return null

        fun darkCount(x: Int, threshold: Int): Int {
            var count = 0
            for (y in bar.top until bar.bottom) {
                if (maxRgb(pixels[y * width + x]) < threshold) count++
            }
            return count
        }
        if ((bar.left - pad until bar.left).none { darkCount(it, 115) >= 0.65f * h }) return null

        val flank = (w * 0.15f).toInt()
        if (flank < 1) return null
        var mint = 0
        var lastFill = -1
        var divider = -1
        var segmented = false
        for (x in bar.left until bar.right) {
            var fill = 0
            for (y in bar.top until bar.bottom) {
                if (isMintGreen(pixels[y * width + x])) fill++
            }
            mint += fill
            if (fill >= 0.65f * h) {
                if (divider >= 0 && x - divider <= flank) segmented = true
                lastFill = x
            } else if (x in bar.left + flank until bar.right - flank &&
                // 1280-wide replay preserved a divider at 150–152 after sampling.
                // Keep every other geometry, border, fill and flank condition.
                lastFill >= 0 && x - lastFill <= flank && darkCount(x, 155) >= 0.60f * h
            ) {
                divider = x
            }
        }
        if (!segmented || mint < 0.55f * w * h) return null
        // Geometry support, not an identity probability. Only structured bars
        // qualify. Both fill density and row coverage must support the score.
        return min(mint.toFloat() / (w * h), bar.rows.toFloat() / h).coerceAtMost(0.85f)
    }

    private fun hasDarkFrame(
        pixels: IntArray, width: Int, height: Int, bar: Segment, scale: Float
    ): Boolean {
        val padTop = max(1, (3f * scale).toInt())
        val padBottom = max(1, (4f * scale).toInt())
        if (bar.top < padTop || bar.bottom + padBottom > height) return false
        var topDark = 0
        var topTotal = 0
        for (y in bar.top - padTop until bar.top) {
            for (x in bar.left until bar.right) {
                topTotal++
                if (maxRgb(pixels[y * width + x]) < 70) topDark++
            }
        }
        var bottomDark = 0
        var bottomTotal = 0
        for (y in bar.bottom until bar.bottom + padBottom) {
            for (x in bar.left until bar.right) {
                bottomTotal++
                if (maxRgb(pixels[y * width + x]) < 70) bottomDark++
            }
        }
        return topTotal > 0 && bottomTotal > 0 &&
            topDark.toFloat() / topTotal >= 0.55f &&
            bottomDark.toFloat() / bottomTotal >= 0.55f
    }

    private fun looksLikePlayerHealthBar(
        pixels: IntArray, width: Int, height: Int, bar: Segment, scale: Float
    ): Boolean {
        val h = bar.bottom - bar.top
        val x0 = (bar.left - (h * 4.5f).toInt()).coerceAtLeast(0)
        if (x0 >= bar.left) return false
        val y0 = (bar.top - (6f * scale).toInt()).coerceAtLeast(0)
        val y1 = (bar.bottom + (6f * scale).toInt()).coerceAtMost(height)
        var white = 0
        for (y in y0 until y1) for (x in x0 until bar.left) {
            val p = pixels[y * width + x]
            val mx = maxRgb(p)
            val mn = minRgb(p)
            if (mx > 185 && mx - mn < 40) white++
        }
        return white > max(5, (25f * scale * scale).toInt())
    }

    private fun classifyStar(
        pixels: IntArray, width: Int, height: Int, bar: Segment, scale: Float
    ): Int? {
        val x0 = (bar.left - (42f * scale).toInt()).coerceAtLeast(0)
        val x1 = (bar.left + (42f * scale).toInt()).coerceAtMost(width)
        val y0 = (bar.top - (10f * scale).toInt()).coerceAtLeast(0)
        val y1 = (bar.bottom + (8f * scale).toInt()).coerceAtMost(height)
        var colorful = 0
        var silver = 0
        var gold = 0
        for (y in y0 until y1) for (x in x0 until x1) {
            val p = pixels[y * width + x]
            val r = (p shr 16) and 0xff
            val g = (p shr 8) and 0xff
            val b = p and 0xff
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            if (mx <= 70 || mx - mn <= 20) continue
            colorful++
            val (hue, sat, value) = hsv(r, g, b)
            if (hue in 165f..225f && sat < 0.35f && value > 0.50f) silver++
            if (hue in 30f..62f && sat > 0.55f && value > 0.80f) gold++
        }
        val areaScale = (scale * scale).coerceAtLeast(0.12f)
        if (colorful < max(5, (15f * areaScale).toInt())) return null
        val threshold = max(8, (60f * areaScale).toInt())
        return when {
            silver > threshold -> 2
            gold > threshold -> 3
            else -> 1
        }
    }

    private fun hsv(r: Int, g: Int, b: Int): Triple<Float, Float, Float> {
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val mx = max(rf, max(gf, bf))
        val mn = min(rf, min(gf, bf))
        val d = mx - mn
        val h = when {
            d == 0f -> 0f
            mx == rf -> (60f * (((gf - bf) / d) % 6f) + 360f) % 360f
            mx == gf -> 60f * ((bf - rf) / d + 2f)
            else -> 60f * ((rf - gf) / d + 4f)
        }
        val s = if (mx == 0f) 0f else d / mx
        return Triple(h, s, mx)
    }

    private fun maxRgb(pixel: Int): Int =
        max((pixel shr 16) and 0xff, max((pixel shr 8) and 0xff, pixel and 0xff))

    private fun minRgb(pixel: Int): Int =
        min((pixel shr 16) and 0xff, min((pixel shr 8) and 0xff, pixel and 0xff))
}
