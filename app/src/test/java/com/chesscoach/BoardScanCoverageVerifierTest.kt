package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardScanCoverageVerifierTest {
    private fun fullScan(frameId: String = "frame-1") =
        (0..27).map { BoardCellScanResult(BoardScanRegion.BOARD, it, BoardScanState.EMPTY, frameId, 0.99f) } +
            (0..8).map { BoardCellScanResult(BoardScanRegion.BENCH, it, BoardScanState.EMPTY, frameId, 0.99f) }

    private fun verify(results: List<BoardCellScanResult>) =
        BoardScanCoverageVerifier.verify(
            "frame-1", "cal-1", "cn-s19-build", "cal-1", "cn-s19-build", results
        )

    @Test fun acceptsOnlyExplicitClassificationForAll37Cells() {
        val results = fullScan().toMutableList()
        results[0] = results[0].copy(state = BoardScanState.OCCUPIED)
        val result = verify(results)
        assertTrue(result.complete)
        assertEquals(28, result.scannedBoardCells)
        assertEquals(9, result.scannedBenchSlots)
    }

    @Test fun missingCellIsNotTreatedAsEmpty() {
        val result = verify(fullScan().dropLast(1))
        assertFalse(result.complete)
        assertEquals("cell_count_mismatch", result.reason)
    }

    @Test fun occludedAndUnknownCellsRejectCoverage() {
        for (state in listOf(BoardScanState.OCCLUDED, BoardScanState.UNKNOWN)) {
            val rows = fullScan().toMutableList()
            rows[4] = rows[4].copy(state = state)
            assertEquals("cell_not_classified", verify(rows).reason)
        }
    }

    @Test fun lowConfidenceAndWrongFrameRejectCoverage() {
        val low = fullScan().toMutableList()
        low[8] = low[8].copy(confidence = 0.89f)
        assertEquals("low_confidence_cell", verify(low).reason)
        val stale = fullScan().toMutableList()
        stale[9] = stale[9].copy(frameId = "older-frame")
        assertEquals("frame_mismatch", verify(stale).reason)
    }

    @Test fun duplicateOrMissingIndicesRejectCoverage() {
        val duplicate = fullScan().toMutableList()
        duplicate[1] = duplicate[1].copy(index = 0)
        assertEquals("board_coverage_incomplete", verify(duplicate).reason)
        val wrongBench = fullScan().toMutableList()
        wrongBench[36] = wrongBench[36].copy(index = 7)
        assertEquals("bench_coverage_incomplete", verify(wrongBench).reason)
    }

    @Test fun calibrationAndBuildMustMatch() {
        val result = BoardScanCoverageVerifier.verify(
            "frame-1", "old-cal", "cn-s19-build", "cal-1", "cn-s19-build", fullScan()
        )
        assertEquals("calibration_or_build_mismatch", result.reason)
    }
}
