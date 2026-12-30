package com.chesscoach

import com.chesscoach.automation.agent.BoardUnitObservation
import com.chesscoach.automation.agent.NormalizedPoint
import com.chesscoach.automation.agent.RecognizedValue
import kotlin.math.abs

/**
 * Legacy experimental mapping from detected health-bar centers to board/bench
 * anchors. This type conflates per-unit health-bar positions with static cell
 * geometry and is NOT a trusted live calibration. Do not use it to publish
 * complete board evidence. New static cell/slot geometry belongs in
 * [BoardGridGeometryCalibration]; a separate unit-detection-region mapper is
 * still required before live integration.
 */
data class BoardLayoutCalibration(
    val calibrationId: String,
    val gameBuild: String,
    val frameAspectRatio: Float,
    val detectionToleranceX: Float,
    val detectionToleranceY: Float,
    val boardAnchors: List<BoardAnchor>,
    val benchAnchors: List<BenchAnchor>,
    val verifiedOnDevice: Boolean
) {
    data class BoardAnchor(
        val detectionCenter: NormalizedPoint,
        val boardPosition: NormalizedPoint
    )

    data class BenchAnchor(
        val detectionCenter: NormalizedPoint,
        val benchIndex: Int
    )

    fun isValidFor(width: Int, height: Int, actualGameBuild: String): Boolean {
        if (!verifiedOnDevice || calibrationId.isBlank() || gameBuild.isBlank() ||
            actualGameBuild.isBlank() || gameBuild != actualGameBuild ||
            width <= 0 || height <= 0 || !frameAspectRatio.isFinite() ||
            frameAspectRatio <= 1f ||
            abs(width.toFloat() / height - frameAspectRatio) > 0.025f ||
            !detectionToleranceX.isFinite() || !detectionToleranceY.isFinite() ||
            detectionToleranceX !in 0.001f..0.12f ||
            detectionToleranceY !in 0.001f..0.12f ||
            boardAnchors.size != 28 || benchAnchors.size != 9
        ) return false

        val detectionPoints = boardAnchors.map { it.detectionCenter } +
            benchAnchors.map { it.detectionCenter }
        fun validPoint(point: NormalizedPoint): Boolean =
            point.x.isFinite() && point.y.isFinite() &&
                point.x in 0f..1f && point.y in 0f..1f
        if (!detectionPoints.all(::validPoint) ||
            !boardAnchors.all { validPoint(it.boardPosition) }) return false
        if (detectionPoints.distinct().size != detectionPoints.size) return false
        if (boardAnchors.map { it.boardPosition }.distinct().size != boardAnchors.size) return false
        if (benchAnchors.map { it.benchIndex }.distinct().size != benchAnchors.size) return false
        if (benchAnchors.map { it.benchIndex }.toSet() != (0..8).toSet()) return false
        return true
    }
}

/**
 * Converts CV matches into agent board units only when both identity templates
 * and an on-device layout calibration agree. Ambiguous anchors are discarded.
 * Star level is intentionally left unknown until a mobile star-marker calibration
 * is supplied; equipment candidates are not promoted to item identities here.
 */
object BoardUnitObservationAdapter {
    fun convert(
        analyzed: List<BoardVisionAnalyzer.UnitRecognition>,
        width: Int,
        height: Int,
        frameId: String,
        actualGameBuild: String,
        calibration: BoardLayoutCalibration?,
        minimumIdentityScore: Float = ChampionPortraitMatcher.DEFAULT_MIN_SCORE,
        minimumGeometryConfidence: Float = 0.65f
    ): List<BoardUnitObservation> {
        if (frameId.isBlank() || calibration == null ||
            !calibration.isValidFor(width, height, actualGameBuild) ||
            !minimumIdentityScore.isFinite() || minimumIdentityScore !in 0f..1f ||
            !minimumGeometryConfidence.isFinite() || minimumGeometryConfidence !in 0f..1f
        ) return emptyList()

        data class Anchor(
            val detectionCenter: NormalizedPoint,
            val boardPosition: NormalizedPoint?,
            val benchIndex: Int?
        )
        data class Match(
            val recognition: BoardVisionAnalyzer.UnitRecognition,
            val anchor: Anchor
        )

        val anchors = calibration.boardAnchors.map {
            Anchor(it.detectionCenter, it.boardPosition, null)
        } + calibration.benchAnchors.map {
            Anchor(it.detectionCenter, null, it.benchIndex)
        }

        val mapped = analyzed.mapNotNull { recognition ->
            val geometry = recognition.geometry
            val champion = recognition.champion.best
            if (!recognition.champion.reliable || champion == null ||
                champion.championId.isBlank() ||
                !champion.score.isFinite() || champion.score < minimumIdentityScore ||
                !geometry.confidence.isFinite() ||
                geometry.confidence < minimumGeometryConfidence
            ) return@mapNotNull null

            if (!geometry.left.isFinite() || !geometry.top.isFinite() ||
                !geometry.right.isFinite() || !geometry.bottom.isFinite() ||
                geometry.left !in 0f..1f || geometry.top !in 0f..1f ||
                geometry.right !in 0f..1f || geometry.bottom !in 0f..1f ||
                geometry.right <= geometry.left || geometry.bottom <= geometry.top
            ) return@mapNotNull null
            val center = NormalizedPoint(
                (geometry.left + geometry.right) / 2f,
                (geometry.top + geometry.bottom) / 2f
            )
            val matchingAnchors = anchors.filter { anchor ->
                abs(center.x - anchor.detectionCenter.x) <= calibration.detectionToleranceX &&
                    abs(center.y - anchor.detectionCenter.y) <= calibration.detectionToleranceY
            }
            // Overlapping tolerance windows are ambiguous; never resolve a cell by
            // nearest-neighbor guessing when calibration anchors are too close.
            if (matchingAnchors.size != 1) return@mapNotNull null
            Match(recognition, matchingAnchors.single())
        }

        // Two visual candidates claiming one cell is ambiguous: omit that cell.
        val unique = mapped.groupBy { it.anchor }.values.filter { it.size == 1 }.map { it.single() }
        return unique.map { match ->
            val best = match.recognition.champion.best!!
            BoardUnitObservation(
                championId = RecognizedValue(
                    best.championId, best.score, "JCC_CN_S19_PORTRAIT_TEMPLATE", frameId
                ),
                starLevel = null,
                boardPosition = match.anchor.boardPosition,
                benchIndex = match.anchor.benchIndex
            )
        }
    }
}
