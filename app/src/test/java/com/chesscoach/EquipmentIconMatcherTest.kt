package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EquipmentIconMatcherTest {
    @Test
    fun matchesSameTemplateAfterRemovingTwoPixelDarkFrame() {
        val inner = patternedImage(52, 52)
        val framed = IntArray(56 * 56) { 0xff000000.toInt() }
        for (y in 0 until 52) for (x in 0 until 52) {
            framed[(y + 2) * 56 + x + 2] = inner[y * 52 + x]
        }
        val template = EquipmentIconMatcher.createTemplate(
            "item_a", "测试装备", EquipmentIconMatcher.ImageData(52, 52, inner)
        )!!
        val result = EquipmentIconMatcher.match(
            EquipmentIconMatcher.ImageData(56, 56, framed), listOf(template)
        )
        assertTrue(result.reliable)
        assertEquals("item_a", result.best!!.id)
        assertTrue(result.best!!.score >= EquipmentIconMatcher.DEFAULT_MIN_SCORE)
    }

    @Test
    fun rejectsAmbiguousDuplicateTemplates() {
        val pixels = patternedImage(56, 56)
        val image = EquipmentIconMatcher.ImageData(56, 56, pixels)
        val a = EquipmentIconMatcher.createTemplate("a", "装备甲", image)!!
        val b = EquipmentIconMatcher.createTemplate("b", "装备乙", image)!!
        val result = EquipmentIconMatcher.match(image, listOf(a, b))
        assertFalse(result.reliable)
        assertTrue(result.gap < EquipmentIconMatcher.DEFAULT_MIN_GAP)
    }

    @Test
    fun rejectsDissimilarEquipmentTemplate() {
        val query = EquipmentIconMatcher.ImageData(56, 56, patternedImage(56, 56))
        val different = EquipmentIconMatcher.ImageData(56, 56, IntArray(56 * 56) { index ->
            val x = index % 56
            val y = index / 56
            if ((x + y) % 2 == 0) 0xffeeeeee.toInt() else 0xff111111.toInt()
        })
        val template = EquipmentIconMatcher.createTemplate("other", "其他", different)!!
        val result = EquipmentIconMatcher.match(query, listOf(template))
        assertFalse(result.reliable)
    }

    private fun patternedImage(width: Int, height: Int): IntArray {
        return IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            when {
                x < width / 3 && y < height / 2 -> 0xffd42c38.toInt()
                x >= width * 2 / 3 && y < height / 2 -> 0xff267bd0.toInt()
                x < width / 2 -> 0xffd6b52c.toInt()
                else -> 0xff373b46.toInt()
            }
        }
    }
}
