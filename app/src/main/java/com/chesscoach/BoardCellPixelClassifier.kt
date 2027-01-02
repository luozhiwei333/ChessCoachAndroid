package com.chesscoach

import java.util.Collections
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Normalized rectangular pixel region used only by the calibrated cell appearance
 * classifier. This is a conservative crop, not the board-cell polygon itself.
 */
data class BoardCellPixelRoi(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun isValid(): Boolean =
        left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite() &&
            left >= 0f && top >= 0f && right <= 1f && bottom <= 1f &&
            right - left >= 0.005f && bottom - top >= 0.005f
}

/** Reject ambiguous/misindexed empty-cell crops even inside overlapping tolerances. */
private fun roiMatchesIndexedAnchor(
    roi: BoardCellPixelRoi, index: Int, geometry: BoardGridGeometryCalibration
): Boolean {
    val anchors = geometry.boardCellCenters + geometry.benchSlotCenters
    val anchor = anchors.getOrNull(index) ?: return false
    val cx = (roi.left + roi.right) / 2f
    val cy = (roi.top + roi.bottom) / 2f
    val tx = geometry.detectionToleranceX
    val ty = geometry.detectionToleranceY
    fun eligible(point: com.chesscoach.automation.agent.NormalizedPoint) =
        kotlin.math.abs(cx - point.x) <= tx && kotlin.math.abs(cy - point.y) <= ty
    fun score(point: com.chesscoach.automation.agent.NormalizedPoint) =
        kotlin.math.abs(cx - point.x) / tx + kotlin.math.abs(cy - point.y) / ty
    if (!roi.isValid() || !eligible(anchor)) return false
    val intended = score(anchor)
    return anchors.indices.none { other ->
        other != index && eligible(anchors[other]) && score(anchors[other]) <= intended + 0.000001f
    }
}

/** Per-cell known-empty appearance sampled from an explicitly labeled calibration frame. */
data class BoardCellEmptyReference(
    val region: BoardScanRegion,
    val index: Int,
    val roi: BoardCellPixelRoi,
    val rgbGridDescriptor: List<Float>,
    val maximumMeanDifference: Float
) {
    fun isValid(): Boolean =
        index >= 0 &&
            when (region) {
                BoardScanRegion.BOARD -> index < 28
                BoardScanRegion.BENCH -> index < 9
            } &&
            roi.isValid() &&
            rgbGridDescriptor.size == BoardCellPixelClassifier.DESCRIPTOR_SIZE &&
            rgbGridDescriptor.all { it.isFinite() && it in 0f..1f } &&
            maximumMeanDifference.isFinite() && maximumMeanDifference in 0.001f..0.25f
}

/** A single fresh frame used to establish stable, explicitly labeled empty-cell appearance. */
data class BoardCellEmptyFrameSample(
    val frameId: String,
    val frameFingerprint: String,
    val capturedAtElapsedRealtimeMs: Long,
    val width: Int,
    val height: Int,
    val gameBuild: String,
    val argb: IntArray
)

/**
 * A complete, explicitly trusted empty-board appearance profile. The profile is
 * intentionally not generated from unlabelled gameplay frames.
 */
class BoardCellEmptyAppearanceProfile private constructor(
    val calibrationId: String,
    val gameBuild: String,
    val frameAspectRatio: Float,
    val calibrationFrameId: String,
    val verifiedOnDevice: Boolean,
    references: List<BoardCellEmptyReference>
) {
    // Copy and wrap both collection levels: callers must not be able to mutate
    // trusted calibration evidence after the profile has passed validation.
    val references: List<BoardCellEmptyReference> = Collections.unmodifiableList(
        references.map { reference ->
            reference.copy(
                rgbGridDescriptor = Collections.unmodifiableList(reference.rgbGridDescriptor.toList())
            )
        }
    )

    fun isValid(): Boolean {
        if (!verifiedOnDevice || calibrationId.isBlank() || gameBuild.isBlank() ||
            calibrationFrameId.isBlank() || !frameAspectRatio.isFinite() || frameAspectRatio <= 1f ||
            references.size != 37 || references.any { !it.isValid() }
        ) return false
        val keys = references.map { it.region to it.index }
        val expected = buildSet {
            repeat(28) { add(BoardScanRegion.BOARD to it) }
            repeat(9) { add(BoardScanRegion.BENCH to it) }
        }
        if (keys.toSet() != expected || keys.distinct().size != 37) return false
        val rois = references.map { it.roi }
        if (rois.distinct().size != 37) return false
        for (leftIndex in rois.indices) {
            for (rightIndex in leftIndex + 1 until rois.size) {
                val left = rois[leftIndex]
                val right = rois[rightIndex]
                val overlaps = maxOf(left.left, right.left) < minOf(left.right, right.right) &&
                    maxOf(left.top, right.top) < minOf(left.bottom, right.bottom)
                if (overlaps) return false
            }
        }
        return true
    }

    /** Recheck semantic index binding when pairing a stored profile with geometry. */
    internal fun matchesGeometry(geometry: BoardGridGeometryCalibration): Boolean =
        references.all { reference ->
            val index = if (reference.region == BoardScanRegion.BOARD) reference.index else 28 + reference.index
            roiMatchesIndexedAnchor(reference.roi, index, geometry)
        }

    companion object {
        /**
         * Creates a trusted profile only from a frame explicitly confirmed empty by
         * the operator, with a verified device/build geometry and 37 non-overlapping
         * cell-specific ROIs. ROIs are ordered: board indices 0..27, then bench 0..8.
         */
        fun fromExplicitlyLabeledEmptyFrame(
            frameId: String,
            width: Int,
            height: Int,
            gameBuild: String,
            argb: IntArray,
            geometry: BoardGridGeometryCalibration?,
            cellRois: List<BoardCellPixelRoi>,
            operatorConfirmedAllCellsEmpty: Boolean,
            maximumMeanDifference: Float = 0.10f
        ): BoardCellEmptyAppearanceProfile? {
            if (!operatorConfirmedAllCellsEmpty || frameId.isBlank() ||
                width <= 0 || height <= 0 ||
                argb.size.toLong() != width.toLong() * height.toLong() ||
                gameBuild.isBlank() || !maximumMeanDifference.isFinite() ||
                maximumMeanDifference !in 0.001f..0.25f
            ) return null
            val trustedGeometry = geometry?.takeIf { it.isValidFor(width, height, gameBuild) }
                ?: return null
            if (cellRois.size != 37 || cellRois.any { !it.isValid() } ||
                cellRois.distinct().size != 37
            ) return null
            if (cellRois.indices.any { index ->
                    !roiMatchesIndexedAnchor(cellRois[index], index, trustedGeometry)
                }) return null

            val references = ArrayList<BoardCellEmptyReference>(37)
            for (index in 0 until 37) {
                val roi = cellRois[index]
                val descriptor = BoardCellPixelClassifier.describePatch(width, height, argb, roi)
                    ?: return null
                val region = if (index < 28) BoardScanRegion.BOARD else BoardScanRegion.BENCH
                val localIndex = if (index < 28) index else index - 28
                references += BoardCellEmptyReference(
                    region, localIndex, roi, descriptor, maximumMeanDifference
                )
            }
            return BoardCellEmptyAppearanceProfile(
                trustedGeometry.calibrationId, gameBuild, width.toFloat() / height,
                frameId, true, references
            ).takeIf { it.isValid() }
        }

        /**
         * Builds an empty-appearance profile only after an operator labels the board
         * empty and at least three independent, fresh frames remain visually stable.
         * Frame pixels are consumed synchronously and are not retained.
         */
        fun fromStableExplicitlyLabeledEmptyFrames(
            samples: List<BoardCellEmptyFrameSample>,
            width: Int,
            height: Int,
            gameBuild: String,
            geometry: BoardGridGeometryCalibration?,
            cellRois: List<BoardCellPixelRoi>,
            operatorConfirmedAllCellsEmpty: Boolean,
            minimumStableDurationMs: Long = 1_200L,
            stabilityMeanDifference: Float = 0.035f,
            maximumMeanDifference: Float = 0.10f
        ): BoardCellEmptyAppearanceProfile? {
            if (!operatorConfirmedAllCellsEmpty || samples.size !in 3..10 ||
                width <= 0 || height <= 0 || gameBuild.isBlank() ||
                minimumStableDurationMs !in 500L..10_000L ||
                !stabilityMeanDifference.isFinite() || stabilityMeanDifference !in 0.001f..0.15f ||
                !maximumMeanDifference.isFinite() || maximumMeanDifference !in 0.001f..0.25f ||
                cellRois.size != 37 || cellRois.any { !it.isValid() } ||
                cellRois.distinct().size != 37
            ) return null
            val trustedGeometry = geometry?.takeIf { it.isValidFor(width, height, gameBuild) }
                ?: return null
            val first = samples.first()
            val last = samples.last()
            if (samples.any { sample ->
                    sample.frameId.isBlank() ||
                        !sample.frameFingerprint.matches(Regex("^[a-fA-F0-9]{64}$")) ||
                        sample.capturedAtElapsedRealtimeMs <= 0L ||
                        sample.width != width || sample.height != height ||
                        sample.gameBuild != gameBuild ||
                        sample.argb.size.toLong() != width.toLong() * height.toLong()
                } || samples.map { it.frameId }.distinct().size != samples.size ||
                // Identical pixel content is normal for separate stable captures.
                samples.zipWithNext().any { (a, b) ->
                    b.capturedAtElapsedRealtimeMs <= a.capturedAtElapsedRealtimeMs
                } ||
                last.capturedAtElapsedRealtimeMs - first.capturedAtElapsedRealtimeMs < minimumStableDurationMs
            ) return null

            if (cellRois.indices.any { index ->
                    !roiMatchesIndexedAnchor(cellRois[index], index, trustedGeometry)
                }) return null

            val references = ArrayList<BoardCellEmptyReference>(37)
            for (index in 0 until 37) {
                val roi = cellRois[index]
                val descriptors = samples.map { sample ->
                    BoardCellPixelClassifier.describePatch(width, height, sample.argb, roi)
                        ?: return null
                }
                val mean = List(BoardCellPixelClassifier.DESCRIPTOR_SIZE) { component ->
                    descriptors.sumOf { it[component].toDouble() }.div(descriptors.size).toFloat()
                }
                // Never rescue an unstable capture set. Only compare alternative
                // references after all original mean-based checks have passed.
                fun stableAround(candidate: List<Float>) = descriptors.all { descriptor ->
                    descriptor.indices.sumOf { component ->
                        kotlin.math.abs(descriptor[component] - candidate[component]).toDouble()
                    }.div(descriptor.size) <= stabilityMeanDifference.toDouble() &&
                        BoardCellPixelClassifier.tilesWithinLimit(descriptor, candidate, stabilityMeanDifference)
                }
                if (!stableAround(mean)) return null
                fun supported(candidate: List<Float>) = descriptors.count { descriptor ->
                    val distance = BoardCellPixelClassifier.meanDifference(descriptor, candidate)
                    BoardCellPixelClassifier.matchesEmpty(
                        descriptor, candidate, distance, maximumMeanDifference,
                        BoardCellPixelClassifier.DEFAULT_EMPTY_CONFIDENCE
                    )
                } > descriptors.size / 2

                // Keep a working mean. A small lighting transient can otherwise
                // make the mean fail even on the original confirmed-empty frames.
                val chosen = if (supported(mean)) mean else {
                    val median = List(BoardCellPixelClassifier.DESCRIPTOR_SIZE) { component ->
                        val values = descriptors.map { it[component] }.sorted()
                        (values[(values.size - 1) / 2] + values[values.size / 2]) / 2f
                    }
                    if (!stableAround(median) || !supported(median)) return null
                    median
                }
                val region = if (index < 28) BoardScanRegion.BOARD else BoardScanRegion.BENCH
                val localIndex = if (index < 28) index else index - 28
                references += BoardCellEmptyReference(region, localIndex, roi, chosen, maximumMeanDifference)
            }
            return BoardCellEmptyAppearanceProfile(
                trustedGeometry.calibrationId, gameBuild, width.toFloat() / height,
                "stable-${first.frameId}-${last.frameId}", true, references
            ).takeIf { it.isValid() }
        }

        /** Restores trust only for the authenticated Keystore store after MAC verification. */
        internal fun fromAuthenticatedStorage(
            calibrationId: String,
            gameBuild: String,
            frameAspectRatio: Float,
            calibrationFrameId: String,
            references: List<BoardCellEmptyReference>
        ): BoardCellEmptyAppearanceProfile? {
            return BoardCellEmptyAppearanceProfile(
                calibrationId, gameBuild, frameAspectRatio, calibrationFrameId, true, references
            ).takeIf { it.isValid() }
        }

        /** Decoders must never restore trust from serialized flags. */
        internal fun fromUntrustedStorage(
            calibrationId: String,
            gameBuild: String,
            frameAspectRatio: Float,
            calibrationFrameId: String,
            references: List<BoardCellEmptyReference>
        ): BoardCellEmptyAppearanceProfile? {
            return BoardCellEmptyAppearanceProfile(
                calibrationId, gameBuild, frameAspectRatio, calibrationFrameId, false, references
            )
        }
    }
}
/**
 * Positive unit evidence must come from a separately calibrated detector/mapper.
 * A raw green health-bar candidate is not sufficient evidence for this type.
 */
data class BoardCellPositiveEvidence(
    val region: BoardScanRegion,
    val index: Int,
    val frameId: String,
    val calibrationId: String,
    val confidence: Float
) {
    fun isValid(): Boolean =
        frameId.isNotBlank() && calibrationId.isNotBlank() &&
            confidence.isFinite() && confidence in 0f..1f &&
            when (region) {
                BoardScanRegion.BOARD -> index in 0 until 28
                BoardScanRegion.BENCH -> index in 0 until 9
            }
}

/** Explicit same-frame occlusion evidence from a separately validated occlusion detector. */
data class BoardCellOcclusionEvidence(
    val region: BoardScanRegion,
    val index: Int,
    val frameId: String,
    val calibrationId: String,
    val confidence: Float
) {
    fun isValid(): Boolean =
        frameId.isNotBlank() && calibrationId.isNotBlank() &&
            confidence.isFinite() && confidence in 0f..1f &&
            when (region) {
                BoardScanRegion.BOARD -> index in 0 until 28
                BoardScanRegion.BENCH -> index in 0 until 9
            }
}

/**
 * Pixel-backed, fail-closed per-cell classifier.
 *
 * EMPTY is emitted only when a cell patch matches its own trusted empty reference.
 * OCCUPIED requires one unique, same-frame, same-calibration positive unit mapping.
 * A changed patch alone is UNKNOWN, never OCCUPIED. Ambiguity and conflicting
 * evidence are UNKNOWN; explicit high-confidence occlusion is OCCLUDED.
 *
 * CaptureService invokes this classifier through BoardCellScanPipeline for
 * diagnostic-only same-frame scans when authenticated profiles are available.
 * It is not connected to AgentFrameEncoder or action execution. Synthetic tests
 * do not establish real-game accuracy, and no target-device profile is available.
 */
object BoardCellPixelClassifier {
    internal const val DEFAULT_EMPTY_CONFIDENCE = 0.90f
    const val DESCRIPTOR_SIZE = 48

    internal fun meanDifference(patch: List<Float>, reference: List<Float>): Float =
        patch.indices.sumOf { i -> kotlin.math.abs(patch[i] - reference[i]).toDouble() }
            .toFloat() / DESCRIPTOR_SIZE

    internal fun matchesEmpty(
        patch: List<Float>, reference: List<Float>, distance: Float, limit: Float, confidence: Float
    ): Boolean = distance <= limit && 1f - distance / limit >= confidence &&
        tilesWithinLimit(patch, reference, limit)

    private const val GRID_SIDE = 4

    data class Result(
        val assessments: List<BoardCellVisualAssessment>,
        val accepted: Boolean,
        val reason: String
    )

    // A small changed area can disappear in the mean over all 16 tiles.
    // This veto only removes empty evidence. It cannot prove occupancy.
    internal fun tilesWithinLimit(
        patch: List<Float>, reference: List<Float>, limit: Float
    ): Boolean {
        val differences = FloatArray(GRID_SIDE * GRID_SIDE)
        var total = 0f
        for (i in 0 until DESCRIPTOR_SIZE step 3) {
            val delta = kotlin.math.abs(patch[i] - reference[i]) +
                kotlin.math.abs(patch[i + 1] - reference[i + 1]) +
                kotlin.math.abs(patch[i + 2] - reference[i + 2])
            if (delta > 3f * limit) return false
            differences[i / 3] = delta
            total += delta
        }
        // A tile-sized change straddling a corner is split across four tiles.
        // Subtract three background tiles so uniform drift still counts once.
        for (y in 0 until GRID_SIDE - 1) for (x in 0 until GRID_SIDE - 1) {
            val i = y * GRID_SIDE + x
            val group = differences[i] + differences[i + 1] +
                differences[i + GRID_SIDE] + differences[i + GRID_SIDE + 1]
            val background = (total - group) / (differences.size - 4)
            if (group - 3f * background > 3f * limit) return false
        }
        return true
    }

    fun describePatch(
        width: Int,
        height: Int,
        argb: IntArray,
        roi: BoardCellPixelRoi
    ): List<Float>? {
        if (width <= 0 || height <= 0 || argb.size.toLong() != width.toLong() * height.toLong() || !roi.isValid()) return null
        val left = floor(roi.left * width).toInt().coerceIn(0, width - 1)
        val top = floor(roi.top * height).toInt().coerceIn(0, height - 1)
        val right = ceil(roi.right * width).toInt().coerceIn(left + 1, width)
        val bottom = ceil(roi.bottom * height).toInt().coerceIn(top + 1, height)
        if (right - left < GRID_SIDE || bottom - top < GRID_SIDE) return null

        val descriptor = ArrayList<Float>(DESCRIPTOR_SIZE)
        for (gy in 0 until GRID_SIDE) {
            val y0 = top + (gy * (bottom - top)) / GRID_SIDE
            val y1 = top + ((gy + 1) * (bottom - top)) / GRID_SIDE
            for (gx in 0 until GRID_SIDE) {
                val x0 = left + (gx * (right - left)) / GRID_SIDE
                val x1 = left + ((gx + 1) * (right - left)) / GRID_SIDE
                var red = 0L
                var green = 0L
                var blue = 0L
                var count = 0L
                for (y in y0 until y1) {
                    for (x in x0 until x1) {
                        val pixel = argb[y * width + x]
                        red += (pixel ushr 16) and 0xff
                        green += (pixel ushr 8) and 0xff
                        blue += pixel and 0xff
                        count++
                    }
                }
                if (count == 0L) return null
                descriptor += red.toFloat() / (count * 255f)
                descriptor += green.toFloat() / (count * 255f)
                descriptor += blue.toFloat() / (count * 255f)
            }
        }
        return descriptor
    }

    fun classify(
        frameId: String,
        width: Int,
        height: Int,
        gameBuild: String,
        argb: IntArray,
        profile: BoardCellEmptyAppearanceProfile?,
        positiveEvidence: List<BoardCellPositiveEvidence> = emptyList(),
        occlusionEvidence: List<BoardCellOcclusionEvidence> = emptyList(),
        minimumConfidence: Float = DEFAULT_EMPTY_CONFIDENCE,
        minimumPositiveConfidence: Float = 0.65f
    ): Result {
        fun reject(reason: String) = Result(emptyList(), false, reason)
        if (frameId.isBlank() || width <= 0 || height <= 0 ||
            argb.size.toLong() != width.toLong() * height.toLong() ||
            gameBuild.isBlank()
        ) return reject("invalid_frame")
        if (!minimumConfidence.isFinite() || minimumConfidence !in 0f..1f ||
            !minimumPositiveConfidence.isFinite() || minimumPositiveConfidence !in 0f..1f
        ) {
            return reject("invalid_confidence_threshold")
        }
        val trustedProfile = profile?.takeIf { it.isValid() }
            ?: return reject("missing_or_untrusted_empty_profile")
        if (trustedProfile.gameBuild != gameBuild ||
            kotlin.math.abs(width.toFloat() / height - trustedProfile.frameAspectRatio) > 0.025f
        ) return reject("profile_frame_mismatch")
        if (positiveEvidence.any { !it.isValid() } || occlusionEvidence.any { !it.isValid() }) {
            return reject("invalid_external_evidence")
        }
        if (positiveEvidence.any { it.frameId != frameId } ||
            occlusionEvidence.any { it.frameId != frameId }
        ) return reject("stale_external_evidence")
        if (positiveEvidence.any { it.calibrationId != trustedProfile.calibrationId } ||
            occlusionEvidence.any { it.calibrationId != trustedProfile.calibrationId }
        ) return reject("external_evidence_calibration_mismatch")

        val references = trustedProfile.references.associateBy { it.region to it.index }
        val assessments = buildList {
            val keys = buildList {
                repeat(28) { add(BoardScanRegion.BOARD to it) }
                repeat(9) { add(BoardScanRegion.BENCH to it) }
            }
            for ((region, index) in keys) {
                val positives = positiveEvidence.filter {
                    it.region == region && it.index == index
                }
                val occlusions = occlusionEvidence.filter {
                    it.region == region && it.index == index
                }
                val validOcclusions = occlusions.filter { it.confidence >= minimumConfidence }
                val reference = references[region to index]
                val patch = reference?.let { describePatch(width, height, argb, it.roi) }
                val distance = if (patch != null) meanDifference(patch, reference.rgbGridDescriptor) else null
                val emptyMatch = distance != null && reference != null &&
                    distance <= reference.maximumMeanDifference

                val state: BoardScanState
                val confidence: Float
                when {
                    occlusions.size > 1 || positives.size > 1 -> {
                        state = BoardScanState.UNKNOWN
                        confidence = 0f
                    }
                    validOcclusions.size == 1 && positives.isEmpty() -> {
                        state = BoardScanState.OCCLUDED
                        confidence = validOcclusions.single().confidence
                    }
                    occlusions.isNotEmpty() && positives.isNotEmpty() -> {
                        state = BoardScanState.UNKNOWN
                        confidence = 0f
                    }
                    // A low-confidence occlusion is still evidence that the patch may
                    // be hidden; it must not fall through and be labeled EMPTY.
                    occlusions.isNotEmpty() -> {
                        state = BoardScanState.UNKNOWN
                        confidence = 0f
                    }
                    positives.size == 1 -> {
                        val evidence = positives.single()
                        if (evidence.frameId == frameId &&
                            evidence.calibrationId == trustedProfile.calibrationId &&
                            evidence.confidence >= minimumPositiveConfidence && patch != null && !emptyMatch
                        ) {
                            state = BoardScanState.OCCUPIED
                            confidence = evidence.confidence
                        } else {
                            state = BoardScanState.UNKNOWN
                            confidence = 0f
                        }
                    }
                    patch != null && distance != null && matchesEmpty(
                        patch, reference.rgbGridDescriptor, distance,
                        reference.maximumMeanDifference, minimumConfidence
                    ) -> {
                        state = BoardScanState.EMPTY
                        confidence = (1f - distance / reference.maximumMeanDifference).coerceIn(0f, 1f)
                    }
                    else -> {
                        state = BoardScanState.UNKNOWN
                        confidence = 0f
                    }
                }
                add(BoardCellVisualAssessment(region, index, state, frameId, confidence))
            }
        }
        return Result(assessments, true, "classified_with_trusted_profile")
    }
}
