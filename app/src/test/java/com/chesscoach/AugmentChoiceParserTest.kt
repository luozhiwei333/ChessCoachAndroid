package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class AugmentChoiceParserTest {
    private val aliases = mapOf("经济类强化" to "econ_1", "战力类强化" to "combat_1", "装备类强化" to "item_1")

    @Test fun recognizesThreeCataloguedChoicesAcrossResolution() {
        val lines = listOf(OcrLine("经济类强化",100,100,260,130,.99f), OcrLine("获得金币和利息收益",100,140,300,180,.98f), OcrLine("战力类强化",510,100,680,130,.96f), OcrLine("提升队伍伤害",510,140,700,180,.99f), OcrLine("装备类强化",950,100,1110,130,.97f))
        val result = AugmentChoiceParser.parse(lines,1280,aliases)
        assertTrue(result.complete)
        assertEquals(listOf("econ_1","combat_1","item_1"),result.choices.map { it.augmentId })
        assertEquals(listOf(0,1,2),result.choices.map { it.slot })
    }

    @Test fun refusesIncompleteOrLowConfidenceChoices() {
        val lines = listOf(OcrLine("经济类强化",100,100,260,130,.99f), OcrLine("战力类强化",510,100,680,130,.96f), OcrLine("装备类强化",950,100,1110,130,.40f))
        val result = AugmentChoiceParser.parse(lines,1280,aliases)
        assertFalse(result.complete); assertNotNull(result.reason)
    }

    @Test fun refusesMultipleNamesInsideOneCardRegion() {
        val lines = listOf(OcrLine("经济类强化",100,100,260,130,.99f), OcrLine("战力类强化",150,140,300,180,.96f), OcrLine("装备类强化",510,100,680,130,.97f))
        val result = AugmentChoiceParser.parse(lines,1280,aliases)
        assertFalse(result.complete); assertTrue(result.reason!!.contains("多个符文名称"))
    }

    @Test fun matchesCardTitleSplitAcrossMultipleOcrLines() {
        val lines = listOf(
            OcrLine("经济", 100, 100, 170, 125, .98f),
            OcrLine("类强化", 100, 128, 220, 154, .97f),
            OcrLine("战力类强化", 510, 100, 680, 130, .96f),
            OcrLine("装备类强化", 950, 100, 1110, 130, .97f)
        )
        val result = AugmentChoiceParser.parse(lines, 1280, aliases)
        assertTrue(result.complete)
        assertEquals("econ_1", result.choices[0].augmentId)
    }

    @Test fun refusesTwoDifferentCatalogNamesAcrossLinesInOneCard() {
        val lines = listOf(
            OcrLine("经济类", 100, 100, 220, 125, .98f),
            OcrLine("强化 战力类强化", 100, 128, 280, 154, .97f),
            OcrLine("装备类强化", 950, 100, 1110, 130, .97f)
        )
        val result = AugmentChoiceParser.parse(lines, 1280, aliases)
        assertFalse(result.complete)
        assertTrue(result.reason!!.contains("多个符文名称"))
    }

    @Test fun doesNotInventChoicesWhenSeasonCatalogIsMissing() {
        val result = AugmentChoiceParser.parse(listOf(OcrLine("经济类强化",100,100,260,130,.99f)),1280,emptyMap())
        assertFalse(result.complete); assertTrue(result.choices.isEmpty())
    }
    @Test fun keepsCardSlotsWhenBitmapIsScaledTwoTimes() {
        val lines = listOf(
            OcrLine("经济类强化", 200, 200, 520, 260, .99f),
            OcrLine("战力类强化", 1020, 200, 1360, 260, .96f),
            OcrLine("装备类强化", 1900, 200, 2220, 260, .97f)
        )
        val result = AugmentChoiceParser.parse(lines, 2560, aliases)
        assertTrue(result.complete)
        assertEquals(listOf(0, 1, 2), result.choices.map { it.slot })
    }

    @Test fun visualMatcherCanRecoverOneMissingTextSlot() {
        val lines = listOf(
            OcrLine("经济类强化", 100, 100, 260, 130, .99f),
            OcrLine("装备类强化", 950, 100, 1110, 130, .97f)
        )
        val mask = BooleanArray(64 * 64).also { m ->
            for (y in 12 until 48) for (x in 20 until 42) m[y * 64 + x] = true
        }
        val visual = AugmentIconMatcher.match(
            mask,
            listOf(AugmentIconMatcher.Template("combat_1", "战力类强化", mask.copyOf()))
        )
        val result = AugmentChoiceParser.parseWithVisualFallback(
            lines, 1280, aliases, mapOf(1 to visual)
        )
        assertTrue(result.complete)
        assertEquals(listOf("econ_1", "combat_1", "item_1"), result.choices.map { it.augmentId })
    }

    @Test fun visualFallbackRejectsTextIconConflict() {
        val lines = listOf(
            OcrLine("经济类强化", 100, 100, 260, 130, .99f),
            OcrLine("战力类强化", 510, 100, 680, 130, .96f),
            OcrLine("装备类强化", 950, 100, 1110, 130, .97f)
        )
        val mask = BooleanArray(64 * 64).also { m ->
            for (y in 12 until 48) for (x in 20 until 42) m[y * 64 + x] = true
        }
        val visual = AugmentIconMatcher.match(
            mask,
            listOf(AugmentIconMatcher.Template("econ_1", "经济类强化", mask.copyOf()))
        )
        val result = AugmentChoiceParser.parseWithVisualFallback(
            lines, 1280, aliases, mapOf(1 to visual)
        )
        assertFalse(result.complete)
        assertTrue(result.reason!!.contains("冲突"))
    }

    @Test fun unreliableVisualCandidateCannotFillMissingSlot() {
        val lines = listOf(
            OcrLine("经济类强化", 100, 100, 260, 130, .99f),
            OcrLine("装备类强化", 950, 100, 1110, 130, .97f)
        )
        val blank = BooleanArray(64 * 64)
        val visual = AugmentIconMatcher.match(
            blank,
            listOf(AugmentIconMatcher.Template("combat_1", "战力类强化", blank.copyOf()))
        )
        val result = AugmentChoiceParser.parseWithVisualFallback(
            lines, 1280, aliases, mapOf(1 to visual)
        )
        assertFalse(result.complete)
        assertEquals(2, result.choices.size)
    }

}
