package com.chesscoach

/**
 * Read-only bench occupancy comparison for the explicitly requested test purchase.
 * Neither occupancy change nor unchanged occupancy establishes champion ownership.
 * Unknown/occluded slots, different profiles, and reused frames are inconclusive.
 */
internal object TrialBenchEvidence {
    data class Context(
        val geometry: BoardGridGeometryCalibration,
        val emptyReferenceFrame: String,
        val groundProfile: UnitGroundPointProfile,
        val width: Int, val height: Int, val gameBuild: String
    )

    class Snapshot private constructor(
        val context: Context,
        val frameId: String,
        val capturedAt: Long,
        val occupied: List<Boolean>
    ) {
        companion object {
            fun fromScan(context: Context, frameId: String, capturedAt: Long,
                         cells: List<BoardCellScanResult>): Snapshot? {
                if (frameId.isBlank() || capturedAt <= 0 || context.emptyReferenceFrame.isBlank() ||
                    !context.geometry.isValidFor(context.width, context.height, context.gameBuild) ||
                    !context.groundProfile.isValidFor(context.width, context.height, context.gameBuild) ||
                    context.groundProfile.calibrationId != context.geometry.calibrationId
                ) return null
                val bench = cells.filter { it.region == BoardScanRegion.BENCH }.sortedBy { it.index }
                if (bench.map { it.index } != (0..8).toList() ||
                    bench.any { it.frameId != frameId || when (it.state) {
                        BoardScanState.EMPTY -> it.confidence < .90f
                        BoardScanState.OCCUPIED -> it.confidence < .65f
                        else -> true
                    } }) return null
                return Snapshot(context, frameId, capturedAt,
                    java.util.Collections.unmodifiableList(bench.map { it.state == BoardScanState.OCCUPIED }))
            }
        }
    }

    enum class Change { ONE_ADDITION, UNCHANGED, OTHER_CHANGE, INCONCLUSIVE }

    fun compare(before: Snapshot?, after: Snapshot?): Change {
        if (before == null || after == null || before.context != after.context ||
            before.frameId == after.frameId || after.capturedAt <= before.capturedAt)
            return Change.INCONCLUSIVE
        val added = before.occupied.indices.count { !before.occupied[it] && after.occupied[it] }
        val removed = before.occupied.indices.count { before.occupied[it] && !after.occupied[it] }
        return when {
            added == 1 && removed == 0 -> Change.ONE_ADDITION
            added == 0 && removed == 0 -> Change.UNCHANGED
            else -> Change.OTHER_CHANGE
        }
    }
}
