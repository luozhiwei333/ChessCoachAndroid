package com.paddle.ocr.preprocess

import org.junit.Assert.*
import org.junit.Test

class RecognitionWidthPlanTest {
    @Test fun sameShapeUsesIdenticalResizeAndWidthCap() {
        assertEquals(165,RecognitionWidthPlan.width(151,44))
        assertEquals(165,RecognitionWidthPlan.width(302,88))
        assertEquals(30,RecognitionWidthPlan.width(27,44))
        assertEquals(3200,RecognitionWidthPlan.width(4000,10))
    }

    @Test fun groupsExactlyEqualWidthsWithoutLosingIndexOrMixingShape() {
        val widths = listOf(165,30,165,31,165,30,165,165)
        val groups = RecognitionWidthPlan.groups(widths)
        assertEquals(listOf(listOf(0,2,4,6),listOf(7),listOf(1,5),listOf(3)),groups)
        assertEquals(widths.indices.toList(),groups.flatten().sorted())
        assertTrue(groups.all { group -> group.size <= 4 && group.map { widths[it] }.distinct().size==1 })
        assertEquals(emptyList<List<Int>>(),RecognitionWidthPlan.groups(emptyList()))
    }
}
