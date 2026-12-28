package com.chesscoach

/**
 * Read-only shared champion-pool estimator.
 * Inspired by publicly documented XF JCC tracker remaining-copy features and
 * season-aware hero data models. This is an independent implementation; it
 * does not copy proprietary XF code or GPL-3.0 source files.
 *
 * Requires explicit season pool data and fresh observations for every player.
 * Missing scouting is never treated as an empty board.
 */
object SharedPoolTracker {
    data class PoolProfile(val seasonId: String, val copiesPerChampionByCost: Map<Int, Int>, val championIdsByCost: Map<Int, Set<String>>, val unlockableChampionIds: Set<String> = emptySet()) {
        init {
            require(seasonId.isNotBlank())
            require(copiesPerChampionByCost.keys.all { it in 1..7 } && copiesPerChampionByCost.values.all { it > 0 })
            require(championIdsByCost.keys.all { it in 1..7 })
            require(championIdsByCost.values.flatten().all { it.isNotBlank() })
            require(championIdsByCost.values.flatten().distinct().size == championIdsByCost.values.sumOf { it.size })
            require(unlockableChampionIds.all { id -> championIdsByCost.values.any { id in it } })
        }
        fun costOf(id: String): Int? = championIdsByCost.entries.firstOrNull { id in it.value }?.key
        fun initialCopies(id: String): Int? = costOf(id)?.let { copiesPerChampionByCost[it] }
        fun initialTierPool(cost: Int): Int? = championIdsByCost[cost]?.size?.let { count -> copiesPerChampionByCost[cost]?.let { count * it } }
    }
    data class SeenUnit(val championId: String, val starLevel: Int, val confidence: Float) {
        init { require(championId.isNotBlank()); require(starLevel in 1..3); require(confidence in 0f..1f) }
        val copyCount: Int get() = when (starLevel) { 1 -> 1; 2 -> 3; else -> 9 }
    }
    data class PlayerSight(val playerId: String, val capturedAtMs: Long, val isComplete: Boolean, val units: List<SeenUnit>, val observationConfidence: Float = 1f) {
        init { require(playerId.isNotBlank()); require(capturedAtMs >= 0L); require(observationConfidence in 0f..1f) }
    }
    data class ShopSight(val capturedAtMs: Long, val isComplete: Boolean, val units: List<SeenUnit>, val observationConfidence: Float = 1f) { init { require(capturedAtMs >= 0L); require(observationConfidence in 0f..1f) } }
    data class CostOdds(val oddsByCost: Map<Int, Float>) {
        init { require(oddsByCost.keys.all { it in 1..7 } && oddsByCost.values.all { it in 0f..1f }) }
    }
    data class Prediction(val championId: String, val cost: Int, val initialCopies: Int, val observedCopies: Int, val remainingCopies: Int, val remainingTierPool: Int, val chancePerShopSlot: Float, val chanceAtLeastOneInFiveSlots: Float, val confidence: Float)
    data class Result(val seasonId: String, val predictions: List<Prediction>, val unknownPlayers: List<String>, val isComplete: Boolean, val explanation: String, val confirmedObservedCopies: Map<String, Int> = emptyMap(), val maximumPossibleRemainingCopies: Map<String, Int> = emptyMap())

    /** allPlayerIds includes local player and every opponent; latest sight replaces previous sight. */
    fun predict(profile: PoolProfile, allPlayerIds: Set<String>, playerSights: List<PlayerSight>, shopSight: ShopSight?, levelOdds: CostOdds?, targetChampionIds: Set<String>, nowMs: Long, maxAgeMs: Long = 15000L, minConfidence: Float = 0.85f, availableChampionIds: Set<String>? = null): Result {
        require(nowMs >= 0L && maxAgeMs > 0L && minConfidence in 0f..1f)
        require(allPlayerIds.isNotEmpty()) { "allPlayerIds must include the local player" }
        val latest = playerSights.filter { it.playerId in allPlayerIds && it.capturedAtMs <= nowMs }.groupBy { it.playerId }.mapValues { (_, rows) -> rows.maxByOrNull { it.capturedAtMs }!! }
        val unknown = allPlayerIds.filter { id ->
            val sight = latest[id]
            sight == null || !sight.isComplete || nowMs - sight.capturedAtMs > maxAgeMs || sight.observationConfidence < minConfidence || sight.units.any { it.confidence < minConfidence }
        }.sorted()
        val shopFresh = shopSight != null && shopSight.isComplete && shopSight.capturedAtMs <= nowMs && nowMs - shopSight.capturedAtMs <= maxAgeMs && shopSight.observationConfidence >= minConfidence && shopSight.units.all { it.confidence >= minConfidence }
        val allChampionIds = profile.championIdsByCost.values.flatten().toSet()
        val unlockStateMissing = profile.unlockableChampionIds.isNotEmpty() && availableChampionIds == null
        val activeIds = availableChampionIds ?: allChampionIds
        require(activeIds.all { it in allChampionIds }) { "availableChampionIds contains an unknown champion" }
        require((allChampionIds - profile.unlockableChampionIds).all { it in activeIds }) { "Always-available champions cannot be omitted" }

        // Count only fresh, high-confidence sightings. Partial sightings still
        // contribute confirmed holdings, but never justify an exact probability.
        val seen = mutableMapOf<String, Int>()
        latest.values.filter { nowMs - it.capturedAtMs <= maxAgeMs }.forEach { sight ->
            sight.units.filter { it.confidence >= minConfidence }.forEach { u -> seen[u.championId] = (seen[u.championId] ?: 0) + u.copyCount }
        }
        if (shopSight != null && shopSight.capturedAtMs <= nowMs && nowMs - shopSight.capturedAtMs <= maxAgeMs) {
            shopSight.units.filter { it.confidence >= minConfidence }.forEach { u -> seen[u.championId] = (seen[u.championId] ?: 0) + u.copyCount }
        }
        val confirmed = targetChampionIds.mapNotNull { id -> profile.initialCopies(id)?.let { initial -> id to (seen[id] ?: 0).coerceAtMost(initial) } }.toMap()
        val maxRemaining = targetChampionIds.mapNotNull { id -> profile.initialCopies(id)?.let { initial -> id to (initial - (seen[id] ?: 0)).coerceAtLeast(0) } }.toMap()

        val missingTargetCosts = targetChampionIds.mapNotNull { id ->
            val cost = profile.costOf(id) ?: return@mapNotNull null
            if (id in activeIds && levelOdds?.oddsByCost?.containsKey(cost) != true) cost else null
        }.toSet()
        if (unknown.isNotEmpty() || !shopFresh || levelOdds == null || missingTargetCosts.isNotEmpty() || unlockStateMissing) {
            val missing = mutableListOf<String>()
            if (unknown.isNotEmpty()) missing.add("未完整侦察玩家 " + unknown.joinToString("、"))
            if (!shopFresh) missing.add("本轮商店识别不完整或已过期")
            if (levelOdds == null) missing.add("缺少当前等级商店概率")
            if (missingTargetCosts.isNotEmpty()) missing.add("缺少目标弈子费用档位概率：" + missingTargetCosts.sorted().joinToString("、"))
            if (unlockStateMissing) missing.add("缺少本局解锁弈子状态")
            return Result(profile.seasonId, emptyList(), unknown, false, "精确概率暂不可用：" + missing.joinToString("；") + "。已显示的持有量仅为确认下限，剩余张数仅为理论上限。", confirmed, maxRemaining)
        }
        val predictions = targetChampionIds.mapNotNull { id ->
            val cost = profile.costOf(id) ?: return@mapNotNull null
            val initial = profile.initialCopies(id) ?: return@mapNotNull null
            if (id !in activeIds) return@mapNotNull null
            val tierUnits = profile.championIdsByCost[cost].orEmpty().filter { it in activeIds }
            val tierInitial = profile.copiesPerChampionByCost[cost]?.let { it * tierUnits.size } ?: return@mapNotNull null
            val observedTier = tierUnits.sumOf { seen[it] ?: 0 }
            val tierRemaining = (tierInitial - observedTier).coerceAtLeast(0)
            val observed = seen[id] ?: 0
            val remaining = (initial - observed).coerceAtLeast(0)
            val tierOdds = levelOdds.oddsByCost[cost] ?: 0f
            val perSlot = if (tierRemaining == 0) 0f else (tierOdds * remaining.toFloat() / tierRemaining).coerceIn(0f, 1f)
            // The five shop slots draw champions without replacement within a cost tier.
            // First model how many slots roll this cost, then use the hypergeometric
            // probability of avoiding this champion in those draws.
            val five = chanceAtLeastOneInFive(tierOdds.toDouble(), remaining, tierRemaining)
            val inputConfidence = (latest.values.map { it.observationConfidence } + listOfNotNull(shopSight?.observationConfidence) + latest.values.flatMap { it.units }.map { it.confidence } + shopSight!!.units.map { it.confidence }).minOrNull() ?: 1f
            Prediction(id, cost, initial, observed, remaining, tierRemaining, perSlot, five, inputConfidence)
        }.sortedWith(compareByDescending<Prediction> { it.chanceAtLeastOneInFiveSlots }.thenBy { it.cost }.thenBy { it.championId })
        return Result(profile.seasonId, predictions, emptyList(), true, "按本局已解锁卡池、所有玩家棋盘/备战席与当前商店估算；概率为近似值。", confirmed, maxRemaining)
    }
    private fun chanceAtLeastOneInFive(costOdds: Double, targetCopies: Int, tierCopies: Int): Float {
        if (targetCopies <= 0 || tierCopies <= 0 || costOdds <= 0.0) return 0f
        if (targetCopies >= tierCopies && costOdds >= 1.0) return 1f
        val nonTargetCopies = (tierCopies - targetCopies).coerceAtLeast(0)
        var probabilityNoHit = 0.0
        for (drawsOfCost in 0..5) {
            val costCountProbability = combination(5, drawsOfCost) *
                costOdds.pow(drawsOfCost) * (1.0 - costOdds).pow(5 - drawsOfCost)
            val noTargetProbability = if (drawsOfCost > nonTargetCopies || drawsOfCost > tierCopies) {
                0.0
            } else {
                var probability = 1.0
                repeat(drawsOfCost) { index ->
                    probability *= (nonTargetCopies - index).toDouble() / (tierCopies - index).toDouble()
                }
                probability
            }
            probabilityNoHit += costCountProbability * noTargetProbability
        }
        return (1.0 - probabilityNoHit).coerceIn(0.0, 1.0).toFloat()
    }

    private fun combination(n: Int, k: Int): Double {
        if (k < 0 || k > n) return 0.0
        val count = minOf(k, n - k)
        var value = 1.0
        for (i in 1..count) value = value * (n - count + i) / i
        return value
    }

    private fun Double.pow(n: Int): Double { var v = 1.0; repeat(n) { v *= this }; return v }
}