package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnitGroundPointProfileCodecTest {
    private fun profile() = UnitGroundPointProfile(
        calibrationId = "grid-1",
        gameBuild = "cn-s19-build",
        frameAspectRatio = 1600f / 720f,
        boardOffsetY = 0.082f,
        benchOffsetY = 0.041f,
        toleranceX = 0.018f,
        toleranceY = 0.022f,
        verifiedOnDevice = true
    )

    @Test fun authenticatedRoundTripPreservesCalibrationValues() {
        val encoded = UnitGroundPointProfileCodec.encode(profile())
        val decoded = UnitGroundPointProfileCodec.decodeAuthenticated(encoded)
        assertNotNullProfile(decoded)
        assertEquals(profile().calibrationId, decoded!!.calibrationId)
        assertEquals(profile().gameBuild, decoded.gameBuild)
        assertEquals(profile().boardOffsetY, decoded.boardOffsetY, 0.0001f)
        assertEquals(profile().benchOffsetY, decoded.benchOffsetY, 0.0001f)
        assertTrue(decoded.verifiedOnDevice)
    }

    @Test fun rejectsUnsupportedSchemaMalformedJsonAndInvalidThresholds() {
        assertNull(UnitGroundPointProfileCodec.decodeAuthenticated("{\"schemaVersion\":99}"))
        assertNull(UnitGroundPointProfileCodec.decodeAuthenticated("not-json"))
        val invalid = profile().copy(toleranceX = 0.5f)
        assertFalse(runCatching { UnitGroundPointProfileCodec.encode(invalid) }.isSuccess)
    }

    @Test fun refusesToPersistUnverifiedProfile() {
        assertFalse(runCatching {
            UnitGroundPointProfileCodec.encode(profile().copy(verifiedOnDevice = false))
        }.isSuccess)
    }

    private fun assertNotNullProfile(value: UnitGroundPointProfile?) {
        assertTrue("profile should decode", value != null)
    }
}
