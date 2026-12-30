package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.*
import org.junit.Test

class BoardCellEmptyAppearanceCalibrationVerifierTest {
    private val width = 200
    private val height = 100
    private fun roi(i: Int): BoardCellPixelRoi {
        val x = i % 7; val y = i / 7
        return BoardCellPixelRoi(x / 7f + .01f, y / 6f + .01f,
            (x + 1) / 7f - .01f, (y + 1) / 6f - .01f)
    }
    private val rois = (0 until 37).map(::roi)
    private fun geometry(): BoardGridGeometryCalibration {
        val centers = rois.map { NormalizedPoint((it.left + it.right) / 2f, (it.top + it.bottom) / 2f) }
        return BoardGridGeometryCalibration("cal-1", "cn-s19-build", 2f, .08f, .08f,
            centers.take(28), centers.drop(28), true)
    }
    private fun sample(index: Int, pixels: IntArray = IntArray(width * height) { 0xff606060.toInt() }) =
        BoardCellEmptyFrameSample(
            "frame-$index", index.toString(16).padStart(64, '0'),
            index * 700L, width, height, "cn-s19-build", pixels
        )
    private fun create(
        samples: List<BoardCellEmptyFrameSample> = listOf(sample(1), sample(2), sample(3)),
        confirmed: Boolean = true,
        threshold: Float = .035f
    ) = BoardCellEmptyAppearanceProfile.fromStableExplicitlyLabeledEmptyFrames(
        samples, width, height, "cn-s19-build", geometry(), rois, confirmed,
        stabilityMeanDifference = threshold
    )

    @Test fun createsTrustedProfileFromThreeFreshStableFrames() {
        val profile = create()
        assertNotNull(profile)
        assertTrue(profile!!.isValid())
        assertEquals(37, profile.references.size)
        assertTrue(profile.references.all { it.rgbGridDescriptor.size == 48 })
    }

    @Test fun requiresExplicitOperatorConfirmation() {
        assertNull(create(confirmed = false))
    }

    @Test fun rejectsTooFewFramesOrDuplicateIds() {
        assertNull(create(samples = listOf(sample(1), sample(2))))
        assertNull(create(samples = listOf(sample(1), sample(1).copy(frameId = "different"), sample(3))))
    }

    @Test fun allowsIdenticalPixelsAcrossIndependentStableFrames() {
        val fingerprint = sample(1).frameFingerprint
        val repeatedContent = listOf(
            sample(1),
            sample(2).copy(frameFingerprint = fingerprint),
            sample(3).copy(frameFingerprint = fingerprint)
        )
        assertNotNull(create(samples = repeatedContent))
    }

    @Test fun rejectsInsufficientDurationAndOutOfOrderFrames() {
        assertNull(create(samples = listOf(sample(1), sample(2).copy(capturedAtElapsedRealtimeMs = 200L), sample(3).copy(capturedAtElapsedRealtimeMs = 400L))))
        assertNull(create(samples = listOf(sample(1), sample(2).copy(capturedAtElapsedRealtimeMs = 500L), sample(3).copy(capturedAtElapsedRealtimeMs = 400L))))
    }

    @Test fun rejectsNonPositiveElapsedRealtimeTimestamps() {
        assertNull(create(samples = listOf(
            sample(1).copy(capturedAtElapsedRealtimeMs = 0L),
            sample(2),
            sample(3)
        )))
        assertNull(create(samples = listOf(
            sample(1).copy(capturedAtElapsedRealtimeMs = -1L),
            sample(2),
            sample(3)
        )))
    }

    @Test fun rejectsDifferentBuildOrMalformedFrame() {
        assertNull(create(samples = listOf(sample(1), sample(2).copy(gameBuild = "other"), sample(3))))
        assertNull(create(samples = listOf(sample(1), sample(2).copy(argb = intArrayOf(1)), sample(3))))
    }

    @Test fun rejectsVisuallyUnstableCellAcrossCalibrationFrames() {
        val changed = IntArray(width * height) { 0xff606060.toInt() }
        for (y in 0 until 15) for (x in 0 until 25) changed[y * width + x] = 0xffd02020.toInt()
        assertNull(create(samples = listOf(sample(1), sample(2, changed), sample(3))))
    }

    @Test fun rejectsUntrustedGeometry() {
        assertNull(BoardCellEmptyAppearanceProfile.fromStableExplicitlyLabeledEmptyFrames(
            listOf(sample(1), sample(2), sample(3)), width, height, "cn-s19-build",
            geometry().copy(verifiedOnDevice = false), rois, true
        ))
    }
}
