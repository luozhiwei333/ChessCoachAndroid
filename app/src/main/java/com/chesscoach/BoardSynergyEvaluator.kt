package com.chesscoach

data class ActiveTraitState(
    val traitId: String,
    val name: String,
    val count: Int,
    val activeBreakpoint: Int?,
    val nextBreakpoint: Int?,
    val unique: Boolean
)

data class BoardSynergyResult(
    val activeTraits: List<ActiveTraitState>,
    val nonUniqueActiveCount: Int,
    val missingNonUniqueTraitsToThreshold: Int,
    val meetsNineNonUniqueTraitThreshold: Boolean
)

/** Deterministic S19 trait counter. It does not infer board identities or claim game unlock state. */
object BoardSynergyEvaluator {
    fun evaluate(
        championIds: List<String>,
        emblemTraitNames: Set<String>,
        champions: ChampionCatalog,
        traits: TraitCatalog
    ): BoardSynergyResult {
        val knownChampionIds = champions.entries.map { it.id }.toSet()
        require(championIds.all { it in knownChampionIds }) { "board_contains_unknown_champion_id" }
        val traitsByName = traits.entries.associateBy { it.name }
        require(emblemTraitNames.all { name -> traitsByName[name]?.hasEmblem == true }) {
            "unknown_or_non_emblem_trait"
        }

        val active = traits.entries.mapNotNull { trait ->
            val count = trait.members.sumOf { member -> championIds.count { it == member.championId } } +
                if (trait.name in emblemTraitNames) 1 else 0
            if (count == 0) return@mapNotNull null
            val breakpoint = trait.breakpoints.filter { it <= count }.maxOrNull()
            val next = trait.breakpoints.firstOrNull { it > count }
            ActiveTraitState(trait.id, trait.name, count, breakpoint, next, trait.unique)
        }.sortedWith(
            compareBy<ActiveTraitState> { it.unique }
                .thenByDescending { it.activeBreakpoint ?: 0 }
                .thenBy { it.name }
        )
        val nonUniqueCount = active.count { !it.unique && it.activeBreakpoint != null }
        val missing = (9 - nonUniqueCount).coerceAtLeast(0)
        return BoardSynergyResult(active, nonUniqueCount, missing, nonUniqueCount >= 9)
    }
}
