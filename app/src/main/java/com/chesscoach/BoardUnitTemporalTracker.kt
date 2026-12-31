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
        gameBuild: String = ""
    ): List<StableCandidate> {
        val previous = history.lastOrNull()
        if (previous != null && previous.gameBuild != gameBuild) {
            history.clear()
        }
        val currentPrevious = history.lastOrNull()
        if (currentPrevious != null && (observedAtMs < currentPrevious.atMs ||
                observedAtMs - currentPrevious.atMs > maxObservationGapMs)) {
            history.clear()
        }
        history.addLast(Frame(observedAtMs, candidates.toList(), gameBuild))
        while (history.size > windowSize) history.removeFirst()
        if (candidates.isEmpty() || history.size < requiredFrames) return emptyList()

        return candidates.mapNotNull { current ->
            val support = history.count { frame ->
                frame.candidates.any { sameUnit(current, it) }
            }
            if (support >= requiredFrames) StableCandidate(current, support, history.size, frameId, gameBuild) else null
        }
    }

    @Synchronized
    fun reset() {
        history.clear()
    }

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
