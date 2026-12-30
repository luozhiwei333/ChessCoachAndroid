package com.chesscoach

/**
 * Builds conservative, non-overlapping normalized sampling crops around the 37
 * authenticated geometry centers. These are appearance ROIs, not cell polygons.
 */
object BoardCellPixelRoiFactory {
    fun fromGeometry(geometry: BoardGridGeometryCalibration): List<BoardCellPixelRoi>? {
        val centers = geometry.boardCellCenters + geometry.benchSlotCenters
        if (geometry.calibrationId.isBlank() || geometry.gameBuild.isBlank() ||
            !geometry.frameAspectRatio.isFinite() || geometry.frameAspectRatio <= 1f ||
            centers.size != 37 || centers.any {
                !it.x.isFinite() || !it.y.isFinite() || it.x !in 0f..1f || it.y !in 0f..1f
            } || centers.distinct().size != 37
        ) return null
        val rois = centers.mapIndexed { index, center ->
            val nearest = centers.indices.asSequence().filter { it != index }.map { other ->
                val dx = center.x - centers[other].x
                val dy = center.y - centers[other].y
                kotlin.math.sqrt(dx * dx + dy * dy)
            }.minOrNull() ?: return null
            val halfExtent = nearest * 0.28f
            if (!halfExtent.isFinite() || halfExtent < 0.006f) return null
            val radius = halfExtent.coerceAtMost(0.04f)
            BoardCellPixelRoi(
                (center.x - radius).coerceAtLeast(0f),
                (center.y - radius).coerceAtLeast(0f),
                (center.x + radius).coerceAtMost(1f),
                (center.y + radius).coerceAtMost(1f)
            ).takeIf { it.isValid() } ?: return null
        }
        for (i in rois.indices) for (j in i + 1 until rois.size) {
            val a = rois[i]; val b = rois[j]
            if (maxOf(a.left, b.left) < minOf(a.right, b.right) &&
                maxOf(a.top, b.top) < minOf(a.bottom, b.bottom)
            ) return null
        }
        return rois
    }
}
