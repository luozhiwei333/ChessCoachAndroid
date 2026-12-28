package com.chesscoach

import kotlin.math.roundToInt

data class ScreenPoint(val x: Int, val y: Int)

/** Converts normalized [0,1] screen coordinates to current physical display pixels. */
object NormalizedScreenCoordinates {
    fun map(x: Float, y: Float, width: Int, height: Int): ScreenPoint? {
        if (width <= 0 || height <= 0) return null
        if (!x.isFinite() || !y.isFinite()) return null
        if (x < 0f || x > 1f || y < 0f || y > 1f) return null

        return ScreenPoint(
            x = (x * (width - 1)).roundToInt(),
            y = (y * (height - 1)).roundToInt()
        )
    }
}
