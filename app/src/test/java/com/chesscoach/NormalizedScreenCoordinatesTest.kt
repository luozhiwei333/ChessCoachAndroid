package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NormalizedScreenCoordinatesTest {
    @Test
    fun mapsNormalizedCornersToDisplayBounds() {
        assertEquals(ScreenPoint(0, 0), NormalizedScreenCoordinates.map(0f, 0f, 1280, 576))
        assertEquals(ScreenPoint(1279, 575), NormalizedScreenCoordinates.map(1f, 1f, 1280, 576))
    }

    @Test
    fun mapsCenterForLandscapeAndPortrait() {
        assertEquals(ScreenPoint(639, 287), NormalizedScreenCoordinates.map(0.5f, 0.5f, 1280, 576))
        assertEquals(ScreenPoint(287, 639), NormalizedScreenCoordinates.map(0.5f, 0.5f, 576, 1280))
    }

    @Test
    fun rejectsInvalidCoordinatesAndDimensions() {
        assertNull(NormalizedScreenCoordinates.map(-0.01f, 0.5f, 1280, 576))
        assertNull(NormalizedScreenCoordinates.map(0.5f, 1.01f, 1280, 576))
        assertNull(NormalizedScreenCoordinates.map(Float.NaN, 0.5f, 1280, 576))
        assertNull(NormalizedScreenCoordinates.map(0.5f, 0.5f, 0, 576))
    }
}
