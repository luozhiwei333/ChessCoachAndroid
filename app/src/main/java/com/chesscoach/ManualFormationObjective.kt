package com.chesscoach

/**
 * A deliberately synthetic/manual geometric objective for offline scenarios.
 * All preferences/weights are caller supplied, not assumed S19 stats or targeting.
 * A battle surrogate may later replace this evaluator without touching search.
 */
internal class ManualFormationObjective(
    expectedIds: Set<String>,
    preferences: List<CellPreference>,
    distances: List<DistancePreference>
) : OfflinePositioningSearch.Evaluator {
    data class CellPreference(val unitId: String, val preferred: Set<BoardPosition>, val reward: Double)
    data class DistancePreference(val first: String,val second: String,val minimum: Int,val maximum: Int,val penaltyPerHex: Double)

    private val ids=expectedIds.toSet()
    private val cells=preferences.map { it.copy(preferred=it.preferred.toSet()) }
    private val pairs=distances.toList()

    private fun cellValid(p: BoardPosition)=p.row in 0..3 && p.column in 0..6
    init {
        require(ids.isNotEmpty() && ids.size<=28 && ids.all { it.isNotBlank() })
        require(cells.all { it.unitId in ids && it.preferred.isNotEmpty() &&
            it.preferred.all(::cellValid) && it.reward.isFinite() && it.reward in 0.0..100.0 })
        require(pairs.all { it.first in ids && it.second in ids && it.first!=it.second &&
            it.minimum in 0..10 && it.maximum in it.minimum..10 &&
            it.penaltyPerHex.isFinite() && it.penaltyPerHex in 0.0..100.0 })
    }

    override fun score(units: List<OfflinePositioningSearch.Placement>): Double? {
        if (units.size!=ids.size || units.map { it.instanceId }.toSet()!=ids ||
            units.any { !cellValid(it.cell) } || units.map { it.cell }.distinct().size!=ids.size) return null
        val assigned=units.associate { it.instanceId to it.cell }
        var result=0.0
        for (pref in cells) if (assigned.getValue(pref.unitId) in pref.preferred) result+=pref.reward
        for (pair in pairs) {
            val distance=OfflinePositioningSearch.distance(assigned.getValue(pair.first),assigned.getValue(pair.second))
            val violation=maxOf(pair.minimum-distance,distance-pair.maximum,0)
            result-=violation*pair.penaltyPerHex
        }
        return result.takeIf { it.isFinite() }
    }
}
