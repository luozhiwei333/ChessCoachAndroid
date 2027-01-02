package com.chesscoach

/** Explicit, double-confirmed test purchase. A dispatch attempt locks this recognition run. */
internal class ShopTrial {
    companion object { const val TARGET_KEY = "shop_trial_target_v1" }

    data class Offer(
        val session: String, val calibration: String, val name: String,
        val cost: Int, val gold: Int, val x: Float, val y: Float, val aspect: Float,
        val stage: String, val quote: List<ShopNameCoverage.Key>, val displayedPrice: Int?, val slot: Int = 0
    )
    data class Sample(val offer: Offer, val frame: String, val captured: Long, val generation: Long = 0L,
                      val bench: TrialBenchEvidence.Snapshot? = null)
    /** Handler delays can run late after sleep. Check elapsed time even if the timer has not fired. */
    class Dispatch(
        private val owner: ShopTrial,
        private val sample: Sample,
        private val token: String,
        private val started: Long
    ) {
        companion object { const val TIMEOUT_MS = 2000L }

        fun current(gate: ShopTrial, session: String?, selection: String?): Boolean =
            gate === owner && gate.generation() == sample.generation &&
                sample.offer.session == session && token == selection

        fun withinDeadline(now: Long): Boolean = now - started in 0L until TIMEOUT_MS
    }

    class Pending(val sample: Sample, val completedAt: Long, val dispatch: Dispatch? = null) {
        // Main-thread diagnostics only; this never unlocks the sent trial.
        var expectedDebitSeen = false
            private set
        private var previousChange: ShopNameCoverage.FirstLabelChange? = null
        private var lastCapture = completedAt
        private val frames = mutableSetOf(sample.frame)

        /** Never call this a purchase. Require independent post-tap observations
         * before describing either a persistent label or a missing label. */
        fun repeatedChange(
            frame: String, captured: Long, result: GoldEvidence,
            calibrationId: String?, coverage: ShopNameCoverage.Result?, retryFoundFirst: Boolean
        ): ShopNameCoverage.FirstLabelChange? {
            if (frame.isBlank() || captured <= lastCapture || !frames.add(frame)) return null
            lastCapture = captured
            if (result != GoldEvidence.EXPECTED_COST) {
                previousChange = null
                return null
            }
            expectedDebitSeen = true
            val change = if (calibrationId == sample.offer.calibration && !retryFoundFirst)
                coverage?.compareFirstAfter(sample.offer.quote, sample.offer.slot) else null
            val repeated = change != null && change != ShopNameCoverage.FirstLabelChange.INCONCLUSIVE &&
                previousChange == change
            previousChange = change
            return if (repeated) change else null
        }
        var lastBenchChange = TrialBenchEvidence.Change.INCONCLUSIVE
            private set
        var repeatedLabel: ShopNameCoverage.FirstLabelChange? = null
            private set
        private var previousAddition: Int? = null

        enum class Report(val message: String?) {
            WAIT(null),
            GOLD_CONFLICT("金币变化与价格不一致，结果未知，不重试"),
            CONTEXT_CHANGED("对局阶段或采集状态变化，结果未知，不重试"),
            BENCH_CONFLICT("备战席多格发生变化，结果未知，不重试"),
            LABEL_VISIBLE("扣款相符但目标格原标签仍可见，结果未知，不重试"),
            LABEL_MISSING("两帧扣款相符，目标格未读到、另四格一致，持有未核实"),
            SAME_ADDITION("两帧扣款相符、目标格未读到、备战席同格新增，棋子身份未核实")
        }

        /** Report only. No observation grants permission to dispatch another gesture. */
        fun observePost(
            frame: String, captured: Long, result: GoldEvidence,
            calibrationId: String?, coverage: ShopNameCoverage.Result?, retryFoundFirst: Boolean,
            bench: TrialBenchEvidence.Snapshot?
        ): Report {
            repeatedLabel = null
            lastBenchChange = TrialBenchEvidence.Change.INCONCLUSIVE
            if (result == GoldEvidence.CONTEXT_CHANGED) return Report.CONTEXT_CHANGED
            if (result == GoldEvidence.DIFFERENT_CHANGE) return Report.GOLD_CONFLICT
            if (frame.isBlank() || frame in frames || captured <= lastCapture) return Report.WAIT
            val repeated = repeatedChange(frame, captured, result, calibrationId, coverage, retryFoundFirst)
            repeatedLabel = repeated
            val prior = previousAddition
            previousAddition = null
            if (result != GoldEvidence.EXPECTED_COST) return Report.WAIT
            val before = sample.bench?.takeIf { it.frameId == sample.frame && it.capturedAt == sample.captured }
            val after = bench?.takeIf { it.frameId == frame && it.capturedAt == captured }
            lastBenchChange = TrialBenchEvidence.compare(before, after)
            if (lastBenchChange == TrialBenchEvidence.Change.OTHER_CHANGE) return Report.BENCH_CONFLICT
            if (repeated == ShopNameCoverage.FirstLabelChange.UNCHANGED) return Report.LABEL_VISIBLE
            if (previousChange != ShopNameCoverage.FirstLabelChange.ABSENT_WITH_OTHERS_UNCHANGED)
                return Report.WAIT
            if (before != null && after != null && lastBenchChange == TrialBenchEvidence.Change.ONE_ADDITION) {
                previousAddition = after.occupied.indices.single { after.occupied[it] && !before.occupied[it] }
            }
            if (repeated == null) return Report.WAIT
            if (sample.bench == null) return Report.LABEL_MISSING
            return if (prior != null && prior == previousAddition) Report.SAME_ADDITION else Report.WAIT
        }
    }
    enum class Decision { BLOCKED, REVIEW, WAIT, SEND, LOCKED }
    enum class GoldEvidence { WAIT, EXPECTED_COST, DIFFERENT_CHANGE, CONTEXT_CHANGED }
    @Volatile private var generation = 0L
    @Volatile var latestSample: Sample? = null
        private set
    private var blocker = "等待新画面"
    private var armed: Sample? = null
    private var selection: String? = null
    private var armedAt = 0L
    private var sent = false

    // Scheduling only. A calibrated OCR row is not a quote and cannot arm a gesture.
    private data class RowKey(val session: String, val calibration: String, val stage: String,
                              val token: String, val quote: List<ShopNameCoverage.Key>)
    private var rowKey: RowKey? = null
    private var rowStarted = 0L
    private var followAfter: Long? = null
    private var requests = 0

    @Synchronized fun observeUnstableRow(
        expectedGeneration: Long, session: String, calibration: String, stage: String,
        quote: List<ShopNameCoverage.Key>, token: String, captured: Long, now: Long, slot: Int = 0
    ) {
        if (expectedGeneration != generation || sent || needsFreshFrame(now) ||
            session.isBlank() || calibration.isBlank() || !Regex("[1-9]-[1-7]").matches(stage) ||
            captured <= 0L || now - captured !in 0L..1500L || quote.size != 5 ||
            quote.any { it.championId.isBlank() || it.cost !in 1..7 } ||
            slot !in 0..4 || token.substringBefore('|') != quote[slot].championId || token.substringAfter('|', "").isBlank()
        ) return
        val key = RowKey(session, calibration, stage, token, quote.toList())
        if (key != rowKey) {
            // Noisy labels must not continuously restart a burst.
            if (rowKey != null && captured - rowStarted < 5000L) return
            rowKey = key
            rowStarted = captured
            requests = 0
            followAfter = null
        }
        if (captured - rowStarted !in 0L until 5000L || requests >= 3 ||
            captured <= (followAfter ?: 0L)) return
        followAfter = captured
        requests++
    }

    /** The next normal OCR start consumes this request by changing previousMs. */
    @Synchronized fun needsRowFrame(previousMs: Long, now: Long, session: String, token: () -> String?): Boolean {
        val key = rowKey ?: return false
        return !sent && previousMs == followAfter && now - rowStarted in 0L until 5000L &&
            key.session == session && key.token == token()
    }

    fun generation(): Long = generation

    @Synchronized fun canCollectQuote(): Boolean = !sent

    @Synchronized fun needsFreshFrame(now: Long): Boolean =
        !sent && armed != null && now - armedAt in 0L..6000L

    /** Invalidate old OCR and the first confirmation, but never unlock a sent gesture. */
    @Synchronized fun invalidate() {
        generation++
        rowKey = null
        followAfter = null
        blocker = "画面已切换，请等待新画面"
        latestSample = null
        armed = null
    }

    @Synchronized fun publish(sample: Sample?, expectedGeneration: Long, reason: String = "等待新画面") {
        if (generation != expectedGeneration) return
        blocker = reason
        latestSample = sample?.takeIf { it.generation == generation }
        if (latestSample != null) followAfter = null
        if (latestSample == null || latestSample?.offer != armed?.offer) armed = null
    }

    /** Read-only with respect to execution. Checking always cancels a prior review. */
    @Synchronized fun inspect(now: Long, current: (Sample) -> Boolean): String {
        armed = null
        if (sent) return "本轮已锁定，不会再次点击"
        val sample = latestSample ?: return blocker
        if (!current(sample) || now - sample.captured !in 0L..1500L) return "画面已更新或过期，请等待新画面"
        val item = sample.offer
        if (item.gold < item.cost) return "金币不足"
        if (!valid(sample, now)) return "阶段、价格或校准未通过检查"
        return "第一格 ${item.name} · ${item.cost} 金币 · 仅检查，未点击"
    }

    fun valid(sample: Sample, now: Long): Boolean = with(sample.offer) {
        sample.generation == generation &&
            session.isNotBlank() && calibration.isNotBlank() && name.isNotBlank() &&
            Regex("[1-9]-[1-7]").matches(stage) && quote.size == 5 &&
            quote.all { it.championId.isNotBlank() && it.cost in 1..7 } && slot in 0..4 && quote[slot].cost == cost &&
            sample.frame.isNotBlank() && sample.captured > 0 && now - sample.captured in 0L..1500L &&
            cost in 1..7 && displayedPrice == cost && gold in cost..200 && x in 0.02f..0.98f && y in 0.02f..0.5f &&
            aspect.isFinite() && aspect > 1f
    }

    // Changing or reselecting the target requires a new review, even for the same offer.
    @Synchronized fun pressTarget(sample: Sample?, now: Long, token: String?, target: ChampionCatalogEntry?): Decision {
        if (sent) return Decision.LOCKED
        if (selection != token) armed = null
        selection = token
        return press(sample?.takeIf { matchesTarget(it.offer, token, target) }, now)
    }

    fun matchesTarget(offer: Offer, token: String?, target: ChampionCatalogEntry?): Boolean =
        target != null && target.id.isNotBlank() && !token.isNullOrBlank() &&
            token.substringBefore('|') == target.id && token.substringAfter('|', "").isNotBlank() &&
            offer.quote.getOrNull(offer.slot)?.championId == target.id &&
            offer.name == target.name && offer.cost == target.cost

    private fun nextPress(sample: Sample, now: Long): Decision {
        val prior = armed
        if (prior == null || prior.offer != sample.offer || now - armedAt !in 0L..6000L)
            return Decision.REVIEW
        return if (sample.frame == prior.frame || sample.captured <= armedAt || now - armedAt < 800L)
            Decision.WAIT else Decision.SEND
    }

    /** Read-only preview of a published quote. Never arms, cancels or consumes a press. */
    data class Hint(val text: String, val refreshMs: Long)

    @Synchronized fun hint(sample: Sample, now: Long, token: String?, target: ChampionCatalogEntry?): Hint? {
        val item = sample.offer
        if (sent || latestSample !== sample || !valid(sample, now) || !matchesTarget(item, token, target))
            return null
        val action = if (token == selection) nextPress(sample, now) else Decision.REVIEW
        val label = "首格 ${item.name} · ${item.cost} 金币"
        val remaining = 6000L - (now - armedAt)
        val text = when (action) {
            Decision.REVIEW -> "$label · 可按试购核对"
            Decision.WAIT -> "$label · 等待新画面复核"
            Decision.SEND -> "$label · 新画面已核对，可再按试购"
            else -> return null
        }
        val lifetime = 1501L - (now - sample.captured)
        return Hint(text, if (action == Decision.REVIEW) lifetime else minOf(lifetime, remaining + 1L, 200L))
    }

    @Synchronized fun press(sample: Sample?, now: Long): Decision {
        if (sent) return Decision.LOCKED
        if (sample == null || !valid(sample, now)) {
            armed = null
            return Decision.BLOCKED
        }
        val decision = nextPress(sample, now)
        when (decision) {
            Decision.REVIEW -> {
                armed = sample
                armedAt = now
            }
            Decision.SEND -> {
                sent = true
                armed = null
            }
            else -> Unit
        }
        return decision
    }

    /** A same-stage, fresh exact debit is only economic evidence, never proof of ownership. */
    fun observeGold(
        pending: Pending, session: String, frame: String, captured: Long,
        stage: String?, gold: Int?, now: Long
    ): GoldEvidence {
        val sample = pending.sample
        if (sample.generation != generation || sample.offer.session != session)
            return GoldEvidence.CONTEXT_CHANGED
        if (frame.isBlank() || frame == sample.frame || captured <= pending.completedAt ||
            now - captured !in 0L..1500L || now - pending.completedAt !in 0L..5000L)
            return GoldEvidence.WAIT
        if (stage == null) return GoldEvidence.WAIT
        if (stage != sample.offer.stage) return GoldEvidence.CONTEXT_CHANGED
        if (gold == null || gold !in 0..200 || gold == sample.offer.gold) return GoldEvidence.WAIT
        return if (sample.offer.gold - gold == sample.offer.cost) GoldEvidence.EXPECTED_COST
        else GoldEvidence.DIFFERENT_CHANGE
    }
}

/** Main-thread status only. Never retain a prompt across sessions or calibration. */
internal class TrialFeedback {
    companion object { const val DURATION = 6000L }
    private var owner: ShopTrial? = null
    private var generation = -1L
    private var since = 0L
    private var message = ""

    fun clear() { owner = null }

    fun put(gate: ShopTrial, token: Long, now: Long, text: String) {
        owner = gate
        generation = token
        since = now
        message = text
    }

    fun read(gate: ShopTrial, token: Long, now: Long): String? =
        message.takeIf { owner === gate && generation == token && now - since in 0L until DURATION }
}
