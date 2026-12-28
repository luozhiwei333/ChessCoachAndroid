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
    /** Returns null when the board is absent, stale, or not confidently identified. */
    fun evaluateObservation(
        observation: com.chesscoach.automation.agent.GameObservation,
        emblemTraitNames: Set<String>,
        champions: ChampionCatalog,
        traits: TraitCatalog,
        minimumConfidence: Float = 0.90f
    ): BoardSynergyResult? {
        require(minimumConfidence in 0f..1f)
        if (observation.screenState != com.chesscoach.automation.agent.GameScreenState.IN_GAME ||
            observation.board.isEmpty()
        ) return null
        val knownChampionIds = champions.entries.map { it.id }.toSet()
        val championIds = mutableListOf<String>()
        for (unit in observation.board) {
            // Bench units do not contribute to active traits. If location is unknown,
            // do not silently count a bench unit as deployed on the board.
            if (unit.benchIndex != null) continue
            if (unit.boardPosition == null) return null
            val recognized = unit.championId ?: return null
            val id = recognized.value?.takeIf { it.isNotBlank() } ?: return null
            if (recognized.frameId != observation.frame.frameId ||
                recognized.confidence < minimumConfidence ||
                id !in knownChampionIds
            ) return null
            championIds.add(id)
        }
        if (championIds.isEmpty()) return null
        return evaluate(championIds, emblemTraitNames, champions, traits)
    }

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
