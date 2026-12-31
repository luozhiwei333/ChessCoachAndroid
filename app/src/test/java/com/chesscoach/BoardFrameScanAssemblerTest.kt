package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardFrameScanAssemblerTest {
    private fun geometry(verified: Boolean = true): BoardGridGeometryCalibration {
        val board = (0 until 28).map { index ->
            NormalizedPoint(0.05f + (index % 7) * 0.10f, 0.10f + (index / 7) * 0.10f)
        }
        val bench = (0 until 9).map { index ->
            NormalizedPoint(0.08f + index * 0.10f, 0.80f)
        }
        return BoardGridGeometryCalibration(
            calibrationId = "cal-1",
            gameBuild = "cn-s19-build",
            frameAspectRatio = 1600f / 720f,
            detectionToleranceX = 0.02f,
            detectionToleranceY = 0.02f,
            boardCellCenters = board,
            benchSlotCenters = bench,
            verifiedOnDevice = verified
        )
    }

    private fun assessments() =
        (0 until 28).map {
            BoardCellVisualAssessment(BoardScanRegion.BOARD, it, BoardScanState.EMPTY, "frame-1", 0.99f)
        } + (0 until 9).map {
            BoardCellVisualAssessment(BoardScanRegion.BENCH, it, BoardScanState.EMPTY, "frame-1", 0.99f)
        }

    private fun assemble(
        rows: List<BoardCellVisualAssessment>,
        calibration: BoardGridGeometryCalibration = geometry()
    ) = BoardFrameScanAssembler.assemble(
        "frame-1", 1600, 720, "cn-s19-build", calibration, rows
    )

    @Test fun assessmentRejectsOutOfRangeRegionIndex() {
        val boardFailure = runCatching {
            BoardCellVisualAssessment(BoardScanRegion.BOARD, 28, BoardScanState.EMPTY, "frame-1", 0.99f)
        }
        val benchFailure = runCatching {
            BoardCellVisualAssessment(BoardScanRegion.BENCH, 9, BoardScanState.EMPTY, "frame-1", 0.99f)
        }
        assertTrue(boardFailure.isFailure)
        assertTrue(benchFailure.isFailure)
    }

    @Test fun completeExplicitSameFrameEvidencePasses() {
        val rows = assessments().toMutableList()
        rows[3] = rows[3].copy(state = BoardScanState.OCCUPIED)
        val result = assemble(rows)
        assertTrue(result.coverage.complete)
        assertEquals(37, result.cells.size)
        assertEquals(BoardScanState.OCCUPIED, result.cells[3].state)
    }

    @Test fun occupiedEvidenceUsesSeparatePositiveThresholdWithoutWeakeningEmptyThreshold() {
        val rows = assessments().toMutableList()
        rows[3] = rows[3].copy(state = BoardScanState.OCCUPIED, confidence = 0.70f)
        val result = assemble(rows)
        assertTrue(result.coverage.complete)
        assertEquals(BoardScanState.OCCUPIED, result.cells[3].state)

        val lowEmpty = assessments().toMutableList()
        lowEmpty[4] = lowEmpty[4].copy(confidence = 0.70f)
        val rejectedEmpty = assemble(lowEmpty)
        assertFalse(rejectedEmpty.coverage.complete)
        assertEquals(BoardScanState.UNKNOWN, rejectedEmpty.cells[4].state)

        val lowOccupied = assessments().toMutableList()
        lowOccupied[3] = lowOccupied[3].copy(state = BoardScanState.OCCUPIED, confidence = 0.64f)
        val rejectedOccupied = assemble(lowOccupied)
        assertFalse(rejectedOccupied.coverage.complete)
        assertEquals(BoardScanState.UNKNOWN, rejectedOccupied.cells[3].state)
    }

    @Test fun missingAssessmentBecomesUnknownNotEmpty() {
        val result = assemble(assessments().dropLast(1))
        assertFalse(result.coverage.complete)
        assertEquals(BoardScanState.UNKNOWN, result.cells.last().state)
        assertEquals("cell_not_classified", result.coverage.reason)
    }

    @Test fun duplicateAssessmentBecomesUnknown() {
        val rows = assessments() + assessments().first()
        val result = assemble(rows)
        assertFalse(result.coverage.complete)
        assertEquals(BoardScanState.UNKNOWN, result.cells.first().state)
    }

    @Test fun staleOrLowConfidenceEvidenceBecomesUnknown() {
        val stale = assessments().toMutableList()
        stale[0] = stale[0].copy(frameId = "old-frame")
        assertEquals(BoardScanState.UNKNOWN, assemble(stale).cells.first().state)
        val low = assessments().toMutableList()
        low[1] = low[1].copy(confidence = 0.89f)
        assertEquals(BoardScanState.UNKNOWN, assemble(low).cells[1].state)
    }

    @Test fun unknownAndOccludedRemainUnclassified() {
        for (state in listOf(BoardScanState.UNKNOWN, BoardScanState.OCCLUDED)) {
            val rows = assessments().toMutableList()
            rows[2] = rows[2].copy(state = state)
            assertEquals(BoardScanState.UNKNOWN, assemble(rows).cells[2].state)
        }
    }

    @Test fun occlusionConflictingWithEmptyNeverProducesEmpty() {
        val rows = assessments()
        for (index in listOf(0, 27, 28, 36)) {
            val occluded = rows[index].copy(state = BoardScanState.OCCLUDED)
            for (conflicting in listOf(rows + occluded, listOf(occluded) + rows)) {
                val result = assemble(conflicting)
                assertFalse(result.coverage.complete)
                assertEquals(BoardScanState.UNKNOWN, result.cells[index].state)
                assertEquals(0f, result.cells[index].confidence, 0f)
            }
        }
    }

    @Test fun unverifiedOrMismatchedGeometryCannotProduceCoverage() {
        assertTrue(assemble(assessments(), geometry(false)).cells.isEmpty())
        val result = BoardFrameScanAssembler.assemble(
            "frame-1", 1600, 720, "different-build", geometry(), assessments()
        )
        assertTrue(result.cells.isEmpty())
        assertFalse(result.coverage.complete)
    }

    @Test fun invalidConfidenceThresholdCannotExposeClassifiedCells() {
        for (threshold in listOf(Float.NaN, -0.01f, 1.01f)) {
            val result = BoardFrameScanAssembler.assemble(
                "frame-1", 1600, 720, "cn-s19-build", geometry(), assessments(),
                minimumConfidence = threshold
            )
            assertTrue(result.cells.isEmpty())
            assertFalse(result.coverage.complete)
            assertEquals("invalid_confidence_threshold", result.coverage.reason)
        }
    }
}
