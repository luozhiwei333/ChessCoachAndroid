package com.chesscoach

/**
 * Bounded per-match memory for temporal game-state reasoning.
 *
 * Adapted from the rolling conversation/history compaction pattern in
 * MiniSkydive's ConversationMemory.kt, but stores only structured TFT
 * observations. It intentionally contains no screen-control or action code.
 */
data class MatchObservation(
    val capturedAtMs: Long,
    val stage: String?,
    val gold: Int?,
    val health: Int?,
    val level: Int?,
    val experience: Int?
) {
    init {
        require(capturedAtMs >= 0L)
        require(gold == null || gold in 0..200)
        require(health == null || health in 0..100)
        require(level == null || level in 1..11)
        require(experience == null || experience in 0..100)
    }
}

data class MatchMemorySummary(
    val observationCount: Int,
    val firstObservedAtMs: Long?,
    val lastObservedAtMs: Long?,
    val stagesSeen: List<String>,
    val lowestHealth: Int?,
    val latest: MatchObservation?
)

/**
 * Keeps a bounded recent timeline while retaining compact match-level facts.
 * Unknown values remain null; memory never fills gaps with guesses.
 */
class GameSessionMemory(private val maxRecentObservations: Int = 48) {
    private val recent = ArrayDeque<MatchObservation>()
    private var totalObservations = 0
    private var firstObservedAtMs: Long? = null
    private val stageHistory = linkedSetOf<String>()
    private var lowestHealth: Int? = null

    init {
        require(maxRecentObservations >= 2)
    }

    @Synchronized
    fun record(observation: MatchObservation) {
        if (recent.lastOrNull()?.capturedAtMs == observation.capturedAtMs) {
            recent.removeLast()
        } else if (firstObservedAtMs == null) {
            firstObservedAtMs = observation.capturedAtMs
        }
        recent.addLast(observation)
        totalObservations++
        while (recent.size > maxRecentObservations) recent.removeFirst()
        observation.stage?.let(stageHistory::add)
        observation.health?.let { hp ->
            lowestHealth = lowestHealth?.let { minOf(it, hp) } ?: hp
        }
    }

    @Synchronized
    fun recentObservations(): List<MatchObservation> = recent.toList()

    @Synchronized
    fun summary(): MatchMemorySummary = MatchMemorySummary(
        observationCount = totalObservations,
        firstObservedAtMs = firstObservedAtMs,
        lastObservedAtMs = recent.lastOrNull()?.capturedAtMs,
        stagesSeen = stageHistory.toList(),
        lowestHealth = lowestHealth,
        latest = recent.lastOrNull()
    )

    @Synchronized
    fun clear() {
        recent.clear()
        totalObservations = 0
        firstObservedAtMs = null
        stageHistory.clear()
        lowestHealth = null
    }
}
