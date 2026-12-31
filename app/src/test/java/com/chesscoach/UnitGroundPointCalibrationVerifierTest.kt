package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnitGroundPointCalibrationVerifierTest {
    private val build = "cn-s19-build"
    private val geometry = BoardGridGeometryCalibration(
        "grid-1", build, 1600f / 720f, 0.04f, 0.04f,
        (0 until 28).map { i ->
            NormalizedPoint((if (i / 7 % 2 == 0) 0.32f else 0.29f) + (i % 7) * 0.06f,
                listOf(0.465f, 0.588f, 0.710f, 0.832f)[i / 7])
        },
        (0 until 9).map { NormalizedPoint(0.10f + it * 0.10f, 0.92f) },
        true
    )

    private fun draft(): UnitGroundPointCalibrationDraft {
        val samples = mutableListOf<UnitGroundPointCalibrationSample>()
        repeat(3) { frame ->
            val time = 10_000L + frame * 700L
            repeat(3) { i ->
                val cell = frame * 3 + i
                val center = geometry.boardCellCenters[cell]
                samples += UnitGroundPointCalibrationSample(
                    "frame-$frame", "%064x".format(frame + 1), time, 1600, 720, build,
                    UnitGroundPointMapper.Region.BOARD, cell,
                    NormalizedPoint(center.x, center.y - 0.08f)
                )
            }
            repeat(2) { i ->
                val cell = frame * 2 + i
                val center = geometry.benchSlotCenters[cell]
                samples += UnitGroundPointCalibrationSample(
                    "frame-$frame", "%064x".format(frame + 1), time, 1600, 720, build,
                    UnitGroundPointMapper.Region.BENCH, cell,
                    NormalizedPoint(center.x, center.y - 0.04f)
                )
            }
        }
        return UnitGroundPointCalibrationDraft("grid-1", build, 1600f / 720f, samples)
    }

    @Test fun derivesSeparateBoardAndBenchOffsetsFromLabeledFrames() {
        val result = UnitGroundPointCalibrationVerifier.verify(draft(), geometry)
        assertTrue(result.reason, result.accepted)
        assertNotNull(result.profile)
        assertEquals(0.08f, result.profile!!.boardOffsetY, 0.0001f)
        assertEquals(0.04f, result.profile.benchOffsetY, 0.0001f)
    }

    @Test fun rejectsInsufficientFrameSpanAndMissingBenchLabels() {
        val short = draft().copy(samples = draft().samples.map {
            it.copy(capturedAtElapsedRealtimeMs = 10_000L + it.frameId.substringAfterLast("-").toLong() * 100L)
        })
        assertEquals("insufficient_frame_time_span",
            UnitGroundPointCalibrationVerifier.verify(short, geometry).reason)
        val noBench = draft().copy(samples = draft().samples.filter {
            it.region == UnitGroundPointMapper.Region.BOARD
        })
        assertFalse(UnitGroundPointCalibrationVerifier.verify(noBench, geometry).accepted)
    }

    @Test fun rejectsLargeResidualsAndWrongGeometryIdentity() {
        val noisy = draft().copy(samples = draft().samples.mapIndexed { index, sample ->
            if (index == 0) sample.copy(healthBarCenter = NormalizedPoint(0.10f, 0.10f)) else sample
        })
        assertEquals("ground_point_residual_too_large",
            UnitGroundPointCalibrationVerifier.verify(noisy, geometry).reason)
        assertEquals("geometry_not_trusted_for_frame",
            UnitGroundPointCalibrationVerifier.verify(draft(), geometry.copy(calibrationId = "other")).reason)
    }

    @Test fun rejectsFramesMissingBoardOrBenchCorrespondence() {
        val base = draft()
        val missingBenchInOneFrame = base.copy(samples = base.samples.filterNot {
            it.frameId == "frame-2" && it.region == UnitGroundPointMapper.Region.BENCH
        })
        assertEquals("incomplete_region_coverage_per_frame",
            UnitGroundPointCalibrationVerifier.verify(missingBenchInOneFrame, geometry).reason)
        val missingBoardInOneFrame = base.copy(samples = base.samples.filterNot {
            it.frameId == "frame-1" && it.region == UnitGroundPointMapper.Region.BOARD
        })
        assertEquals("incomplete_region_coverage_per_frame",
            UnitGroundPointCalibrationVerifier.verify(missingBoardInOneFrame, geometry).reason)
    }

    @Test fun derivesIndependentAxisTolerancesAndRejectsLooseCalibration() {
        val base = draft()
        val offsetX = base.copy(samples = base.samples.mapIndexed { index, sample ->
            if (index == 0) sample.copy(
                healthBarCenter = NormalizedPoint(
                    sample.healthBarCenter.x - 0.015f,
                    sample.healthBarCenter.y
                )
            ) else sample
        })
        val result = UnitGroundPointCalibrationVerifier.verify(offsetX, geometry)
        assertTrue(result.reason, result.accepted)
        assertEquals(0.02f, result.profile!!.toleranceX, 0.0001f)
        assertEquals(0.01f, result.profile.toleranceY, 0.0001f)

        val tooLoose = base.copy(samples = base.samples.mapIndexed { index, sample ->
            if (index == 0) sample.copy(
                healthBarCenter = NormalizedPoint(
                    sample.healthBarCenter.x - 0.045f,
                    sample.healthBarCenter.y
                )
            ) else sample
        })
        assertEquals("ground_point_residual_too_large",
            UnitGroundPointCalibrationVerifier.verify(tooLoose, geometry).reason)
    }

    @Test fun rejectsDuplicateCellLabelsWithinOneFrame() {
        val base = draft()
        val duplicated = base.copy(samples = base.samples + base.samples.first())
        assertEquals("duplicate_frame_cell_label",
            UnitGroundPointCalibrationVerifier.verify(duplicated, geometry).reason)
    }
}
