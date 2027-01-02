package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardGridGeometryVerifierTest {
    private fun calibration(verified: Boolean = false): BoardGridGeometryCalibration {
        val board = (0 until 28).map { index ->
            val row = index / 7
            val column = index % 7
            val x = (if (row % 2 == 0) 0.32f else 0.29f) + column * 0.06f
            val y = listOf(0.465f, 0.588f, 0.710f, 0.832f)[row]
            NormalizedPoint(x, y)
        }
        val bench = (0 until 9).map { index ->
            NormalizedPoint(0.10f + index * 0.10f, 0.92f)
        }
        return BoardGridGeometryCalibration(
            calibrationId = "geometry-draft-001",
            gameBuild = "jcc-cn-s19-test-build",
            frameAspectRatio = 1600f / 720f,
            detectionToleranceX = 0.025f,
            detectionToleranceY = 0.025f,
            boardCellCenters = board,
            benchSlotCenters = bench,
            verifiedOnDevice = verified
        )
    }

    private fun sample(
        id: String,
        gridVisible: Boolean = true,
        board: List<NormalizedPoint> = calibration().boardCellCenters,
        bench: List<NormalizedPoint> = calibration().benchSlotCenters
    ) = BoardGridGeometryVerifier.FrameSample(
        frameId = id,
        frameFingerprint = id.hashCode().toUInt().toString(16).padStart(64, '0'),
        capturedAtElapsedRealtimeMs = 1_000L + (id.removePrefix("f").toLongOrNull() ?: 1L) * 700L,
        width = 1600,
        height = 720,
        gameBuild = "jcc-cn-s19-test-build",
        gridOverlayVisible = gridVisible,
        detectedBoardCellCenters = board.map { NormalizedPoint(it.x + 0.001f, it.y + 0.001f) },
        detectedBenchSlotCenters = bench.map { NormalizedPoint(it.x + 0.001f, it.y + 0.001f) }
    )

    @Test fun verifiedGeometryDefensivelyFreezesInputAndExposedCoordinates() {
        val board = calibration().boardCellCenters.toMutableList()
        val bench = calibration().benchSlotCenters.toMutableList()
        val frozen = BoardGridGeometryCalibration(
            calibrationId = "immutable-geometry",
            gameBuild = "jcc-cn-s19-test-build",
            frameAspectRatio = 1600f / 720f,
            detectionToleranceX = 0.025f,
            detectionToleranceY = 0.025f,
            boardCellCenters = board,
            benchSlotCenters = bench,
            verifiedOnDevice = true
        )
        val original = frozen.boardCellCenters.first()
        board[0] = NormalizedPoint(0.99f, 0.99f)
        bench.clear()
        assertEquals(original, frozen.boardCellCenters.first())
        assertEquals(9, frozen.benchSlotCenters.size)
        assertTrue(runCatching {
            (frozen.boardCellCenters as MutableList<NormalizedPoint>)[0] = NormalizedPoint(0.99f, 0.99f)
        }.isFailure)
        assertTrue(runCatching {
            (frozen.benchSlotCenters as MutableList<NormalizedPoint>).clear()
        }.isFailure)
        assertTrue(frozen.isValidFor(1600, 720, "jcc-cn-s19-test-build"))
    }

    @Test fun verifiesStaticGeometryWithoutRequiringOccupiedUnits() {
        val result = BoardGridGeometryVerifier.verify(
            calibration(), listOf(sample("f1"), sample("f2"), sample("f3"))
        )
        assertTrue(result.accepted)
        assertTrue(result.verifiedCalibration!!.verifiedOnDevice)
        assertEquals("verified_geometry", result.reason)
    }

    @Test fun rejectsPartialGeometryAndFramesWithoutPlacementOverlay() {
        val profile = calibration()
        assertEquals("invalid_draft_geometry", BoardGridGeometryVerifier.verify(
            profile.copy(boardCellCenters = profile.boardCellCenters.dropLast(1)),
            listOf(sample("f1"), sample("f2"), sample("f3"))
        ).reason)
        assertEquals("frame_metadata_or_geometry_mismatch", BoardGridGeometryVerifier.verify(
            profile, listOf(sample("f1", gridVisible = false), sample("f2"), sample("f3"))
        ).reason)
    }

    @Test fun requiresPositiveMonotonicTimestampsAndMinimumStableDuration() {
        assertEquals("invalid_frame_timestamp", BoardGridGeometryVerifier.verify(
            calibration(), listOf(
                sample("f1"),
                sample("f2").copy(capturedAtElapsedRealtimeMs = 0L),
                sample("f3")
            )
        ).reason)
        assertEquals("non_monotonic_frame_timestamps", BoardGridGeometryVerifier.verify(
            calibration(), listOf(
                sample("f1"),
                sample("f2").copy(capturedAtElapsedRealtimeMs = 1_500L),
                sample("f3")
            )
        ).reason)
        assertEquals("insufficient_frame_time_span", BoardGridGeometryVerifier.verify(
            calibration(), listOf(sample("f1"), sample("f2"), sample("f3")),
            minimumStableDurationMs = 1_500L
        ).reason)
        assertEquals("invalid_stability_duration", BoardGridGeometryVerifier.verify(
            calibration(), listOf(sample("f1"), sample("f2"), sample("f3")),
            minimumStableDurationMs = 100L
        ).reason)
    }

    @Test fun allowsIdenticalPixelsAcrossIndependentStableCaptureFrames() {
        val repeated = sample("f2").copy(frameFingerprint = sample("f1").frameFingerprint)
        val result = BoardGridGeometryVerifier.verify(
            calibration(), listOf(sample("f1"), repeated, sample("f3"))
        )
        assertTrue(result.accepted)
    }

    @Test fun rejectsDuplicateFrameIdsAndUnstableLandmarks() {
        assertEquals("duplicate_frame_id", BoardGridGeometryVerifier.verify(
            calibration(), listOf(sample("f1"), sample("f1"), sample("f3"))
        ).reason)
        val shifted = sample("f2").copy(
            detectedBoardCellCenters = sample("f2").detectedBoardCellCenters.mapIndexed { i, p ->
                if (i == 0) NormalizedPoint(p.x + 0.08f, p.y) else p
            }
        )
        assertFalse(BoardGridGeometryVerifier.verify(
            calibration(), listOf(sample("f1"), shifted, sample("f3"))
        ).accepted)
    }

    @Test fun rejectsCellIndexReorderingEvenWhenTheAnchorSetIsUnchanged() {
        val reordered = sample("f2").copy(
            detectedBoardCellCenters = sample("f2").detectedBoardCellCenters.toMutableList().apply {
                val first = this[0]
                this[0] = this[1]
                this[1] = first
            }
        )
        assertEquals("geometry_not_stable_across_frames", BoardGridGeometryVerifier.verify(
            calibration(), listOf(sample("f1"), reordered, sample("f3"))
        ).reason)
    }

    @Test fun rejectsWrongBuildAspectAndAlreadyVerifiedDraft() {
        val wrongBuild = sample("f2").copy(gameBuild = "other")
        assertFalse(BoardGridGeometryVerifier.verify(
            calibration(), listOf(sample("f1"), wrongBuild, sample("f3"))
        ).accepted)
        val wrongAspect = sample("f2").copy(width = 1000, height = 1000)
        assertFalse(BoardGridGeometryVerifier.verify(
            calibration(), listOf(sample("f1"), wrongAspect, sample("f3"))
        ).accepted)
        assertEquals("draft_already_verified", BoardGridGeometryVerifier.verify(
            calibration(true), listOf(sample("f1"), sample("f2"), sample("f3"))
        ).reason)
    }

    @Test fun preservesDataClassValueSemanticsAndDestructuring() {
        val original = calibration(verified = true)
        val equal = calibration(verified = true)
        assertEquals(original, equal)
        assertEquals(original.hashCode(), equal.hashCode())
        val (id, build, ratio, toleranceX, toleranceY, board, bench, verified) = original
        assertEquals(original.calibrationId, id)
        assertEquals(original.gameBuild, build)
        assertEquals(original.frameAspectRatio, ratio)
        assertEquals(original.detectionToleranceX, toleranceX)
        assertEquals(original.detectionToleranceY, toleranceY)
        assertEquals(original.boardCellCenters, board)
        assertEquals(original.benchSlotCenters, bench)
        assertTrue(verified)
        assertEquals(original, original.copy())
        assertFalse(original == original.copy(verifiedOnDevice = false))
    }

    @Test fun overlappingToleranceMustNotAcceptNeighborIndexSwap() {
        val draft = calibration().copy(detectionToleranceX = 0.12f, detectionToleranceY = 0.12f)
        val original = sample("f2")
        val swapped = original.copy(
            detectedBoardCellCenters = original.detectedBoardCellCenters.toMutableList().apply {
                val first = this[0]
                this[0] = this[1]
                this[1] = first
            })
        assertTrue(BoardGridGeometryVerifier.verify(
            draft, listOf(sample("f1"), original, sample("f3"))
        ).accepted)
        assertEquals("ambiguous_or_misindexed_geometry", BoardGridGeometryVerifier.verify(
            draft, listOf(sample("f1"), swapped, sample("f3"))
        ).reason)
    }

    @Test fun equallyCloseLandmarkCannotVerifyEitherCell() {
        val draft=calibration().copy(detectionToleranceX=0.04f,detectionToleranceY=0.04f)
        val a=draft.boardCellCenters[0]
        val b=draft.boardCellCenters[1]
        val original=sample("f2")
        val ambiguous=original.copy(
            detectedBoardCellCenters=original.detectedBoardCellCenters.toMutableList().apply {
                this[0]=NormalizedPoint((a.x+b.x)*0.5f,a.y)
            })
        assertEquals("ambiguous_or_misindexed_geometry", BoardGridGeometryVerifier.verify(
            draft,listOf(sample("f1"),ambiguous,sample("f3"))
        ).reason)
    }
}
