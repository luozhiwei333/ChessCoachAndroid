package com.chesscoach

/**
 * Detects genuinely black/unrendered shop-card regions in the exact captured frame.
 * This is deliberately conservative: dark game artwork is not considered black;
 * only near-zero RGB across almost the entire sampled card center is rejected.
 */
object ShopSlotVisualQuality {
    data class Slot(
        val index: Int,
        val meanLuminance: Float,
        val nearBlackRatio: Float,
        val sampleCount: Int,
        val appearsUnrendered: Boolean
    )

    data class Result(
        val slots: List<Slot>,
        val allSlotsRendered: Boolean,
        val reason: String
    )

    fun inspect(
        width: Int,
        height: Int,
        calibration: ShopRegionCalibration,
        pixelAt: (Int, Int) -> Int
    ): Result {
        if (width <= 0 || height <= 0 || calibration.slotCentersX.size != 5) {
            return Result(emptyList(), false, "invalid_frame_or_calibration")
        }
        val slots = calibration.slotCentersX.mapIndexed { index, centerX ->
            val centerPxX = (centerX * width).toInt().coerceIn(0, width - 1)
            val centerPxY = (calibration.slotCenterY * height).toInt().coerceIn(0, height - 1)
            val halfPxX = (calibration.slotHalfWidth * width * 0.58f).toInt().coerceAtLeast(2)
            val halfPxY = (calibration.slotHalfHeight * height * 0.58f).toInt().coerceAtLeast(2)
            val left = (centerPxX - halfPxX).coerceAtLeast(0)
            val right = (centerPxX + halfPxX).coerceAtMost(width - 1)
            val top = (centerPxY - halfPxY).coerceAtLeast(0)
            val bottom = (centerPxY + halfPxY).coerceAtMost(height - 1)
            val stepX = ((right - left + 1) / 18).coerceAtLeast(1)
            val stepY = ((bottom - top + 1) / 18).coerceAtLeast(1)
            var luminanceSum = 0.0
            var nearBlackCount = 0
            var count = 0
            var y = top
            while (y <= bottom) {
                var x = left
                while (x <= right) {
                    val color = pixelAt(x, y)
                    val red = (color shr 16) and 0xff
                    val green = (color shr 8) and 0xff
                    val blue = color and 0xff
                    val luminance = 0.2126 * red + 0.7152 * green + 0.0722 * blue
                    luminanceSum += luminance
                    if (red <= 6 && green <= 6 && blue <= 6) nearBlackCount++
                    count++
                    x += stepX
                }
                y += stepY
            }
            val mean = if (count == 0) 0f else (luminanceSum / count).toFloat()
            val blackRatio = if (count == 0) 1f else nearBlackCount.toFloat() / count
            // Pure/near-pure black is a strong rendering failure signal. Avoid
            // treating ordinary dark card backgrounds as missing content.
            val unrendered = count == 0 || (mean <= 7.5f && blackRatio >= 0.94f)
            Slot(index, mean, blackRatio, count, unrendered)
        }
        val failed = slots.filter { it.appearsUnrendered }
        return Result(
            slots = slots,
            allSlotsRendered = failed.isEmpty(),
            reason = if (failed.isEmpty()) "all_slots_have_visible_pixels"
                else "unrendered_slots_" + failed.joinToString("_") { (it.index + 1).toString() }
        )
    }
}
