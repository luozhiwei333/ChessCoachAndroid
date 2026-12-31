package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardVisionAnalyzerTest {
    private fun frame(width: Int, height: Int): IntArray = IntArray(width * height) { index ->
        val x = index % width
        val y = index / width
        val r = (x * 17 + y * 3) % 256
        val g = (x * 7 + y * 19) % 256
        val b = (x * 11 + y * 13) % 256
        (0xff shl 24) or (r shl 16) or (g shl 8) or b
    }

    @Test fun normalizedCropUsesActualFrameDimensionsAndPreservesPixels() {
        val width = 100
        val height = 60
        val pixels = frame(width, height)
        val crop = BoardVisionAnalyzer.crop(width, height, pixels,
            BoardUnitVision.NormalizedBox(0.2f, 0.25f, 0.5f, 0.75f))
        assertNotNull(crop)
        assertEquals(30, crop!!.width)
        assertEquals(30, crop.height)
        assertEquals(pixels[15 * width + 20], crop.argb[0])
        assertEquals(pixels[44 * width + 49], crop.argb.last())
    }

    @Test fun rejectsInvalidCropBoxes() {
        val pixels = frame(20, 20)
        assertEquals(null, BoardVisionAnalyzer.crop(20, 20, pixels,
            BoardUnitVision.NormalizedBox(0.8f, 0.2f, 0.2f, 0.9f)))
        assertEquals(null, BoardVisionAnalyzer.crop(20, 20, pixels,
            BoardUnitVision.NormalizedBox(-0.1f, 0.2f, 0.5f, 0.9f)))
    }

    @Test fun runsPortraitAndEquipmentMatchersEndToEndWithSuppliedTemplates() {
        val width = 128
        val height = 96
        val pixels = frame(width, height)
        val unit = BoardUnitVision.UnitCandidate(
            left = 0.40f, top = 0.40f, right = 0.55f, bottom = 0.42f,
            starLevel = 1, area = BoardUnitVision.Area.UNKNOWN, confidence = 0.8f,
            equipmentBoxes = listOf(BoardUnitVision.EquipmentBoxCandidate(0.42f, 0.50f, 0.50f, 0.62f))
        )
        val portraitBounds = BoardUnitVision.portraitCropBounds(unit, width, height)!!
        val portraitCrop = BoardVisionAnalyzer.crop(width, height, pixels, portraitBounds)!!
        val itemBox = unit.equipmentBoxes.single()
        val itemCrop = BoardVisionAnalyzer.crop(width, height, pixels,
            BoardUnitVision.NormalizedBox(itemBox.left, itemBox.top, itemBox.right, itemBox.bottom))!!
        val championTemplate = ChampionPortraitMatcher.createTemplate(
            "jcc_s19_unit_a", "测试弈子", portraitCrop.championImage(), 1)!!
        val equipmentTemplate = EquipmentIconMatcher.createTemplate(
            "jcc_s19_item_a", "测试装备", itemCrop.equipmentImage())!!
        val result = BoardVisionAnalyzer.analyze(width, height, pixels, listOf(unit),
            listOf(championTemplate), listOf(equipmentTemplate)).single()
        assertTrue(result.champion.reliable)
        assertEquals("jcc_s19_unit_a", result.champion.best?.championId)
        assertEquals(1, result.equipment.size)
        assertTrue(result.equipment.single().result.reliable)
        assertEquals("jcc_s19_item_a", result.equipment.single().result.best?.id)
    }

    @Test fun failsClosedWhenS19TemplatesAreMissing() {
        val width = 128
        val height = 96
        val unit = BoardUnitVision.UnitCandidate(0.40f, 0.40f, 0.55f, 0.42f, null,
            BoardUnitVision.Area.UNKNOWN, 0.8f,
            listOf(BoardUnitVision.EquipmentBoxCandidate(0.42f, 0.50f, 0.50f, 0.62f)))
        val result = BoardVisionAnalyzer.analyze(width, height, frame(width, height),
            listOf(unit), emptyList(), emptyList()).single()
        assertFalse(result.champion.reliable)
        assertTrue(result.champion.reason!!.contains("模板"))
        assertFalse(result.equipment.single().result.reliable)
        assertTrue(result.equipment.single().result.reason!!.contains("模板"))
    }

    @Test fun clippedBodyDoesNotBecomeReliableEvenWithAnIdenticalFragmentTemplate() {
        val width = 128; val height = 96; val pixels = frame(width, height)
        val unit = BoardUnitVision.UnitCandidate(0.40f, 0.90f, 0.55f, 0.92f, 1,
            BoardUnitVision.Area.UNKNOWN, 0.8f)
        val oldCrop = BoardVisionAnalyzer.crop(width, height, pixels,
            BoardUnitVision.NormalizedBox(49f/width, 84f/height, 72f/width, 1f))!!
        val template = ChampionPortraitMatcher.createTemplate("fragment", "测试片段", oldCrop.championImage(), 1)!!
        val result = BoardVisionAnalyzer.analyze(width, height, pixels, listOf(unit), listOf(template), emptyList()).single()
        assertEquals(unit, result.geometry)
        assertFalse(result.champion.reliable)
        assertEquals(null, result.champion.best)
    }
}
