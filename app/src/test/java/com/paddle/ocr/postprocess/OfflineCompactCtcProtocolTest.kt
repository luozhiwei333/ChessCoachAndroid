package com.paddle.ocr.postprocess

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.random.Random

class OfflineCompactCtcProtocolTest {
    private val dictionary = listOf("A", "B", "汉", "🛅")
    private val classes = dictionary.size + 1

    private fun compact(dense: FloatArray, batch: Int, steps: Int): Pair<LongArray, FloatArray> {
        val indices = LongArray(batch * steps)
        val probs = FloatArray(batch * steps)
        for (i in indices.indices) {
            var best = 0
            for (c in 1 until classes) {
                if (dense[i * classes + c] > dense[i * classes + best]) best = c
            }
            indices[i] = best.toLong()
            probs[i] = dense[i * classes + best]
        }
        return indices to probs
    }

    private fun decode(
        indices: LongArray,
        probs: FloatArray,
        shape: LongArray = longArrayOf(1L, indices.size.toLong()),
        probShape: LongArray = shape,
        flag: LongArray = longArrayOf(1L),
        flagShape: LongArray = longArrayOf(1L),
        batch: Int = 1,
        expectedClasses: Int = classes,
        chars: List<String> = dictionary,
    ): List<Pair<String, Float>> = OfflineCompactCtcProtocol.decode(
        indices, shape, probs, probShape, flag, flagShape, batch, expectedClasses, chars,
    )

    private fun assertParity(dense: FloatArray, batch: Int, steps: Int) {
        val original = CTCDecoder.decode(dense, longArrayOf(batch.toLong(), steps.toLong(), classes.toLong()), dictionary)
        val (indices, probs) = compact(dense, batch, steps)
        val actual = decode(indices, probs, longArrayOf(batch.toLong(), steps.toLong()), batch = batch)
        assertEquals(original.size, actual.size)
        for (i in original.indices) {
            assertEquals(original[i].first, actual[i].first)
            assertEquals(original[i].second.toRawBits(), actual[i].second.toRawBits())
            for (gate in listOf(.85f, .90f)) {
                assertEquals(original[i].second in gate..1f, actual[i].second in gate..1f)
            }
        }
    }

    @Test fun finiteTieBlankRepeatUnicodeAndThresholdParity() {
        val dense = floatArrayOf(
            0f,.9f,.9f,.1f,.1f, 0f,.85f,0f,0f,0f, 1f,0f,0f,0f,0f,
            0f,.85f,0f,0f,0f, 0f,0f,.9f,0f,0f,
            .85f,.85f,0f,0f,0f, 0f,0f,0f,.85f,0f, 0f,0f,0f,.9f,0f,
            0f,0f,0f,0f,.9f, 1f,0f,0f,0f,0f,
        )
        assertParity(dense, 2, 5)
        val (indices, probs) = compact(dense, 2, 5)
        val decoded = decode(indices, probs, longArrayOf(2,5), batch=2)
        assertEquals("AAB", decoded[0].first)
        assertEquals("汉🛅", decoded[1].first)
        assertParity(FloatArray(classes) { if (it == 0) 1f else -0f }, 1, 1)
    }

    @Test fun deterministicFiniteTieStressMatchesActualDecoderBits() {
        val rng = Random(90721)
        val values = floatArrayOf(-0f, 0f, .1f, .5f, .85f, .90f, 1f)
        repeat(64) {
            val batch = rng.nextInt(1,5)
            val steps = rng.nextInt(1,101)
            assertParity(FloatArray(batch * steps * classes) { values[rng.nextInt(values.size)] }, batch, steps)
        }
    }

    @Test fun nonFiniteOldDecoderNotGloballyRejectingButProtocolRejectsBatch() {
        for (bad in listOf(Float.NaN, Float.NEGATIVE_INFINITY)) {
            val dense = floatArrayOf(0f,.9f,bad,0f,0f)
            val old = CTCDecoder.decode(dense, longArrayOf(1,1,classes.toLong()), dictionary).single()
            assertEquals("A", old.first)
            assertEquals(.9f.toRawBits(), old.second.toRawBits())
            assertThrows(IllegalArgumentException::class.java) {
                decode(longArrayOf(1L), floatArrayOf(.9f), flag = longArrayOf(0L))
            }
        }
        val oldInitialNan = CTCDecoder.decode(floatArrayOf(Float.NaN,.9f,0f,0f,0f),
            longArrayOf(1,1,classes.toLong()), dictionary).single()
        assertEquals("" to 0f, oldInitialNan)
        val oldInf = CTCDecoder.decode(floatArrayOf(0f, Float.POSITIVE_INFINITY,0f,0f,0f),
            longArrayOf(1,1,classes.toLong()), dictionary).single()
        assertEquals("A", oldInf.first)
        assertTrue(oldInf.second == Float.POSITIVE_INFINITY)
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, -.01f, 1.01f)) {
            assertThrows(IllegalArgumentException::class.java) {
                decode(longArrayOf(1L, 2L), floatArrayOf(.9f,bad)) // one bad line invalidates all
            }
        }
    }

    @Test fun refusesFlagShapeIndexAndDictionaryDisagreement() {
        val i = longArrayOf(1,2)
        val p = floatArrayOf(.85f,.90f)
        val shape = longArrayOf(1,2)
        for (flag in listOf(longArrayOf(), longArrayOf(0), longArrayOf(2), longArrayOf(1,1))) {
            assertThrows(IllegalArgumentException::class.java) { decode(i,p,flag=flag) }
        }
        for (flagShape in listOf(longArrayOf(),longArrayOf(0),longArrayOf(1,1))) {
            assertThrows(IllegalArgumentException::class.java) { decode(i,p,flagShape=flagShape) }
        }
        for (wrong in listOf(longArrayOf(-1,2),longArrayOf(1,classes.toLong()),longArrayOf(1,Long.MAX_VALUE))) {
            assertThrows(IllegalArgumentException::class.java) { decode(wrong,p) }
        }
        for (wrong in listOf(longArrayOf(),longArrayOf(2),longArrayOf(2,1),longArrayOf(1,0),longArrayOf(1,Long.MAX_VALUE),longArrayOf(1,3201))) {
            assertThrows(IllegalArgumentException::class.java) { decode(i,p,shape=wrong) }
            assertThrows(IllegalArgumentException::class.java) { decode(i,p,shape=shape,probShape=wrong) }
        }
        assertThrows(IllegalArgumentException::class.java) { decode(i,p,expectedClasses=classes-1) }
        assertThrows(IllegalArgumentException::class.java) { decode(i,p,chars=emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { decode(i,p,batch=5) }
        assertThrows(IllegalArgumentException::class.java) { decode(i,p,shape=longArrayOf(2,1),batch=1) }
        assertThrows(IllegalArgumentException::class.java) { decode(i,p.copyOf(1)) }
    }
}
