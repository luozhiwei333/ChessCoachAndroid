package com.chesscoach.automation.agent

/**
 * Privacy-minimal diagnostic record. Deliberately excludes screenshots, OCR text,
 * account identifiers, free-form model output, device identifiers and raw frame IDs.
 */
data class AgentDiagnosticEvent(
    val timestampEpochMs: Long,
    val category: Category,
    val outcome: Outcome,
    val reasonCode: String? = null,
    val frameAgeMs: Long? = null,
    val confidencePermille: Int? = null,
    val actionType: GameActionType? = null,
    val durationMs: Long? = null
) {
    enum class Category { LIFECYCLE, CAPTURE, OBSERVATION, NETWORK, DECISION, EXECUTION, VERIFICATION, SAFETY }
    enum class Outcome { STARTED, SUCCEEDED, REJECTED, FAILED, STOPPED, UNKNOWN }

    init {
        require(timestampEpochMs >= 0)
        require(reasonCode == null || REASON_CODE.matches(reasonCode))
        require(frameAgeMs == null || frameAgeMs >= 0)
        require(confidencePermille == null || confidencePermille in 0..1000)
        require(durationMs == null || durationMs >= 0)
    }

    fun toJsonLine(): String = buildString {
        append('{')
        append("\"timestampEpochMs\":").append(timestampEpochMs)
        append(",\"category\":").append(quote(category.name))
        append(",\"outcome\":").append(quote(outcome.name))
        reasonCode?.let { append(",\"reasonCode\":").append(quote(it)) }
        frameAgeMs?.let { append(",\"frameAgeMs\":").append(it) }
        confidencePermille?.let { append(",\"confidencePermille\":").append(it) }
        actionType?.let { append(",\"actionType\":").append(quote(it.name)) }
        durationMs?.let { append(",\"durationMs\":").append(it) }
        append('}')
    }

    private fun quote(value: String): String = "\"" + value + "\""
    companion object {
        private val REASON_CODE = Regex("[a-z][a-z0-9_]{0,63}")
    }
}

/**
 * Bounded in-memory diagnostics buffer. The caller controls when to persist/export it;
 * no background upload or automatic network transmission is performed.
 */
class AgentDiagnosticBuffer(private val capacity: Int = DEFAULT_CAPACITY) {
    private val events = ArrayDeque<AgentDiagnosticEvent>()
    private var droppedCount = 0L

    init { require(capacity in 1..MAX_CAPACITY) }

    @Synchronized
    fun record(event: AgentDiagnosticEvent) {
        if (events.size == capacity) {
            events.removeFirst()
            droppedCount++
        }
        events.addLast(event)
    }

    @Synchronized
    fun snapshot(): List<AgentDiagnosticEvent> = events.toList()

    @Synchronized
    fun droppedEvents(): Long = droppedCount

    @Synchronized
    fun exportJsonLines(): String = buildString {
        append("{\"schemaVersion\":1,\"droppedEvents\":")
            .append(droppedCount).append("}\n")
        events.forEach { append(it.toJsonLine()).append('\n') }
    }

    @Synchronized
    fun clear() {
        events.clear()
        droppedCount = 0L
    }

    companion object {
        const val DEFAULT_CAPACITY = 500
        const val MAX_CAPACITY = 5000
    }
}
