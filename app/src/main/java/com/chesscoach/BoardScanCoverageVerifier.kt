package com.chesscoach

/**
 * Per-cell visual scan outcome for the 7x4 board and 9-slot bench.
 * A missing detection is never interpreted as an empty cell: the scanner must
 * explicitly classify every calibrated cell as occupied or empty.
 */
enum class BoardScanRegion { BOARD, BENCH }
enum class BoardScanState { OCCUPIED, EMPTY, OCCLUDED, UNKNOWN }

data class BoardCellScanResult(
    val region: BoardScanRegion,
    val index: Int,
    val state: BoardScanState,
    val frameId: String,
    val confidence: Float
) {
    init {
        require(index >= 0)
        require(frameId.isNotBlank())
        require(confidence.isFinite() && confidence in 0f..1f)
    }
}

/**
 * Fail-closed coverage validator. It proves only that all calibrated cells
 * received an explicit high-confidence occupied/empty classification on one
 * exact frame. It does not prove champion identity; that remains separate.
 */
object BoardScanCoverageVerifier {
    data class Result(
        val complete: Boolean,
        val reason: String,
        val scannedBoardCells: Int,
        val scannedBenchSlots: Int
    )

    fun verify(
        frameId: String,
        calibrationId: String,
        gameBuild: String,
        expectedCalibrationId: String,
        expectedGameBuild: String,
        results: List<BoardCellScanResult>,
        minimumConfidence: Float = 0.90f,
        minimumPositiveConfidence: Float = 0.65f
    ): Result {
        fun reject(reason: String) = Result(false, reason, 0, 0)
        if (frameId.isBlank() || calibrationId.isBlank() || gameBuild.isBlank() ||
            expectedCalibrationId.isBlank() || expectedGameBuild.isBlank()
        ) return reject("missing_provenance")
        if (calibrationId != expectedCalibrationId || gameBuild != expectedGameBuild) {
            return reject("calibration_or_build_mismatch")
        }
        if (!minimumConfidence.isFinite() || minimumConfidence !in 0f..1f ||
            !minimumPositiveConfidence.isFinite() || minimumPositiveConfidence !in 0f..1f
        ) {
            return reject("invalid_confidence_threshold")
        }
        if (results.size != 37) return reject("cell_count_mismatch")
        if (results.any { it.frameId != frameId }) return reject("frame_mismatch")
        if (results.any { it.state == BoardScanState.OCCLUDED || it.state == BoardScanState.UNKNOWN }) {
            return reject("cell_not_classified")
        }
        if (results.any { result ->
                result.confidence < if (result.state == BoardScanState.OCCUPIED) {
                    minimumPositiveConfidence
                } else minimumConfidence
            }
        ) return reject("low_confidence_cell")
        val board = results.filter { it.region == BoardScanRegion.BOARD }
        val bench = results.filter { it.region == BoardScanRegion.BENCH }
        if (board.size != 28 || board.map { it.index }.toSet() != (0..27).toSet()) {
            return reject("board_coverage_incomplete")
        }
        if (bench.size != 9 || bench.map { it.index }.toSet() != (0..8).toSet()) {
            return reject("bench_coverage_incomplete")
        }
        if (results.map { it.region to it.index }.toSet().size != 37) {
            return reject("duplicate_cell")
        }
        return Result(true, "complete", board.size, bench.size)
    }
}
