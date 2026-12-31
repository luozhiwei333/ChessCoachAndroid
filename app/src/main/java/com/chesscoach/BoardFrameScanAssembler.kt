package com.chesscoach

/**
 * Explicit per-cell evidence supplied by a visual classifier for one captured
 * frame. This type intentionally does not infer EMPTY from absent detections.
 */
data class BoardCellVisualAssessment(
    val region: BoardScanRegion,
    val index: Int,
    val state: BoardScanState,
    val frameId: String,
    val confidence: Float
) {
    init {
        require(
            when (region) {
                BoardScanRegion.BOARD -> index in 0 until 28
                BoardScanRegion.BENCH -> index in 0 until 9
            }
        ) { "Cell index is outside the selected scan region" }
        require(frameId.isNotBlank())
        require(confidence.isFinite() && confidence in 0f..1f)
    }
}

/**
 * Converts sparse/partial classifier output into a fixed 37-cell frame record.
 * Missing, duplicate, stale, or low-confidence evidence becomes UNKNOWN.
 *
 * This assembler is deliberately downstream of a real per-cell visual
 * classifier. It does not itself inspect pixels and must not be treated as a
 * production scanner until such a classifier is connected and validated.
 */
object BoardFrameScanAssembler {
    data class Result(
        val cells: List<BoardCellScanResult>,
        val coverage: BoardScanCoverageVerifier.Result
    )

    fun assemble(
        frameId: String,
        width: Int,
        height: Int,
        gameBuild: String,
        geometry: BoardGridGeometryCalibration?,
        assessments: List<BoardCellVisualAssessment>,
        minimumConfidence: Float = 0.90f,
        minimumPositiveConfidence: Float = 0.65f
    ): Result {
        val validMinimumConfidence = minimumConfidence.isFinite() && minimumConfidence in 0f..1f &&
            minimumPositiveConfidence.isFinite() && minimumPositiveConfidence in 0f..1f
        val validGeometry = geometry?.takeIf {
            it.isValidFor(width, height, gameBuild)
        }
        val expected = buildList {
            repeat(28) { add(BoardScanRegion.BOARD to it) }
            repeat(9) { add(BoardScanRegion.BENCH to it) }
        }
        val grouped = assessments.groupBy { it.region to it.index }
        val cells = if (validGeometry == null || frameId.isBlank() || !validMinimumConfidence) {
            emptyList()
        } else expected.map { key ->
            val matches = grouped[key].orEmpty()
            val assessment = matches.singleOrNull()
            val usable = assessment != null &&
                assessment.frameId == frameId &&
                assessment.confidence >= (if (assessment.state == BoardScanState.OCCUPIED) {
                    minimumPositiveConfidence
                } else minimumConfidence) &&
                assessment.state != BoardScanState.UNKNOWN &&
                assessment.state != BoardScanState.OCCLUDED
            BoardCellScanResult(
                region = key.first,
                index = key.second,
                state = if (usable) assessment!!.state else BoardScanState.UNKNOWN,
                frameId = frameId,
                confidence = if (usable) assessment!!.confidence else 0f
            )
        }
        val coverage = BoardScanCoverageVerifier.verify(
            frameId = frameId,
            calibrationId = validGeometry?.calibrationId.orEmpty(),
            gameBuild = gameBuild,
            expectedCalibrationId = validGeometry?.calibrationId.orEmpty(),
            expectedGameBuild = gameBuild,
            results = cells,
            minimumConfidence = minimumConfidence,
            minimumPositiveConfidence = minimumPositiveConfidence
        )
        return Result(cells, coverage)
    }
}
