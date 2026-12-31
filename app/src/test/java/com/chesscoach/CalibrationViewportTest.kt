package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalibrationViewportTest {
    @Test fun splitKeepsShopAndBenchReachableAcrossRotation() {
        for ((w, h) in listOf(2560 to 1152, 1152 to 2560, 640 to 288, 288 to 640, 720 to 720)) {
            val view = CalibrationViewport.fit(w, h, 810)
            if (w > h) {
                assertTrue(w - view.previewWidth in 1..minOf(810, w / 3))
                assertEquals(h, view.previewHeight)
            } else {
                assertEquals(w, view.previewWidth)
                assertEquals(h / 2, view.previewHeight)
            }
            val rect = requireNotNull(ShopCalibrationCoordinates.fit(
                view.previewWidth, view.previewHeight, 1600, 720
            ))
            for (x in listOf(0.1f, 0.5f, 0.9f)) for (y in listOf(0.05f, 0.49f, 0.90f)) {
                val point = requireNotNull(ShopCalibrationCoordinates.mapTouch(
                    rect.left + x * rect.width, rect.top + y * rect.height, rect
                ))
                assertEquals(x, point.x, 0.00001f)
                assertEquals(y, point.y, 0.00001f)
            }
            assertNull(ShopCalibrationCoordinates.mapTouch(rect.right + 1f, rect.top, rect))
            assertNull(ShopCalibrationCoordinates.mapTouch(rect.left, rect.bottom + 1f, rect))
        }
    }
}
