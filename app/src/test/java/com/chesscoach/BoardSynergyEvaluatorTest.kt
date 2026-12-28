package com.chesscoach

import com.chesscoach.automation.agent.BoardUnitObservation
import com.chesscoach.automation.agent.FrameDescriptor
import com.chesscoach.automation.agent.GameObservation
import com.chesscoach.automation.agent.GameScreenState
import com.chesscoach.automation.agent.RecognizedValue
import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.*
import java.io.File
import org.junit.Test

class BoardSynergyEvaluatorTest {
    private fun champions() = ChampionCatalogLoader.parse(
        File("src/main/assets/s19_champions_zh_cn.json").readText(Charsets.UTF_8)
    )!!

    private fun traits(champions: ChampionCatalog) = TraitCatalogLoader.parse(
        File("src/main/assets/s19_traits_zh_cn.json").readText(Charsets.UTF_8), champions
    )!!

    @Test fun evaluatesRealS19ChampionTraitMembership() {
        val championCatalog = champions()
        val traitCatalog = traits(championCatalog)
        val target = traitCatalog.entries.first { !it.unique && it.breakpoints.first() == 2 && it.members.size >= 2 }
        val board = target.members.take(2).map { it.championId }.toSet()

        val result = BoardSynergyEvaluator.evaluate(board.toList(), emptySet(), championCatalog, traitCatalog)
        val active = result.activeTraits.firstOrNull { it.traitId == target.id }
        assertNotNull(active)
        assertEquals(2, active!!.count)
        assertEquals(2, active.activeBreakpoint)
        assertTrue(result.nonUniqueActiveCount >= 1)
        assertFalse(result.meetsNineNonUniqueTraitThreshold)
    }

    @Test fun evaluatesOnlyFreshHighConfidenceBoardObservations() {
        val championCatalog = champions()
        val traitCatalog = traits(championCatalog)
        val target = traitCatalog.entries.first { !it.unique && it.breakpoints.first() == 2 && it.members.size >= 2 }
        val ids = target.members.take(2).map { it.championId }
        val frame = FrameDescriptor(1280, 576, 0, 1000L, "board-frame")
        fun observation(confidence: Float, frameId: String = "board-frame") = GameObservation(
            frame, GameScreenState.IN_GAME, null, null, null, null, null,
            emptyList(),
            ids.map { id ->
                BoardUnitObservation(
                    RecognizedValue(id, confidence, "test", frameId),
                    null,
                    NormalizedPoint(0.1f, 0.2f)
                )
            },
            emptyList()
        )
        val result = BoardSynergyEvaluator.evaluateObservation(
            observation(0.99f), emptySet(), championCatalog, traitCatalog
        )
        assertNotNull(result)
        assertTrue(result!!.activeTraits.any { it.name == target.name && it.count == 2 })
        assertNull(
            BoardSynergyEvaluator.evaluateObservation(
                observation(0.55f), emptySet(), championCatalog, traitCatalog
            )
        )
        assertNull(
            BoardSynergyEvaluator.evaluateObservation(
                observation(0.99f, "stale-frame"), emptySet(), championCatalog, traitCatalog
            )
        )
    }

    @Test fun benchUnitsAreNotCountedAsActiveBoardSynergies() {
        val championCatalog = champions()
        val first = championCatalog.entries[0]
        val synthetic = TraitCatalog(
            "19", "19.2d", "zh_CN", "test",
            listOf(
                TraitCatalogEntry("two", "双人羁绊", "职业羁绊", listOf(2), false, false,
                    listOf(TraitMember(first.id, first.name, first.cost)), emptyList())
            )
        )
        val observation = GameObservation(
            FrameDescriptor(1280, 576, 0, 1000L, "bench-frame"),
            GameScreenState.IN_GAME, null, null, null, null, null, emptyList(),
            listOf(
                BoardUnitObservation(
                    RecognizedValue(first.id, 0.99f, "test", "bench-frame"),
                    null,
                    NormalizedPoint(0.1f, 0.2f)
                ),
                BoardUnitObservation(
                    RecognizedValue(first.id, 0.99f, "test", "bench-frame"),
                    null,
                    null,
                    benchIndex = 0
                )
            ),
            emptyList()
        )
        val result = BoardSynergyEvaluator.evaluateObservation(
            observation, emptySet(), championCatalog, synthetic
        )
        assertNotNull(result)
        assertEquals(1, result!!.activeTraits.single().count)
        assertEquals(0, result.nonUniqueActiveCount)
    }

    @Test fun uniqueTraitsDoNotCountTowardNineNonUniqueUnlockRequirement() {
        val championCatalog = champions()
        val first = championCatalog.entries[0]
        val second = championCatalog.entries[1]
        val synthetic = TraitCatalog(
            "19", "19.2d", "zh_CN", "test",
            listOf(
                TraitCatalogEntry("unique", "单人羁绊", "种族羁绊", listOf(1), true, false,
                    listOf(TraitMember(first.id, first.name, first.cost)), emptyList()),
                TraitCatalogEntry("normal", "普通羁绊", "职业羁绊", listOf(2), false, true,
                    listOf(TraitMember(first.id, first.name, first.cost), TraitMember(second.id, second.name, second.cost)), emptyList())
            )
        )
        val result = BoardSynergyEvaluator.evaluate(listOf(first.id), emptySet(), championCatalog, synthetic)
        assertEquals(2, result.activeTraits.size)
        assertTrue(result.activeTraits.any { it.unique })
        assertFalse(result.activeTraits.any { !it.unique && it.activeBreakpoint != null })
        assertEquals(0, result.nonUniqueActiveCount)
        assertEquals(9, result.missingNonUniqueTraitsToThreshold)
        assertFalse(result.meetsNineNonUniqueTraitThreshold)
    }

    @Test fun duplicateCopiesOfOneChampionCountAsSeparateBoardUnits() {
        val championCatalog = champions()
        val first = championCatalog.entries[0]
        val synthetic = TraitCatalog(
            "19", "19.2d", "zh_CN", "test",
            listOf(
                TraitCatalogEntry("two", "双人羁绊", "职业羁绊", listOf(2), false, false,
                    listOf(TraitMember(first.id, first.name, first.cost)), emptyList())
            )
        )
        val result = BoardSynergyEvaluator.evaluate(
            listOf(first.id, first.id), emptySet(), championCatalog, synthetic
        )
        assertEquals(2, result.activeTraits.single().count)
        assertEquals(1, result.nonUniqueActiveCount)
    }

    @Test fun nineNonUniqueActiveTraitsSatisfyTheCatalogPrerequisiteCounter() {
        val championCatalog = champions()
        val first = championCatalog.entries[0]
        val second = championCatalog.entries[1]
        val synthetic = TraitCatalog(
            "19", "19.2d", "zh_CN", "test",
            (1..9).map { index ->
                TraitCatalogEntry(
                    "trait_$index", "羁绊$index", "职业羁绊", listOf(2), false, false,
                    listOf(
                        TraitMember(first.id, first.name, first.cost),
                        TraitMember(second.id, second.name, second.cost)
                    ),
                    emptyList()
                )
            }
        )
        val result = BoardSynergyEvaluator.evaluate(listOf(first.id, second.id), emptySet(), championCatalog, synthetic)
        assertEquals(9, result.nonUniqueActiveCount)
        assertEquals(0, result.missingNonUniqueTraitsToThreshold)
        assertTrue(result.meetsNineNonUniqueTraitThreshold)
    }
}
