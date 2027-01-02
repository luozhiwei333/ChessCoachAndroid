package com.chesscoach

/** One volatile opt-in, bound to one selection and capture context. Only normal published quotes. */
internal class AutoShopOnce private constructor(
    val gate: ShopTrial, private val generation: Long, val session: String,
    val token: String, val target: ChampionCatalogEntry, private val started: Long
) {
    companion object {
        const val WINDOW = 30_000L

        fun start(gate: ShopTrial, session: String, token: String, target: ChampionCatalogEntry,
                  now: Long): AutoShopOnce? = synchronized(gate) {
            if (!gate.canCollectQuote() || session.isBlank() || target.id.isBlank() ||
                target.name.isBlank() || target.cost !in 1..7 || token.substringBefore('|') != target.id ||
                token.substringAfter('|', "").isBlank()) return@synchronized null
            gate.invalidate() // never inherit a manual confirmation or pre-authorization OCR
            AutoShopOnce(gate, gate.generation(), session, token, target, now)
        }
    }

    /** Deterministic leftmost matching slot. Never substitute another unit or price. */
    fun slotFor(quote: List<ShopNameCoverage.Key>?): Int {
        if (quote == null || quote.size != 5) return -1
        return quote.indexOfFirst { it.championId == target.id && it.cost == target.cost }
    }

    enum class State { SEARCH, VERIFY, STOP, SEND }
    private var reviewed: ShopTrial.Sample? = null
    private var finished = false

    fun current(owner: ShopTrial, capture: String?, selection: String?, now: Long): Boolean =
        gate === owner && generation == gate.generation() && session == capture &&
            token == selection && now - started in 0L until WINDOW

    fun cancel() = synchronized(gate) {
        if (!finished && gate.generation() == generation) gate.invalidate()
        finished = true
    }

    fun evaluate(owner: ShopTrial, capture: String?, selection: String?, now: Long,
                 sample: ShopTrial.Sample?, clear: Boolean): State = synchronized(gate) {
        fun stop(): State {
            cancel()
            return State.STOP
        }
        if (finished || !current(owner, capture, selection, now) || !gate.canCollectQuote()) return@synchronized stop()
        val prior = reviewed
        if (prior != null && !gate.needsFreshFrame(now)) return@synchronized stop()
        if (sample == null || sample !== gate.latestSample || !gate.matchesTarget(sample.offer, token, target))
            return@synchronized if (prior == null) State.SEARCH else stop()
        if (sample.offer.slot != slotFor(sample.offer.quote) || sample.offer.session != session || sample.captured <= started || !clear ||
            !gate.valid(sample, now) || (prior != null && prior.offer != sample.offer)) return@synchronized stop()
        when (gate.pressTarget(sample, now, token, target)) {
            ShopTrial.Decision.REVIEW -> if (prior == null) {
                reviewed = sample
                State.VERIFY
            } else stop()
            ShopTrial.Decision.WAIT -> State.VERIFY
            ShopTrial.Decision.SEND -> {
                finished = true
                if (prior != null) State.SEND else State.STOP
            }
            else -> stop()
        }
    }
}
