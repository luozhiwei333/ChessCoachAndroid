package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardCellPixelClassifierTest {
    private val width = 200
    private val height = 100
    private fun roiFor(index: Int): BoardCellPixelRoi {
        val column = index % 7
        val row = index / 7
        val cellWidth = 1f / 7f
        val cellHeight = 1f / 6f
        return BoardCellPixelRoi(
            column * cellWidth + 0.01f,
            row * cellHeight + 0.01f,
            (column + 1) * cellWidth - 0.01f,
            (row + 1) * cellHeight - 0.01f
        )
    }

    private val roi = roiFor(0)

    private fun emptyFrame(): IntArray = IntArray(width * height) { 0xff606060.toInt() }

    private fun geometry(
        gameBuild: String = "cn-s19-build",
        verified: Boolean = true
    ): BoardGridGeometryCalibration {
        val centers = (0 until 37).map { index ->
            val roi = roiFor(index)
            com.chesscoach.automation.agent.NormalizedPoint(
                (roi.left + roi.right) / 2f,
                (roi.top + roi.bottom) / 2f
            )
        }
        return BoardGridGeometryCalibration(
            calibrationId = "device-cal-1",
            gameBuild = gameBuild,
            frameAspectRatio = width.toFloat() / height,
            detectionToleranceX = 0.08f,
            detectionToleranceY = 0.08f,
            boardCellCenters = centers.take(28),
            benchSlotCenters = centers.drop(28),
            verifiedOnDevice = verified
        )
    }

    private fun profile(
        frame: IntArray = emptyFrame(),
        verified: Boolean = true,
        gameBuild: String = "cn-s19-build",
        cellRois: List<BoardCellPixelRoi> = (0 until 37).map(::roiFor),
        confirmedEmpty: Boolean = true
    ): BoardCellEmptyAppearanceProfile? =
        BoardCellEmptyAppearanceProfile.fromExplicitlyLabeledEmptyFrame(
            frameId = "calibration-frame-1",
            width = width,
            height = height,
            gameBuild = gameBuild,
            argb = frame,
            geometry = geometry(gameBuild, verified),
            cellRois = cellRois,
            operatorConfirmedAllCellsEmpty = confirmedEmpty
        )

    private fun classify(
        frame: IntArray = emptyFrame(),
        profile: BoardCellEmptyAppearanceProfile? = profile(),
        positives: List<BoardCellPositiveEvidence> = emptyList(),
        occlusions: List<BoardCellOcclusionEvidence> = emptyList()
    ) = BoardCellPixelClassifier.classify(
        frameId = "frame-1",
        width = width,
        height = height,
        gameBuild = "cn-s19-build",
        argb = frame,
        profile = profile,
        positiveEvidence = positives,
        occlusionEvidence = occlusions
    )

    @Test fun descriptorProducesBoundedFourByFourRgbGrid() {
        val descriptor = BoardCellPixelClassifier.describePatch(width, height, emptyFrame(), roi)!!
        assertEquals(48, descriptor.size)
        assertTrue(descriptor.all { it in 0f..1f })
    }

    @Test fun trustedMatchingEmptyReferenceClassifiesEmpty() {
        val result = classify()
        assertTrue(result.accepted)
        assertEquals(37, result.assessments.size)
        assertTrue(result.assessments.all { it.state == BoardScanState.EMPTY })
        assertTrue(result.assessments.all { it.confidence >= 0.90f })
    }

    private fun localChange(cell: Int, tile: Int): IntArray {
        val bounds = roiFor(cell)
        val x = (bounds.left * width).toInt()
        val y = (bounds.top * height).toInt()
        val w = kotlin.math.ceil(bounds.right * width).toInt() - x
        val h = kotlin.math.ceil(bounds.bottom * height).toInt() - y
        val tx = tile % 4
        val ty = tile / 4
        val pixels = emptyFrame()
        for (row in y + ty * h / 4 until y + (ty + 1) * h / 4) {
            for (col in x + tx * w / 4 until x + (tx + 1) * w / 4) {
                pixels[row * width + col] = 0xff808080.toInt()
            }
        }
        return pixels
    }

    @Test fun localizedChangeVetoesOnlyTheAffectedEmptyCell() {
        val trusted = requireNotNull(profile())
        for (cell in listOf(0, 27, 28, 36)) for (tile in 0 until 16) {
            val pixels = localChange(cell, tile)
            val patch = BoardCellPixelClassifier.describePatch(width, height, pixels, roiFor(cell))!!
            val distance = patch.map { kotlin.math.abs(it - 96f / 255f) }.average()
            assertTrue(1.0 - distance / 0.10 >= 0.90)
            val result = classify(pixels, trusted)
            assertTrue(result.accepted)
            assertEquals(BoardScanState.UNKNOWN, result.assessments[cell].state)
            assertEquals(0f, result.assessments[cell].confidence, 0f)
            assertEquals(36, result.assessments.count { it.state == BoardScanState.EMPTY })
        }
    }

    @Test fun localVetoDoesNotTurnContradictoryEvidenceIntoOccupancy() {
        val evidence = BoardCellPositiveEvidence(
            BoardScanRegion.BENCH, 8, "frame-1", "device-cal-1", 0.99f
        )
        val result = classify(localChange(36, 15), positives = listOf(evidence))
        assertEquals(BoardScanState.UNKNOWN, result.assessments.last().state)
        assertEquals(0f, result.assessments.last().confidence, 0f)
    }

    @Test fun changeAcrossTileCornersIsNotDilutedAtDifferentCaptureSizes() {
        for (w in listOf(640, 1280, 2560)) {
            val h = w * 9 / 20
            val pixels = IntArray(w * h) { 0xff606060.toInt() }
            val bounds = BoardCellPixelRoi(0.25f, 0.25f, 0.375f, 0.5f)
            val baseline = BoardCellPixelClassifier.describePatch(w, h, pixels, bounds)!!
            val tileW = w / 32
            val tileH = h / 16
            for (gy in 1..3) for (gx in 1..3) {
                val left = w / 4 + gx * tileW - tileW / 2
                val top = h / 4 + gy * tileH - tileH / 2
                fun paint(color: Int) {
                    for (y in top until top + tileH) {
                        pixels.fill(color, y * w + left, y * w + left + tileW)
                    }
                }
                paint(0xff808080.toInt())
                val patch = BoardCellPixelClassifier.describePatch(w, h, pixels, bounds)!!
                assertTrue(patch.indices.all { kotlin.math.abs(patch[it] - baseline[it]) < 0.10f })
                assertFalse(BoardCellPixelClassifier.tilesWithinLimit(patch, baseline, 0.10f))
                paint(0xff606060.toInt())
            }
        }
    }

    @Test fun uniformChangeIsCountedOnceAndScatteredNoiseIsNotGrouped() {
        val base = List(48) { 0f }
        val drift = List(48) { 0.03f }
        assertTrue(BoardCellPixelClassifier.tilesWithinLimit(drift, base, 0.035f))
        val corners = List(48) { if (it / 3 in listOf(0, 3, 12, 15)) 0.032f else 0f }
        assertTrue(BoardCellPixelClassifier.tilesWithinLimit(corners, base, 0.10f))
    }

    @Test fun minorUniformDriftRemainsEmpty() {
        val result = classify(IntArray(width * height) { 0xff616161.toInt() })
        assertEquals(37, result.assessments.count { it.state == BoardScanState.EMPTY })
    }

    private fun stableGray(vararg levels: Int): BoardCellEmptyAppearanceProfile? {
        val samples = levels.mapIndexed { i, gray ->
            val pixels = IntArray(width * height) { 0xff000000.toInt() or (gray * 0x010101) }
            BoardCellEmptyFrameSample("stable-$i", "b".repeat(64), 100L + i * 700L,
                width, height, "cn-s19-build", pixels)
        }
        return BoardCellEmptyAppearanceProfile.fromStableExplicitlyLabeledEmptyFrames(
            samples, width, height, "cn-s19-build", geometry(), (0 until 37).map(::roiFor), true
        )
    }

    @Test fun dimTransientCanUseMedianOnlyAfterPassingOriginalStabilityChecks() {
        for (levels in listOf(intArrayOf(104, 96, 96), intArrayOf(96, 104, 96), intArrayOf(96, 96, 104))) {
            val trusted = requireNotNull(stableGray(*levels))
            assertTrue(classify(profile = trusted).assessments.all {
                it.state == BoardScanState.EMPTY && it.confidence == 1f
            })
        }
        assertTrue(stableGray(96, 96, 120) == null) // Mean-based stability fails.
        assertTrue(stableGray(96, 96, 106) == null) // Median-based stability fails.
    }

    @Test fun supportedMeanIsPreservedEvenWhenMedianDiffers() {
        val trusted = requireNotNull(stableGray(96, 96, 99))
        assertEquals(97f / 255f, trusted.references.first().rgbGridDescriptor.first(), 0.00001f)
    }

    @Test fun unsupportedReferencesAndEvenSplitsAreRejected() {
        assertTrue(stableGray(90, 96, 102) == null)
        assertTrue(stableGray(96, 96, 104, 104) == null)
    }

    @Test fun transientTileChangeCannotPolluteStableCalibration() {
        fun calibrate(middle: IntArray) =
            BoardCellEmptyAppearanceProfile.fromStableExplicitlyLabeledEmptyFrames(
                listOf(emptyFrame(), middle, emptyFrame()).mapIndexed { i, pixels ->
                    BoardCellEmptyFrameSample("frame-$i", "a".repeat(64), 100L + i * 700L,
                        width, height, "cn-s19-build", pixels)
                },
                width, height, "cn-s19-build", geometry(), (0 until 37).map(::roiFor), true
            )
        assertTrue(calibrate(emptyFrame()) != null)
        assertTrue(calibrate(localChange(28, 5)) == null)
    }

    @Test fun changedAppearanceWithoutPositiveUnitEvidenceStaysUnknown() {
        val pixels = emptyFrame()
        val left = (roi.left * width).toInt()
        val top = (roi.top * height).toInt()
        val right = (roi.right * width).toInt()
        val bottom = (roi.bottom * height).toInt()
        for (y in top until bottom) for (x in left until right) {
            pixels[y * width + x] = 0xffd02020.toInt()
        }
        val result = classify(frame = pixels)
        assertEquals(BoardScanState.UNKNOWN, result.assessments.first().state)
    }

    @Test fun uniqueSameFrameMappedUnitEvidenceCanClassifyOccupied() {
        val pixels = emptyFrame()
        val left = (roi.left * width).toInt()
        val top = (roi.top * height).toInt()
        val right = (roi.right * width).toInt()
        val bottom = (roi.bottom * height).toInt()
        for (y in top until bottom) for (x in left until right) {
            pixels[y * width + x] = 0xffd02020.toInt()
        }
        val evidence = BoardCellPositiveEvidence(
            BoardScanRegion.BOARD, 0, "frame-1", "device-cal-1", 0.97f
        )
        val result = classify(frame = pixels, positives = listOf(evidence))
        assertEquals(BoardScanState.OCCUPIED, result.assessments.first().state)
    }

    @Test fun detectorRangePositiveConfidenceCanBeUsedWithoutWeakeningEmptyThreshold() {
        val pixels = emptyFrame()
        val left = (roi.left * width).toInt()
        val top = (roi.top * height).toInt()
        val right = (roi.right * width).toInt()
        val bottom = (roi.bottom * height).toInt()
        for (y in top until bottom) for (x in left until right) {
            pixels[y * width + x] = 0xffd02020.toInt()
        }
        val evidence = BoardCellPositiveEvidence(
            BoardScanRegion.BOARD, 0, "frame-1", "device-cal-1", 0.70f
        )
        val result = classify(frame = pixels, positives = listOf(evidence))
        assertEquals(BoardScanState.OCCUPIED, result.assessments.first().state)
        val tooWeak = evidence.copy(confidence = 0.64f)
        assertEquals(BoardScanState.UNKNOWN,
            classify(frame = pixels, positives = listOf(tooWeak)).assessments.first().state)
    }

    @Test fun unsampleableCellCannotBecomeOccupiedFromPositiveEvidence() {
        val evidence = BoardCellPositiveEvidence(
            BoardScanRegion.BOARD, 0, "frame-1", "device-cal-1", 0.99f
        )
        val result = BoardCellPixelClassifier.classify(
            "frame-1", 4, 2, "cn-s19-build", IntArray(8), profile(),
            positiveEvidence = listOf(evidence)
        )
        assertTrue(result.accepted)
        assertEquals(BoardScanState.UNKNOWN, result.assessments.first().state)
        assertEquals(0f, result.assessments.first().confidence, 0f)
    }

    @Test fun duplicatePositiveEvidenceRemainsUnknown() {
        val evidence = BoardCellPositiveEvidence(
            BoardScanRegion.BOARD, 0, "frame-1", "device-cal-1", 0.99f
        )
        val result = classify(positives = listOf(evidence, evidence))
        assertEquals(BoardScanState.UNKNOWN, result.assessments.first().state)
    }

    @Test fun highConfidenceExplicitOcclusionIsNotEmpty() {
        val evidence = BoardCellOcclusionEvidence(BoardScanRegion.BOARD, 0, "frame-1", "device-cal-1", 0.96f)
        val result = classify(occlusions = listOf(evidence))
        assertEquals(BoardScanState.OCCLUDED, result.assessments.first().state)
    }

    @Test fun lowConfidenceOcclusionCannotFallThroughToEmpty() {
        val evidence = BoardCellOcclusionEvidence(
            BoardScanRegion.BOARD, 0, "frame-1", "device-cal-1", 0.40f
        )
        val result = classify(occlusions = listOf(evidence))
        assertEquals(BoardScanState.UNKNOWN, result.assessments.first().state)
        assertEquals(0f, result.assessments.first().confidence)
    }

    @Test fun conflictingUnitAndOcclusionEvidenceRemainsUnknown() {
        val unit = BoardCellPositiveEvidence(BoardScanRegion.BOARD, 0, "frame-1", "device-cal-1", 0.99f)
        val occlusion = BoardCellOcclusionEvidence(BoardScanRegion.BOARD, 0, "frame-1", "device-cal-1", 0.99f)
        val result = classify(positives = listOf(unit), occlusions = listOf(occlusion))
        assertEquals(BoardScanState.UNKNOWN, result.assessments.first().state)
    }

    @Test fun missingUnverifiedOrMismatchedProfileIsRejected() {
        assertFalse(classify(profile = null).accepted)
        assertFalse(classify(profile = profile(verified = false)).accepted)
        val wrongBuild = profile(gameBuild = "other-build")!!
        assertEquals("profile_frame_mismatch", classify(profile = wrongBuild).reason)
    }

    @Test fun duplicateOrOverlappingCellRoisCannotCreateProfile() {
        val duplicate = (0 until 37).map { roiFor(0) }
        assertEquals(null, profile(cellRois = duplicate))

        val overlapping = (0 until 37).map(::roiFor).toMutableList()
        overlapping[1] = overlapping[1].copy(left = 0.12f)
        assertEquals(null, profile(cellRois = overlapping))
    }

    @Test fun profileRequiresExplicitEmptyConfirmationAndVerifiedGeometry() {
        assertEquals(null, profile(confirmedEmpty = false))
        assertEquals(null, profile(verified = false))
    }

    @Test fun staleExternalEvidenceRejectsWholeFrame() {
        val staleUnit = BoardCellPositiveEvidence(
            BoardScanRegion.BOARD, 0, "older-frame", "device-cal-1", 0.99f
        )
        val staleOcclusion = BoardCellOcclusionEvidence(
            BoardScanRegion.BOARD, 0, "older-frame", "device-cal-1", 0.99f
        )
        assertEquals("stale_external_evidence", classify(positives = listOf(staleUnit)).reason)
        assertEquals("stale_external_evidence", classify(occlusions = listOf(staleOcclusion)).reason)
    }

    @Test fun mismatchedExternalCalibrationRejectsWholeFrame() {
        val unit = BoardCellPositiveEvidence(
            BoardScanRegion.BOARD, 0, "frame-1", "other-calibration", 0.99f
        )
        val occlusion = BoardCellOcclusionEvidence(
            BoardScanRegion.BOARD, 0, "frame-1", "other-calibration", 0.99f
        )
        assertEquals("external_evidence_calibration_mismatch", classify(positives = listOf(unit)).reason)
        assertEquals("external_evidence_calibration_mismatch", classify(occlusions = listOf(occlusion)).reason)
    }

    @Test fun frameDimensionMultiplicationCannotOverflowInt() {
        val result = BoardCellPixelClassifier.classify(
            frameId = "frame-1",
            width = Int.MAX_VALUE,
            height = 2,
            gameBuild = "cn-s19-build",
            argb = IntArray(0),
            profile = profile()
        )
        assertFalse(result.accepted)
        assertEquals("invalid_frame", result.reason)
    }

    @Test fun trustedProfileAndNestedDescriptorsCannotBeMutatedAfterCreation() {
        val trusted = profile()!!
        assertTrue(runCatching {
            (trusted.references as MutableList<BoardCellEmptyReference>).clear()
        }.isFailure)
        assertTrue(runCatching {
            (trusted.references.first().rgbGridDescriptor as MutableList<Float>)[0] = 0.99f
        }.isFailure)
        assertTrue(trusted.isValid())
        assertEquals(BoardScanState.EMPTY, classify(profile = trusted).assessments.first().state)
    }

    @Test fun invalidFrameAndConfidenceThresholdAreRejected() {
        val badFrame = BoardCellPixelClassifier.classify(
            " ", width, height, "cn-s19-build", emptyFrame(), profile()!!
        )
        assertFalse(badFrame.accepted)
        val badThreshold = BoardCellPixelClassifier.classify(
            "frame-1", width, height, "cn-s19-build", emptyFrame(), profile()!!,
            minimumConfidence = Float.NaN
        )
        assertEquals("invalid_confidence_threshold", badThreshold.reason)
    }
    @Test fun normalizedCellDescriptorsRemainComparableAcrossPreviewAndRuntimeResolutions() {
        fun gradient(w: Int, h: Int): IntArray = IntArray(w * h) { index ->
            val x = index % w
            val y = index / w
            val red = (24 + 190f * x / (w - 1)).toInt().coerceIn(0, 255)
            val green = (32 + 170f * y / (h - 1)).toInt().coerceIn(0, 255)
            val blue = (40 + 90f * (x + y) / (w + h - 2)).toInt().coerceIn(0, 255)
            (0xff shl 24) or (red shl 16) or (green shl 8) or blue
        }
        fun nearestNeighbor(source: IntArray, sw: Int, sh: Int, dw: Int, dh: Int): IntArray =
            IntArray(dw * dh) { index ->
                val x = index % dw
                val y = index / dw
                source[(y * sh / dh) * sw + (x * sw / dw)]
            }

        val source = gradient(800, 400)
        val preview = nearestNeighbor(source, 800, 400, 320, 160)
        val sourceDescriptor = BoardCellPixelClassifier.describePatch(800, 400, source, roi)!!
        val previewDescriptor = BoardCellPixelClassifier.describePatch(320, 160, preview, roi)!!
        val meanAbsoluteDifference = sourceDescriptor.indices.sumOf { i ->
            kotlin.math.abs(sourceDescriptor[i] - previewDescriptor[i]).toDouble()
        } / sourceDescriptor.size
        assertTrue("resolution-normalized descriptor drift=$meanAbsoluteDifference", meanAbsoluteDifference <= 0.01)
    }

}
