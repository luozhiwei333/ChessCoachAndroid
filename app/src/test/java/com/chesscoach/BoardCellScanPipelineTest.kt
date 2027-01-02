package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardCellScanPipelineTest {
    private val width = 200
    private val height = 100
    private fun roi(index: Int): BoardCellPixelRoi {
        val column = index % 7
        val row = index / 7
        return BoardCellPixelRoi(
            column / 7f + 0.01f, row / 6f + 0.01f,
            (column + 1) / 7f - 0.01f, (row + 1) / 6f - 0.01f
        )
    }
    private fun pixels() = IntArray(width * height) { 0xff606060.toInt() }
    private fun geometry(id: String = "cal-1"): BoardGridGeometryCalibration {
        val centers = (0 until 37).map {
            val r = roi(it)
            NormalizedPoint((r.left + r.right) / 2f, (r.top + r.bottom) / 2f)
        }
        return BoardGridGeometryCalibration(
            id, "cn-s19-build", width.toFloat() / height, 0.08f, 0.08f,
            centers.take(28), centers.drop(28), true
        )
    }
    private fun profile(g: BoardGridGeometryCalibration = geometry()) =
        BoardCellEmptyAppearanceProfile.fromExplicitlyLabeledEmptyFrame(
            "labelled-empty-frame", width, height, "cn-s19-build", pixels(),
            g, (0 until 37).map(::roi), true
        )!!
    private fun scan(
        frame: IntArray = pixels(),
        g: BoardGridGeometryCalibration = geometry(),
        p: BoardCellEmptyAppearanceProfile? = profile(g),
        positives: List<BoardCellPositiveEvidence> = emptyList(),
        occlusions: List<BoardCellOcclusionEvidence> = emptyList()
    ) = BoardCellScanPipeline.scan(
        "live-frame-1", width, height, "cn-s19-build", frame, g, p, positives, occlusions
    )

    @Test fun sameCalibrationEmptyProfileProducesComplete37CellScan() {
        val result = scan()
        assertTrue(result.accepted)
        assertEquals("complete_same_frame_scan", result.reason)
        assertEquals(37, result.cells.size)
        assertTrue(result.cells.all { it.state == BoardScanState.EMPTY })
        assertEquals(28, result.coverage.scannedBoardCells)
        assertEquals(9, result.coverage.scannedBenchSlots)
    }

    @Test fun sameFramePositiveEvidenceCanPromoteOneChangedCellToOccupied() {
        val frame = pixels()
        val cell = roi(0)
        for (y in (cell.top * height).toInt() until (cell.bottom * height).toInt())
            for (x in (cell.left * width).toInt() until (cell.right * width).toInt())
                frame[y * width + x] = 0xffd02020.toInt()
        val evidence = BoardCellPositiveEvidence(BoardScanRegion.BOARD, 0, "live-frame-1", "cal-1", 0.98f)
        val result = scan(frame = frame, positives = listOf(evidence))
        assertTrue(result.accepted)
        assertEquals(BoardScanState.OCCUPIED, result.cells.first().state)
        assertEquals(36, result.cells.count { it.state == BoardScanState.EMPTY })
    }

    @Test fun detectorRangePositiveEvidenceCanMarkOneCellOccupied() {
        val frame = pixels()
        val cell = roi(0)
        for (y in (cell.top * height).toInt() until (cell.bottom * height).toInt())
            for (x in (cell.left * width).toInt() until (cell.right * width).toInt())
                frame[y * width + x] = 0xffd02020.toInt()
        val evidence = BoardCellPositiveEvidence(BoardScanRegion.BOARD, 0, "live-frame-1", "cal-1", 0.70f)
        val result = scan(frame = frame, positives = listOf(evidence))
        assertTrue(result.accepted)
        assertEquals(BoardScanState.OCCUPIED, result.cells.first().state)
    }

    @Test fun missingProfileLeavesEveryKnownCellUnknown() {
        val result = scan(p = null)
        assertFalse(result.accepted)
        assertEquals("missing_or_untrusted_empty_profile", result.reason)
        assertEquals(37, result.cells.size)
        assertTrue(result.cells.all { it.state == BoardScanState.UNKNOWN })
        assertFalse(result.coverage.complete)
    }

    @Test fun profileFromAnotherGeometryCannotBeCombined() {
        val result = scan(g = geometry("other-calibration"), p = profile())
        assertFalse(result.accepted)
        assertEquals("empty_profile_geometry_mismatch", result.reason)
        assertTrue(result.cells.all { it.state == BoardScanState.UNKNOWN })
    }

    @Test fun staleEvidenceRejectsTheWholeFrameAndNeverReusesPriorCells() {
        val stale = BoardCellPositiveEvidence(BoardScanRegion.BOARD, 0, "previous-frame", "cal-1", 0.99f)
        val result = scan(positives = listOf(stale))
        assertFalse(result.accepted)
        assertEquals("stale_external_evidence", result.reason)
        assertTrue(result.cells.all { it.state == BoardScanState.UNKNOWN })
    }

    @Test fun occlusionPreventsCompleteCoverageEvenWhenEmptyPixelsMatch() {
        val occlusion = BoardCellOcclusionEvidence(BoardScanRegion.BOARD, 0, "live-frame-1", "cal-1", 0.95f)
        val result = scan(occlusions = listOf(occlusion))
        assertFalse(result.accepted)
        assertEquals(BoardScanState.UNKNOWN, result.cells.first().state)
        assertEquals(36, result.cells.count { it.state == BoardScanState.EMPTY })
        assertFalse(result.coverage.complete)
    }

    @Test fun sameIdButSwappedGeometryCannotReuseOldEmptyProfile() {
        val original = geometry()
        val swapped = original.boardCellCenters.toMutableList().apply {
            val first = this[0]; this[0] = this[1]; this[1] = first
        }
        val result = scan(g = original.copy(boardCellCenters = swapped), p = profile(original))
        assertFalse(result.accepted)
        assertEquals("empty_profile_geometry_mismatch", result.reason)
        assertTrue(result.cells.all { it.state == BoardScanState.UNKNOWN })
    }

    @Test fun closeAnchorSwappedEmptyRoisCannotBeCalibrated() {
        val g = geometry().copy(boardCellCenters = geometry().boardCellCenters.toMutableList().apply {
            this[0] = NormalizedPoint(0.07f, 0.08f)
            this[1] = NormalizedPoint(0.13f, 0.08f)
        })
        val rois = (0 until 37).map(::roi).toMutableList().apply {
            this[0] = BoardCellPixelRoi(0.105f, 0.055f, 0.155f, 0.105f)
            this[1] = BoardCellPixelRoi(0.045f, 0.055f, 0.095f, 0.105f)
        }
        val correctRois = rois.toMutableList().apply {
            val first = this[0]; this[0] = this[1]; this[1] = first
        }
        assertTrue(BoardCellEmptyAppearanceProfile.fromExplicitlyLabeledEmptyFrame(
            "empty", width, height, "cn-s19-build", pixels(), g, correctRois, true
        ) != null)
        val labeled = BoardCellEmptyAppearanceProfile.fromExplicitlyLabeledEmptyFrame(
            "empty", width, height, "cn-s19-build", pixels(), g, rois, true
        )
        assertEquals(null, labeled)
        val samples = (0 until 3).map { i -> BoardCellEmptyFrameSample(
            "sample-$i", "a".repeat(64), 1000L + 700L*i, width, height, "cn-s19-build", pixels()
        ) }
        val stable = BoardCellEmptyAppearanceProfile.fromStableExplicitlyLabeledEmptyFrames(
            samples, width, height, "cn-s19-build", g, rois, true
        )
        assertEquals(null, stable)
    }

    @Test fun untrustedGeometryProducesNoAddressableCellResults() {
        val result = scan(g = geometry().copy(verifiedOnDevice = false), p = profile())
        assertFalse(result.accepted)
        assertEquals("missing_or_untrusted_geometry", result.reason)
        assertTrue(result.cells.isEmpty())
    }
}
