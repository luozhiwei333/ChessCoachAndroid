package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnitGroundPointMapperTest {
    private val geometry = BoardGridGeometryCalibration(
        calibrationId = "device-cal-1",
        gameBuild = "jcc-build-test",
        frameAspectRatio = 1600f / 720f,
        detectionToleranceX = 0.02f,
        detectionToleranceY = 0.02f,
        boardCellCenters = (0 until 28).map { i ->
            val row = i / 7
            NormalizedPoint((if (row % 2 == 0) 0.30f else 0.27f) + (i % 7) * 0.06f,
                0.40f + row * 0.10f)
        },
        benchSlotCenters = (0 until 9).map { NormalizedPoint(0.10f + it * 0.10f, 0.92f) },
        verifiedOnDevice = true
    )
    private val profile = UnitGroundPointProfile(
        calibrationId = "device-cal-1",
        gameBuild = "jcc-build-test",
        frameAspectRatio = 1600f / 720f,
        boardOffsetY = 0.08f,
        benchOffsetY = 0.02f,
        toleranceX = 0.025f,
        toleranceY = 0.025f,
        verifiedOnDevice = true
    )

    @Test fun mapsHealthBarUsingSeparateGroundPointOffset() {
        val result = UnitGroundPointMapper.map(
            UnitGroundPointMapper.Candidate(NormalizedPoint(0.481f, 0.321f), 0.9f),
            1600, 720, "jcc-build-test", profile, geometry
        )
        assertEquals("matched", result.reason)
        assertEquals(UnitGroundPointMapper.Region.BOARD, result.match?.region)
        assertEquals(3, result.match?.index)
    }

    @Test fun refusesMissingUnverifiedOrMismatchedCalibration() {
        val candidate = UnitGroundPointMapper.Candidate(NormalizedPoint(0.48f, 0.32f), 0.9f)
        assertEquals("missing_calibration", UnitGroundPointMapper.map(
            candidate, 1600, 720, "jcc-build-test", null, geometry
        ).reason)
        assertEquals("calibration_not_valid_for_frame", UnitGroundPointMapper.map(
            candidate, 1600, 720, "jcc-build-test", profile.copy(verifiedOnDevice = false), geometry
        ).reason)
        assertEquals("calibration_not_valid_for_frame", UnitGroundPointMapper.map(
            candidate, 1600, 720, "other-build", profile, geometry
        ).reason)
    }

    @Test fun refusesLowConfidenceAndOutOfToleranceCandidates() {
        val low = UnitGroundPointMapper.map(
            UnitGroundPointMapper.Candidate(NormalizedPoint(0.48f, 0.32f), 0.4f),
            1600, 720, "jcc-build-test", profile, geometry
        )
        assertEquals("low_candidate_confidence", low.reason)
        val far = UnitGroundPointMapper.map(
            UnitGroundPointMapper.Candidate(NormalizedPoint(0.99f, 0.10f), 0.9f),
            1600, 720, "jcc-build-test", profile, geometry
        )
        assertEquals("no_cell_within_ground_point_tolerance", far.reason)
        assertNull(far.match)
    }

    @Test fun refusesInvalidCandidateAndCalibrationIdentityMismatch() {
        val invalid = UnitGroundPointMapper.map(
            UnitGroundPointMapper.Candidate(NormalizedPoint(0.2f, 0.2f), Float.NaN),
            1600, 720, "jcc-build-test", profile, geometry
        )
        assertEquals("invalid_candidate", invalid.reason)
        val mismatch = UnitGroundPointMapper.map(
            UnitGroundPointMapper.Candidate(NormalizedPoint(0.48f, 0.32f), 0.9f),
            1600, 720, "jcc-build-test", profile.copy(calibrationId = "other"), geometry
        )
        assertEquals("calibration_not_valid_for_frame", mismatch.reason)
    }

    @Test fun benchMappingSurvivesOutOfBoundsBoardProjection() {
        // Board offset produces 1.05, while the independent bench offset gives 0.92.
        val result = UnitGroundPointMapper.map(
            UnitGroundPointMapper.Candidate(NormalizedPoint(0.5f, 0.90f), 0.9f),
            1600, 720, "jcc-build-test", profile.copy(boardOffsetY = 0.15f), geometry
        )
        assertEquals("matched", result.reason)
        assertEquals(UnitGroundPointMapper.Region.BENCH, result.match?.region)
        assertEquals(4, result.match?.index)
    }

    @Test fun bothOutOfBoundsProjectionsProduceNoEvidenceInsteadOfThrowing() {
        val result = UnitGroundPointMapper.map(
            UnitGroundPointMapper.Candidate(NormalizedPoint(0.5f, 0.99f), 0.9f),
            1600, 720, "jcc-build-test", profile, geometry
        )
        assertEquals("no_cell_within_ground_point_tolerance", result.reason)
        assertNull(result.match)
    }
}
