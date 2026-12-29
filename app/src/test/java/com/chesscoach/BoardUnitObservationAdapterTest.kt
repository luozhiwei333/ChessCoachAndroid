package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardUnitObservationAdapterTest {
    private fun calibration(verified: Boolean = true): BoardLayoutCalibration {
        val board = (0 until 28).map { index ->
            val column = index % 7
            val row = index / 7
            val detection = if (index == 0) {
                NormalizedPoint(0.30f, 0.42f)
            } else {
                NormalizedPoint(0.10f + column * 0.10f + (if (index == 11) 0.03f else 0f), 0.35f + row * 0.07f)
            }
            val target = if (index == 0) {
                NormalizedPoint(0.30f, 0.62f)
            } else {
                NormalizedPoint(0.10f + column * 0.10f, 0.60f + row * 0.03f)
            }
            BoardLayoutCalibration.BoardAnchor(detection, target)
        }
        val bench = (0 until 9).map { index ->
            val x = 0.70f + (index - 2) * 0.04f
            BoardLayoutCalibration.BenchAnchor(
                if (index == 2) NormalizedPoint(0.70f, 0.82f) else NormalizedPoint(x, 0.82f),
                index
            )
        }
        return BoardLayoutCalibration(
            calibrationId = "device-layout-v1",
            gameBuild = "jcc-cn-s19-test-build",
            frameAspectRatio = 1280f / 576f,
            detectionToleranceX = 0.06f,
            detectionToleranceY = 0.05f,
            boardAnchors = board,
            benchAnchors = bench,
            verifiedOnDevice = verified
        )
    }

    private fun recognition(
        id: String,
        left: Float,
        top: Float,
        reliable: Boolean = true,
        score: Float = 0.97f
    ): BoardVisionAnalyzer.UnitRecognition {
        val geometry = BoardUnitVision.UnitCandidate(
            left, top, left + 0.04f, top + 0.02f, null,
            BoardUnitVision.Area.UNKNOWN, 0.82f
        )
        val candidate = ChampionPortraitMatcher.Candidate(id, id, null, score)
        val result = ChampionPortraitMatcher.Result(
            listOf(candidate), reliable, if (reliable) null else "ambiguous"
        )
        return BoardVisionAnalyzer.UnitRecognition(geometry, result, emptyList())
    }

    @Test fun mapsOnlyReliableIdentityToCalibratedBoardOrBenchSlot() {
        val result = BoardUnitObservationAdapter.convert(
            listOf(
                recognition("jcc_s19_unit_a", 0.28f, 0.41f),
                recognition("jcc_s19_unit_b", 0.68f, 0.81f)
            ),
            1280, 576, "frame-1", "jcc-cn-s19-test-build", calibration()
        )
        assertEquals(2, result.size)
        val board = result.single { it.boardPosition != null }
        assertEquals(NormalizedPoint(0.30f, 0.62f), board.boardPosition)
        assertEquals("jcc_s19_unit_a", board.championId?.value)
        assertEquals("frame-1", board.championId?.frameId)
        assertNull(board.starLevel)
        val bench = result.single { it.benchIndex != null }
        assertEquals(2, bench.benchIndex)
        assertNull(bench.boardPosition)
    }

    @Test fun rejectsUnverifiedWrongBuildAndWrongAspectCalibration() {
        val item = recognition("jcc_s19_unit_a", 0.28f, 0.41f)
        assertTrue(BoardUnitObservationAdapter.convert(
            listOf(item), 1280, 576, "frame-1", "jcc-cn-s19-test-build", calibration(false)
        ).isEmpty())
        assertTrue(BoardUnitObservationAdapter.convert(
            listOf(item), 1280, 576, "frame-1", "other-build", calibration()
        ).isEmpty())
        assertTrue(BoardUnitObservationAdapter.convert(
            listOf(item), 1000, 1000, "frame-1", "jcc-cn-s19-test-build", calibration()
        ).isEmpty())
    }

    @Test fun rejectsUnreliableIdentityAndUnmappedCandidate() {
        val result = BoardUnitObservationAdapter.convert(
            listOf(
                recognition("unknown", 0.28f, 0.41f, reliable = false),
                recognition("off-grid", 0.48f, 0.41f)
            ),
            1280, 576, "frame-1", "jcc-cn-s19-test-build", calibration()
        )
        assertTrue(result.isEmpty())
    }

    @Test fun rejectsCandidateInsideOverlappingCalibrationToleranceWindows() {
        val base = calibration()
        val ambiguousCalibration = base.copy(
            boardAnchors = base.boardAnchors.mapIndexed { index, anchor ->
                if (index == 1) anchor.copy(detectionCenter = NormalizedPoint(0.32f, 0.42f))
                else anchor
            }
        )
        val result = BoardUnitObservationAdapter.convert(
            listOf(recognition("ambiguous", 0.30f, 0.41f)),
            1280, 576, "frame-1", "jcc-cn-s19-test-build", ambiguousCalibration
        )
        assertTrue(result.isEmpty())
    }

    @Test fun rejectsTwoCandidatesClaimingSameCell() {
        val result = BoardUnitObservationAdapter.convert(
            listOf(
                recognition("unit-a", 0.28f, 0.41f),
                recognition("unit-b", 0.29f, 0.415f)
            ),
            1280, 576, "frame-1", "jcc-cn-s19-test-build", calibration()
        )
        assertTrue(result.isEmpty())
    }
}
