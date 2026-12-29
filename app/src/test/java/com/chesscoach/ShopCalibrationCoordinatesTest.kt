package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class ShopCalibrationCoordinatesTest {
    @Test fun aspectFitTouchMapsImageCenterToNormalizedCenter() {
        val rect = ShopCalibrationCoordinates.fit(1080, 2400, 1280, 576)
        assertNotNull(rect)
        val point = ShopCalibrationCoordinates.mapTouch(
            rect!!.left + rect.width / 2f,
            rect.top + rect.height / 2f,
            rect
        )
        assertNotNull(point)
        assertEquals(0.5f, point!!.x, 0.001f)
        assertEquals(0.5f, point.y, 0.001f)
    }

    @Test fun letterboxTouchesAreRejectedInsteadOfShiftedIntoImage() {
        val rect = ShopCalibrationCoordinates.fit(1080, 2400, 1280, 576)!!
        assertNull(ShopCalibrationCoordinates.mapTouch(540f, rect.top - 1f, rect))
        assertNull(ShopCalibrationCoordinates.mapTouch(540f, rect.bottom + 1f, rect))
    }

    @Test fun landscapeFullScreenMappingPreservesLeftAndRightEdges() {
        val rect = ShopCalibrationCoordinates.fit(2400, 1080, 1280, 576)!!
        val left = ShopCalibrationCoordinates.mapTouch(rect.left, rect.top, rect)
        val right = ShopCalibrationCoordinates.mapTouch(rect.right, rect.bottom, rect)
        assertEquals(0f, left!!.x, 0.001f)
        assertEquals(0f, left.y, 0.001f)
        assertEquals(1f, right!!.x, 0.001f)
        assertEquals(1f, right.y, 0.001f)
    }

    @Test fun invalidDimensionsCannotProduceTouchCoordinates() {
        assertNull(ShopCalibrationCoordinates.fit(0, 100, 100, 100))
    }
}
