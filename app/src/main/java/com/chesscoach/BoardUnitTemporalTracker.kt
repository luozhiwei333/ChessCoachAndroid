package com.chesscoach

import kotlin.math.abs
import kotlin.math.max

/**
 * Temporal confirmation for green-health-bar unit candidates.
 * This filters one-frame visual noise; it does not identify a champion or
 * decide whether a unit is on the board or bench.
 */
internal class BoardUnitTemporalTracker(
    private val windowSize: Int = 3,
    private val requiredFrames: Int = 2,
    private val maxObservationGapMs: Long = 10_000L,
    private val centerXTolerance: Float = 0.035f,
    private val centerYTolerance: Float = 0.025f
) {
    data class StableCandidate(
        val candidate: BoardUnitVision.UnitCandidate,
        val supportingFrames: Int,
        val windowSize: Int,
        val frameId: String,
        val gameBuild: String
    )

    private data class Frame(
        val atMs: Long,
        val frameId: String,
        val sessionId: String,
        val candidates: List<BoardUnitVision.UnitCandidate>,
        val gameBuild: String
    )

    private val history = ArrayDeque<Frame>()

    init {
        require(windowSize >= 1)
        require(requiredFrames in 1..windowSize)
        require(maxObservationGapMs > 0L)
        require(centerXTolerance > 0f && centerYTolerance > 0f)
    }

    @Synchronized
    fun observe(
        candidates: List<BoardUnitVision.UnitCandidate>,
        observedAtMs: Long,
        frameId: String = "",
        gameBuild: String = "",
        sessionId: String = ""
    ): List<StableCandidate> {
        // A malformed historical bar must not lend temporal support to a
        // valid-looking later bar. The assembler checks the current geometry;
        // rejecting the whole malformed observation here also protects its history.
        if (observedAtMs < 0L || candidates.any { !validBar(it) }) {
            history.clear()
            return emptyList()
        }
        val previous = history.lastOrNull()
        if (previous != null && (previous.gameBuild != gameBuild ||
                previous.sessionId != sessionId || observedAtMs < previous.atMs ||
                previous.frameId.isBlank() != frameId.isBlank())) {
            history.clear()
        }
        // A second callback for one capture is not independent evidence.
        if (history.lastOrNull()?.atMs == observedAtMs ||
            (frameId.isNotBlank() && history.any { it.frameId == frameId })) return emptyList()
        while (history.isNotEmpty() && observedAtMs - history.first().atMs > maxObservationGapMs) {
            history.removeFirst()
        }
        val current = Frame(observedAtMs, frameId, sessionId, candidates.toList(), gameBuild)
        history.addLast(current)
        while (history.size > windowSize) history.removeFirst()
        if (current.candidates.isEmpty() || history.size < requiredFrames) return emptyList()

        return current.candidates.mapNotNull { candidate ->
            // Reject duplicate or indistinguishable current detections even if
            // separate earlier frames could independently support each one.
            if (current.candidates.singleOrNull { sameUnit(candidate, it) } == null) {
                return@mapNotNull null
            }
            val support = history.count { frame ->
                if (frame === current) return@count true
                val match = frame.candidates.singleOrNull { sameUnit(candidate, it) }
                    ?: return@count false
                // A prior bar cannot confirm two neighbors in this capture.
                current.candidates.singleOrNull { sameUnit(match, it) } === candidate
            }
            if (support >= requiredFrames) StableCandidate(candidate, support, history.size, frameId, gameBuild) else null
        }
    }

    @Synchronized
    fun reset() {
        history.clear()
    }

    private fun validBar(candidate: BoardUnitVision.UnitCandidate): Boolean =
        candidate.left in 0f..1f && candidate.top in 0f..1f &&
            candidate.right in 0f..1f && candidate.bottom in 0f..1f &&
            candidate.left < candidate.right && candidate.top < candidate.bottom &&
            candidate.confidence in 0f..1f

    private fun sameUnit(
        a: BoardUnitVision.UnitCandidate,
        b: BoardUnitVision.UnitCandidate
    ): Boolean {
        val ax = (a.left + a.right) * 0.5f
        val bx = (b.left + b.right) * 0.5f
        val ay = (a.top + a.bottom) * 0.5f
        val by = (b.top + b.bottom) * 0.5f
        val aHeight = a.bottom - a.top
        val bHeight = b.bottom - b.top
        val heightTolerance = max(0.012f, max(aHeight, bHeight) * 1.5f)
        return abs(ax - bx) <= centerXTolerance &&
            abs(ay - by) <= centerYTolerance &&
            abs(aHeight - bHeight) <= heightTolerance
    }
}
