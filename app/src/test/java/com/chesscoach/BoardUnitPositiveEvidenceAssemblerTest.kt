package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardUnitPositiveEvidenceAssemblerTest {
    private val width = 1600
    private val height = 720
    private val build = "jcc-build-test"
    private val geometry = BoardGridGeometryCalibration(
        "cal-1", build, width.toFloat() / height, 0.02f, 0.02f,
        (0 until 28).map { i ->
            val row = i / 7
            NormalizedPoint((if (row % 2 == 0) 0.30f else 0.27f) + (i % 7) * 0.06f,
                0.40f + row * 0.10f)
        },
        (0 until 9).map { NormalizedPoint(0.10f + it * 0.10f, 0.92f) },
        true
    )
    private val profile = UnitGroundPointProfile(
        "cal-1", build, width.toFloat() / height, 0.08f, 0.02f,
        0.025f, 0.025f, true
    )

    private fun stableAt(
        point: NormalizedPoint,
        confidence: Float = 0.70f,
        supportingFrames: Int = 2
    ) = BoardUnitTemporalTracker.StableCandidate(
        BoardUnitVision.UnitCandidate(
            point.x - 0.015f, point.y - 0.005f,
            point.x + 0.015f, point.y + 0.005f,
            null, BoardUnitVision.Area.UNKNOWN, confidence
        ),
        supportingFrames, 3, "frame-live", build
    )

    @Test fun emitsCurrentFrameEvidenceForStableUnambiguousBoardAndBenchMatches() {
        val board = geometry.boardCellCenters[3]
        val bench = geometry.benchSlotCenters[4]
        val result = BoardUnitPositiveEvidenceAssembler.assemble(
            "frame-live", width, height, build,
            listOf(
                stableAt(NormalizedPoint(board.x, board.y - profile.boardOffsetY)),
                stableAt(NormalizedPoint(bench.x, bench.y - profile.benchOffsetY))
            ), profile, geometry
        )
        assertEquals(2, result.evidence.size)
        assertEquals(BoardScanRegion.BOARD, result.evidence[0].region)
        assertEquals(3, result.evidence[0].index)
        assertEquals(BoardScanRegion.BENCH, result.evidence[1].region)
        assertEquals(4, result.evidence[1].index)
        assertTrue(result.evidence.all { it.frameId == "frame-live" && it.calibrationId == "cal-1" })
    }

    @Test fun rejectsUnstableLowConfidenceAndUnmappedCandidates() {
        val board = geometry.boardCellCenters[3]
        val result = BoardUnitPositiveEvidenceAssembler.assemble(
            "frame-live", width, height, build,
            listOf(
                stableAt(NormalizedPoint(board.x, board.y - profile.boardOffsetY), supportingFrames = 1),
                stableAt(NormalizedPoint(board.x, board.y - profile.boardOffsetY), confidence = 0.60f),
                stableAt(NormalizedPoint(0.98f, 0.10f))
            ), profile, geometry
        )
        assertTrue(result.evidence.isEmpty())
        assertEquals(3, result.rejectedCandidates)
    }

    @Test fun rejectsStableCandidatesFromAnotherCaptureFrame() {
        val board = geometry.boardCellCenters[3]
        val stale = stableAt(
            NormalizedPoint(board.x, board.y - profile.boardOffsetY)
        ).copy(frameId = "previous-frame")
        val result = BoardUnitPositiveEvidenceAssembler.assemble(
            "frame-live", width, height, build, listOf(stale), profile, geometry
        )
        assertTrue(result.evidence.isEmpty())
        assertEquals(1, result.rejectedCandidates)
    }

    @Test fun rejectsStableCandidatesFromAnotherGameBuild() {
        val board = geometry.boardCellCenters[3]
        val stale = stableAt(
            NormalizedPoint(board.x, board.y - profile.boardOffsetY)
        ).copy(gameBuild = "old-game-build")
        val result = BoardUnitPositiveEvidenceAssembler.assemble(
            "frame-live", width, height, build, listOf(stale), profile, geometry
        )
        assertTrue(result.evidence.isEmpty())
        assertEquals(1, result.rejectedCandidates)
    }

    @Test fun duplicateCandidatesForOneCellAreBothRejected() {
        val board = geometry.boardCellCenters[3]
        val stable = stableAt(NormalizedPoint(board.x, board.y - profile.boardOffsetY))
        val result = BoardUnitPositiveEvidenceAssembler.assemble(
            "frame-live", width, height, build, listOf(stable, stable), profile, geometry
        )
        assertTrue(result.evidence.isEmpty())
        assertEquals(1, result.ambiguousCellCollisions)
    }

    @Test fun missingOrMismatchedCalibrationEmitsNoEvidence() {
        val board = geometry.boardCellCenters[3]
        val candidate = stableAt(NormalizedPoint(board.x, board.y - profile.boardOffsetY))
        assertTrue(BoardUnitPositiveEvidenceAssembler.assemble(
            "frame-live", width, height, build, listOf(candidate), null, geometry
        ).evidence.isEmpty())
        assertTrue(BoardUnitPositiveEvidenceAssembler.assemble(
            "frame-live", width, height, build, listOf(candidate),
            profile.copy(calibrationId = "other"), geometry
        ).evidence.isEmpty())
    }
}
