package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChampionPortraitMatcherTest {
    private fun image(seed: Int): ChampionPortraitMatcher.ImageData {
        val w = 64
        val h = 64
        val pixels = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val v = ((x * (seed + 3) + y * (seed + 7) + x * y * (seed + 1)) % 220) + 20
            pixels[y * w + x] = (0xff shl 24) or (v shl 16) or
                (((v * (seed + 2)) % 256) shl 8) or ((v * (seed + 5)) % 256)
        }
        return ChampionPortraitMatcher.ImageData(w, h, pixels)
    }

    @Test fun identicalPortraitMatches() {
        val source = image(2)
        val template = ChampionPortraitMatcher.createTemplate("unit_a", "弈子甲", source, 2)!!
        val result = ChampionPortraitMatcher.match(source, listOf(template), expectedStarLevel = 2)
        assertTrue(result.reliable)
        assertEquals("unit_a", result.best?.championId)
        assertTrue(result.best!!.score > 0.99f)
    }


    @Test fun differentPortraitsKeepSeparateSimilarityScores() {
        val first = image(2)
        val second = image(3)
        val templates = listOf(
            ChampionPortraitMatcher.createTemplate("unit_a", "弈子甲", first, 1)!!,
            ChampionPortraitMatcher.createTemplate("unit_b", "弈子乙", second, 1)!!
        )
        val result = ChampionPortraitMatcher.match(first, templates, expectedStarLevel = 1)
        assertEquals("unit_a", result.best?.championId)
        assertTrue(result.best!!.score > 0.99f)
        assertTrue(result.gap >= ChampionPortraitMatcher.DEFAULT_MIN_GAP)
        assertTrue(result.reliable)
    }

    @Test fun identicalTemplatesForDifferentIdsAreRejectedAsAmbiguous() {
        val source = image(3)
        val templates = listOf(
            ChampionPortraitMatcher.createTemplate("unit_a", "弈子甲", source, 1)!!,
            ChampionPortraitMatcher.createTemplate("unit_b", "弈子乙", source, 1)!!
        )
        val result = ChampionPortraitMatcher.match(source, templates, expectedStarLevel = 1)
        assertFalse(result.reliable)
        assertTrue(result.gap < ChampionPortraitMatcher.DEFAULT_MIN_GAP)
    }

    @Test fun rejectsWrongStarAndMissingTemplateSet() {
        val source = image(4)
        val template = ChampionPortraitMatcher.createTemplate("unit_a", "弈子甲", source, 1)!!
        val wrongStar = ChampionPortraitMatcher.match(source, listOf(template), expectedStarLevel = 3)
        assertFalse(wrongStar.reliable)
        assertTrue(wrongStar.reason!!.contains("星级"))
        assertFalse(ChampionPortraitMatcher.match(source, emptyList()).reliable)
    }


    private fun smoothImage(seed: Int, shiftX: Int = 0): ChampionPortraitMatcher.ImageData {
        val w = 96
        val h = 96
        val pixels = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val sx = x - shiftX
            val r = (120 + 70 * kotlin.math.sin((sx + seed * 4) / 9.0) +
                45 * kotlin.math.cos((y + seed * 3) / 13.0) +
                15 * kotlin.math.sin((sx + y) / 17.0)).toInt().coerceIn(0, 255)
            val g = (120 + 65 * kotlin.math.cos((sx + seed * 2) / 11.0) +
                40 * kotlin.math.sin((y + seed) / 8.0)).toInt().coerceIn(0, 255)
            val b = (100 + 75 * kotlin.math.sin((sx - y + seed * 5) / 14.0))
                .toInt().coerceIn(0, 255)
            pixels[y * w + x] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
        }
        return ChampionPortraitMatcher.ImageData(w, h, pixels)
    }

    @Test fun toleratesSmallHorizontalCaptureJitterWithTheLanczosGaussianDescriptor() {
        val reference = smoothImage(seed = 2)
        val shifted = smoothImage(seed = 2, shiftX = -3)
        val template = ChampionPortraitMatcher.createTemplate("unit_a", "弈子甲", reference, 1)!!
        val result = ChampionPortraitMatcher.match(shifted, listOf(template), expectedStarLevel = 1)
        assertTrue(result.best!!.score >= ChampionPortraitMatcher.DEFAULT_MIN_SCORE)
        assertTrue(result.reliable)
    }

    @Test fun rejectsUniformImage() {
        val uniform = ChampionPortraitMatcher.ImageData(16, 16, IntArray(256) { 0xff777777.toInt() })
        assertEquals(null, ChampionPortraitMatcher.createTemplate("x", "未知", uniform))
    }

    @Test fun requestingOnlyOneCandidateCannotHideAnIdentityTie() {
        val source = image(3)
        val templates = listOf("a", "b").map {
            ChampionPortraitMatcher.createTemplate(it, it, source)!!
        }
        val result = ChampionPortraitMatcher.match(source, templates, topK = 1)
        assertEquals(1, result.candidates.size)
        assertEquals(0f, result.gap, 0.00001f)
        assertFalse(result.reliable)
    }

    @Test fun absentTemplatesAreReportedEvenForAFlatCrop() {
        val crop = ChampionPortraitMatcher.ImageData(16, 16, IntArray(256))
        val result = ChampionPortraitMatcher.match(crop, emptyList())
        assertFalse(result.reliable)
        assertEquals("缺少当前国服赛季棋子模板", result.reason)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidPortraitDimensionsCannotOverflow() {
        ChampionPortraitMatcher.ImageData(65536, 65536, IntArray(0))
    }
}
