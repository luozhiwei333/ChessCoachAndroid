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

    @Test fun segmentedBarCanReachCalibratedScanButCannotOverrideEmptyPixels() {
        val pixels = IntArray(width * height) { 0xffffeeee.toInt() }
        val rois = (geometry.boardCellCenters + geometry.benchSlotCenters).map {
            BoardCellPixelRoi(it.x - 0.012f, it.y - 0.018f, it.x + 0.012f, it.y + 0.018f)
        }
        val empty = requireNotNull(BoardCellEmptyAppearanceProfile.fromExplicitlyLabeledEmptyFrame(
            "empty", width, height, build, pixels, geometry, rois, true
        ))
        // Bar centered at (768,230), above board index 3 at (768,288).
        for (y in 225..234) for (x in 737..798) {
            val fill = y in 227..232 && x in 739..796 && x !in 767..768
            pixels[y * width + x] = if (fill) 0xff70d980.toInt() else 0xff626262.toInt()
        }
        val tracker = BoardUnitTemporalTracker()
        fun capture(id: String, time: Long) = tracker.observe(
            BoardUnitVision.detect(width, height, pixels), time, id, build, "session"
        )
        assertTrue(capture("first", 1000L).isEmpty())
        val stable = capture("second", 1200L)
        assertEquals(null, stable.single().candidate.starLevel)
        fun scan(id: String, candidates: List<BoardUnitTemporalTracker.StableCandidate>): BoardCellScanPipeline.Result {
            val evidence = BoardUnitPositiveEvidenceAssembler.assemble(
                id, width, height, build, candidates, profile, geometry
            ).evidence
            assertEquals(3, evidence.single().index)
            assertEquals(BoardScanRegion.BOARD, evidence.single().region)
            return BoardCellScanPipeline.scan(id, width, height, build, pixels, geometry, empty, evidence)
        }
        val conflict = scan("second", stable)
        assertTrue(!conflict.accepted)
        assertEquals(1, conflict.cells.count { it.state == BoardScanState.UNKNOWN })
        for (y in 271..305) for (x in 745..791) pixels[y * width + x] = 0xff502020.toInt()
        val confirmed = scan("third", capture("third", 1400L))
        assertTrue(confirmed.accepted)
        assertEquals(1, confirmed.cells.count { it.state == BoardScanState.OCCUPIED })
        assertEquals(36, confirmed.cells.count { it.state == BoardScanState.EMPTY })
    }

    @Test fun oneUnmappableLowerBarDoesNotInvalidateIndependentCalibratedEvidence() {
        val result = BoardUnitPositiveEvidenceAssembler.assemble(
            "frame-live", width, height, build,
            listOf(
                stableAt(NormalizedPoint(0.50f, 0.90f)),
                stableAt(NormalizedPoint(0.70f, 0.99f))
            ), profile.copy(boardOffsetY = 0.15f), geometry
        )
        assertEquals(1, result.evidence.size)
        assertEquals(BoardScanRegion.BENCH, result.evidence.single().region)
        assertEquals(4, result.evidence.single().index)
        assertEquals(1, result.rejectedCandidates)
    }
}
