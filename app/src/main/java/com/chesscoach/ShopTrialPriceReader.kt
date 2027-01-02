package com.chesscoach

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Bounded, same-frame displayed-price corroboration for the selected calibrated slot. */
internal object ShopTrialPriceReader {
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int)
    data class Reading(val price: Int?, val conflict: Boolean = false)

    fun crop(calibration: ShopRegionCalibration, first: ShopChampionDiagnostics.Candidate,
             width: Int, height: Int, slot: Int = 0): Box? {
        // The 640-wide replay did not reliably recognize the actual price.
        // Require a larger source for the trial, not an upscaled small screenshot.
        if (slot !in 0..4 || width < 1000 || height <= 0 || !calibration.verifiedOnDevice ||
            calibration.slotCentersX.size != 5 || calibration.slotCentersX.any { it !in 0f..1f } ||
            calibration.slotHalfWidth !in .001f.. .2f || calibration.slotHalfHeight !in .001f.. .2f ||
            calibration.slotCenterY !in 0f..1f || first.matchMethod != "exact" ||
            first.confidence !in .85f..1f ||
            !calibration.screenAspectRatio.isFinite() ||
            abs(width.toFloat()/height-calibration.screenAspectRatio) > .04f ||
            first.normalizedCenterX !in 0f..1f || first.normalizedCenterY !in 0f..0.5f ||
            abs(first.normalizedCenterX-calibration.slotCentersX[slot]) > calibration.slotHalfWidth ||
            abs(first.normalizedCenterY-calibration.slotCenterY) > calibration.slotHalfHeight
        ) return null
        val gaps = calibration.slotCentersX.zipWithNext { a,b -> b-a }
        val pitch = gaps.average().toFloat()
        if (pitch !in .10f.. .23f || gaps.any { !it.isFinite() || abs(it-pitch) > .20f*pitch } ||
            first.normalizedBoxWidth !in .005f..(.74f*pitch) ||
            first.normalizedBoxHeight !in .01f.. .08f) return null

        // Use the actual left edge of this OCR name, not fixed recording pixels
        // or card-center assumptions. Visible small price is near the right edge.
        val nameLeft = first.normalizedCenterX-first.normalizedBoxWidth/2f
        val left = nameLeft + .78f*pitch
        val right = nameLeft + .89f*pitch
        val halfHeight = (.90f*first.normalizedBoxHeight).coerceIn(.028f,.045f)
        val top = first.normalizedCenterY-halfHeight
        val bottom = first.normalizedCenterY+halfHeight
        if (nameLeft < 0f || left < 0f || right > 1f || top < 0f || bottom > 1f ||
            left >= right || top >= bottom || left <= first.normalizedCenterX+first.normalizedBoxWidth/2f)
            return null
        return Box(floor(left*width).toInt(),floor(top*height).toInt(),
            ceil(right*width).toInt(),ceil(bottom*height).toInt())
    }

    private fun digit(text: String, confidence: Float): Int? =
        text.trim().takeIf { confidence in .90f..1f && it.length == 1 &&
            it[0] in '1'..'7' }?.toIntOrNull()

    fun fromLines(lines: List<OcrLine>, box: Box, ocrWidth: Int, ocrHeight: Int,
                  sourceWidth: Int, sourceHeight: Int): Reading {
        if (ocrWidth <= 0 || ocrHeight <= 0 || sourceWidth <= 0 || sourceHeight <= 0)
            return Reading(null)
        val prices = lines.mapNotNull { line ->
            if (line.left < 0 || line.top < 0 || line.right > ocrWidth || line.bottom > ocrHeight ||
                line.left >= line.right || line.top >= line.bottom) return@mapNotNull null
            val x = (line.left.toFloat()+line.right)/2f/ocrWidth*sourceWidth
            val y = (line.top.toFloat()+line.bottom)/2f/ocrHeight*sourceHeight
            val lineWidth = (line.right-line.left).toFloat()/ocrWidth*sourceWidth
            val lineHeight = (line.bottom-line.top).toFloat()/ocrHeight*sourceHeight
            if (x < box.left || x >= box.right || y < box.top || y >= box.bottom ||
                lineWidth > 1.5f*(box.right-box.left) || lineHeight > 1.5f*(box.bottom-box.top))
                return@mapNotNull null
            digit(line.text,line.confidence)
        }.distinct()
        return Reading(prices.singleOrNull(),prices.size > 1)
    }

    fun fromCrop(reading: Pair<String,Float>?): Int? = reading?.let { digit(it.first,it.second) }

    /** Only an unreadable first crop may be retried. A conflicting or reliable
     * mismatched digit is never overridden by a second crop. */
    fun canTryShift(price: Int?, conflict: Boolean, firstStartedAt: Long,
                    capturedAt: Long, now: Long): Boolean =
        price == null && !conflict && now-firstStartedAt in 0L..120L &&
            now-capturedAt in 0L..1_150L

    fun shiftedRight(box: Box, calibration: ShopRegionCalibration, sourceWidth: Int): Box? {
        if (sourceWidth < 1000 || calibration.slotCentersX.size != 5 ||
            calibration.slotCentersX.any { it !in 0f..1f }) return null
        val pitch = calibration.slotCentersX.zipWithNext { a,b -> b-a }.average().toFloat()
        if (pitch !in .10f.. .23f) return null
        val offset = kotlin.math.round(.025f*pitch*sourceWidth).toInt().coerceAtLeast(1)
        val shifted = box.copy(left=box.left+offset,right=box.right+offset)
        return shifted.takeIf { it.left in 0 until it.right && it.right <= sourceWidth }
    }
}
