package com.chesscoach

/** Conservative interactive-window check for an expressly requested test tap. */
internal object TrialWindowSafety {
    data class Window(
        val id: Int, val layer: Int, val targetApplication: Boolean,
        val left: Int, val top: Int, val right: Int, val bottom: Int
    ) {
        fun valid(): Boolean = right > left && bottom > top
        fun contains(point: ScreenPoint): Boolean =
            valid() && point.x >= left && point.x < right && point.y >= top && point.y < bottom
    }

    fun isClear(point: ScreenPoint, windows: List<Window>): Boolean {
        if (windows.map { it.id }.distinct().size != windows.size) return false
        val target = windows.filter { it.targetApplication && it.contains(point) }
            .maxByOrNull { it.layer } ?: return false
        // Unknown window identity is represented as non-target. Any reported
        // higher/same-layer occluder prevents dispatch, not just known app types.
        return windows.none {
            it.id != target.id && it.layer >= target.layer &&
                (!it.valid() || it.contains(point))
        }
    }
}
