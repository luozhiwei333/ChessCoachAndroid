package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AugmentIconMatcherTest {
    @Test
    fun scaleNormalizesSameShapeAtDifferentSizes() {
        val small = BooleanArray(32 * 32)
        for (y in 8 until 24) for (x in 12 until 20) small[y * 32 + x] = true
        val large = BooleanArray(64 * 64)
        for (y in 16 until 48) for (x in 24 until 40) large[y * 64 + x] = true
        val a = AugmentIconMatcher.normalize(small, 32, 32)!!
        val b = AugmentIconMatcher.normalize(large, 64, 64)!!
        assertTrue(AugmentIconMatcher.shiftedIou(a, b) >= 0.98f)
    }

    @Test
    fun smallTranslationIsToleratedLikeUpstreamMatcher() {
        val a = BooleanArray(64 * 64)
        val b = BooleanArray(64 * 64)
        for (y in 12 until 48) for (x in 20 until 42) {
            a[y * 64 + x] = true
            b[(y + 2) * 64 + x - 3] = true
        }
        assertTrue(AugmentIconMatcher.shiftedIou(a, b) >= 0.99f)
    }

    @Test
    fun rejectsAmbiguousTopTwoTemplates() {
        val mask = BooleanArray(64 * 64)
        for (y in 12 until 48) for (x in 20 until 42) mask[y * 64 + x] = true
        val templates = listOf(
            AugmentIconMatcher.Template("a", "符文甲", mask.copyOf()),
            AugmentIconMatcher.Template("b", "符文乙", mask.copyOf())
        )
        val result = AugmentIconMatcher.match(mask, templates)
        assertFalse(result.reliable)
        assertTrue(result.gap < AugmentIconMatcher.DEFAULT_MIN_GAP)
    }

    @Test
    fun rejectsLowScoreInsteadOfGuessing() {
        val query = BooleanArray(64 * 64)
        for (y in 5 until 20) for (x in 5 until 20) query[y * 64 + x] = true
        val template = BooleanArray(64 * 64)
        for (y in 40 until 55) for (x in 40 until 55) template[y * 64 + x] = true
        val result = AugmentIconMatcher.match(
            query,
            listOf(AugmentIconMatcher.Template("t", "候选", template))
        )
        assertFalse(result.reliable)
        assertTrue(result.candidates.first().score < AugmentIconMatcher.DEFAULT_MIN_SCORE)
    }

    @Test
    fun buildsMaskFromGoldPixelsAndRejectsBlankCrop() {
        val pixels = IntArray(32 * 32) { 0xff101020.toInt() }
        for (y in 8 until 24) for (x in 8 until 24) pixels[y * 32 + x] = 0xffe69639.toInt()
        assertNotNull(AugmentIconMatcher.queryMask(32, 32, pixels))
        assertEquals(null, AugmentIconMatcher.queryMask(32, 32, IntArray(32 * 32) { 0xff101020.toInt() }))
    }
}
