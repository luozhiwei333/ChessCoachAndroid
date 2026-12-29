package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import kotlin.math.min

/** Shared aspect-fit transform used by drawing and touch hit-testing. */
object ShopCalibrationCoordinates {
    data class ImageRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
    }

    fun fit(containerWidth: Int, containerHeight: Int, imageWidth: Int, imageHeight: Int): ImageRect? {
        if (containerWidth <= 0 || containerHeight <= 0 || imageWidth <= 0 || imageHeight <= 0) return null
        val scale = min(containerWidth.toFloat() / imageWidth, containerHeight.toFloat() / imageHeight)
        if (!scale.isFinite() || scale <= 0f) return null
        val width = imageWidth * scale
        val height = imageHeight * scale
        val left = (containerWidth - width) / 2f
        val top = (containerHeight - height) / 2f
        return ImageRect(left, top, left + width, top + height)
    }

    fun mapTouch(x: Float, y: Float, rect: ImageRect): NormalizedPoint? {
        if (!x.isFinite() || !y.isFinite() || rect.width <= 0f || rect.height <= 0f) return null
        if (x < rect.left || x > rect.right || y < rect.top || y > rect.bottom) return null
        return NormalizedPoint(
            ((x - rect.left) / rect.width).coerceIn(0f, 1f),
            ((y - rect.top) / rect.height).coerceIn(0f, 1f)
        )
    }
}
