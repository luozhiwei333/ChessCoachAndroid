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

    /** Preserve the original projected margin and also check the actual rounded gesture pixel. */
    fun clearOfPanel(
        x: Float, y: Float, aspect: Float, width: Int, height: Int,
        left: Int, top: Int, panelWidth: Int, panelHeight: Int, margin: Int
    ): Boolean {
        val pixel = NormalizedScreenCoordinates.map(x, y, width, height) ?: return false
        if (!aspect.isFinite() || aspect <= 1f || kotlin.math.abs(width.toFloat() / height - aspect) > .025f ||
            panelWidth <= 0 || panelHeight <= 0 || margin < 0) return false
        val horizontal = (left.toLong() - margin)..(left.toLong() + panelWidth + margin)
        val vertical = (top.toLong() - margin)..(top.toLong() + panelHeight + margin)
        if (pixel.x.toLong() in horizontal && pixel.y.toLong() in vertical) return false
        return !(x * width in horizontal.first.toFloat()..horizontal.last.toFloat() &&
            y * height in vertical.first.toFloat()..vertical.last.toFloat())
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
