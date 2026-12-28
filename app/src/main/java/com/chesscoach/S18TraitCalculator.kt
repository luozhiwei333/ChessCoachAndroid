package com.chesscoach

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Deterministic S18 synergy calculation.
 *
 * Data source: zhansan379/jcc_s18 (MIT), CN S18 dataset extracted 2026-11-02.
 * Only units on the player's board count. Bench units are deliberately excluded.
 * Emblems/other verified effects can be passed as explicit bonus counts.
 */
data class TraitObservation(
    val traitId: String,
    val displayName: String,
    val unitCount: Int,
    val activeBreakpoint: Int?,
    val nextBreakpoint: Int?
)

data class TraitCalculationResult(
    val traits: List<TraitObservation>,
    val unknownUnitIds: List<String>
)

class S18TraitCalculator(
    private val unitTraits: Map<String, List<String>>,
    private val traitBreakpoints: Map<String, List<Int>>
) {
    companion object {
        const val DATA_VERSION = "CN-S18-2026-11-02"

        fun fromAssets(context: Context): S18TraitCalculator {
            val heroText = context.assets.open("s18/HeroData.json")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val traitText = context.assets.open("s18/traits.json")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }

            val heroes = JSONArray(heroText)
            val unitTraits = linkedMapOf<String, List<String>>()
            for (i in 0 until heroes.length()) {
                val hero = heroes.getJSONObject(i)
                val name = hero.optString("HeroName").trim()
                if (name.isEmpty()) continue
                val names = mutableListOf<String>()
                appendStrings(hero.optJSONArray("Profession"), names)
                appendStrings(hero.optJSONArray("Peculiarity"), names)
                unitTraits[name] = names.distinct()
            }

            val root = JSONObject(traitText)
            val rows = root.optJSONArray("traits") ?: JSONArray()
            val breakpoints = linkedMapOf<String, List<Int>>()
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val name = row.optString("name").trim()
                if (name.isEmpty()) continue
                val points = mutableListOf<Int>()
                val bp = row.optJSONArray("breakpoints") ?: JSONArray()
                for (j in 0 until bp.length()) {
                    val value = bp.getJSONObject(j).optInt("unitCount", 0)
                    if (value > 0) points += value
                }
                breakpoints[name] = points.distinct().sorted()
            }
            return S18TraitCalculator(unitTraits, breakpoints)
        }

        private fun appendStrings(array: JSONArray?, out: MutableList<String>) {
            if (array == null) return
            for (i in 0 until array.length()) {
                val value = array.optString(i).trim()
                if (value.isNotEmpty()) out += value
            }
        }
    }

    fun calculate(
        boardUnits: List<UnitObservation>,
        verifiedBonusCounts: Map<String, Int> = emptyMap()
    ): TraitCalculationResult {
        val counts = linkedMapOf<String, Int>()
        val unknown = linkedSetOf<String>()

        boardUnits.asSequence().filter { it.isOnBoard }.forEach { unit ->
            val traits = unitTraits[unit.unitId]
            if (traits == null) {
                unknown += unit.unitId
            } else {
                traits.forEach { trait -> counts[trait] = (counts[trait] ?: 0) + 1 }
            }
        }

        verifiedBonusCounts.forEach { (trait, amount) ->
            if (amount > 0) counts[trait] = (counts[trait] ?: 0) + amount
        }

        val result = counts.map { (name, count) ->
            val thresholds = traitBreakpoints[name].orEmpty().sorted()
            TraitObservation(
                traitId = name,
                displayName = name,
                unitCount = count,
                activeBreakpoint = thresholds.filter { it <= count }.maxOrNull(),
                nextBreakpoint = thresholds.firstOrNull { it > count }
            )
        }.sortedWith(compareByDescending<TraitObservation> { it.unitCount }.thenBy { it.displayName })

        return TraitCalculationResult(result, unknown.toList())
    }
}
