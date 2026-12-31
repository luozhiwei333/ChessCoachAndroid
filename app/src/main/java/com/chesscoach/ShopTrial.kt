package com.chesscoach

/** Manual trial only. A new session of recognition is required after any dispatch attempt. */
internal class ShopTrial {
    data class Offer(
        val session: String, val calibration: String, val name: String,
        val cost: Int, val gold: Int, val x: Float, val y: Float, val aspect: Float
    )
    data class Sample(val offer: Offer, val frame: String, val captured: Long)
    enum class Decision { BLOCKED, REVIEW, WAIT, SEND, LOCKED }
    private var armed: Sample? = null
    private var armedAt = 0L
    private var sent = false

    fun valid(sample: Sample, now: Long): Boolean = with(sample.offer) {
        session.isNotBlank() && calibration.isNotBlank() && name.isNotBlank() &&
            sample.frame.isNotBlank() && sample.captured > 0 && now - sample.captured in 0L..1500L &&
            cost in 1..7 && gold >= cost && x in 0.02f..0.98f && y in 0.02f..0.5f &&
            aspect.isFinite() && aspect > 1f
    }

    @Synchronized fun press(sample: Sample?, now: Long): Decision {
        if (sent) return Decision.LOCKED
        if (sample == null || !valid(sample, now)) {
            armed = null
            return Decision.BLOCKED
        }
        val prior = armed
        if (prior == null || prior.offer != sample.offer || now - armedAt !in 0L..6000L) {
            armed = sample
            armedAt = now
            return Decision.REVIEW
        }
        if (sample.frame == prior.frame || sample.captured <= armedAt || now - armedAt < 800L)
            return Decision.WAIT
        sent = true
        armed = null
        return Decision.SEND
    }
}
