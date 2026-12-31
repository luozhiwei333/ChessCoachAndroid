package com.chesscoach

import com.chesscoach.MobileHudCrop.Field
import org.junit.Assert.*
import org.junit.Test

class MobileHudCropTest {
    @Test fun singleLineBoxesStayInsideTheActualSourceAtBothSizes() {
        for (width in listOf(1280, 1600)) {
            val height = width * 9 / 20
            for (field in Field.values()) {
                val box = MobileHudCrop.forField(field, width, height, 1)!!
                assertTrue(box.left in 0 until box.right && box.right <= width)
                assertTrue(box.top in 0 until box.bottom && box.bottom <= height)
            }
            val gold = MobileHudCrop.forField(Field.GOLD, width, height, 34)!!
            val level = MobileHudCrop.forField(Field.LEVEL, width, height, 9)!!
            val xp = MobileHudCrop.forField(Field.XP, width, height, 0)!!
            val buy = MobileHudCrop.forField(Field.PURCHASE, width, height, 1)!!
            assertTrue(gold.left.toDouble() / width > .92)
            assertTrue(gold.top.toDouble() / height > .85)
            assertTrue(xp.bottom < buy.top && buy.bottom < level.top)
            assertTrue(xp.right < level.left)
        }
    }

    @Test fun cropsDoNotEncodeThePredictedCharacters() {
        val a = MobileHudCrop.forField(Field.GOLD, 1280, 576, 12)!!
        val b = MobileHudCrop.forField(Field.GOLD, 1280, 576, 98)!!
        assertEquals(listOf(a.left, a.top, a.right, a.bottom), listOf(b.left, b.top, b.right, b.bottom))
        assertNull(MobileHudCrop.forField(Field.XP, 1280, 576, null))
        assertNull(MobileHudCrop.forField(Field.XP, 576, 1280, 9))
        assertNull(MobileHudCrop.forField(Field.GOLD, 1280, 720, 9))
    }
}
