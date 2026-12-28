package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardLayoutCalibrationCodecTest {
    private fun profile(verified: Boolean = true) = BoardLayoutCalibration(
        calibrationId = "device-profile-001",
        gameBuild = "jcc-cn-s19-build-001",
        frameAspectRatio = 1280f / 576f,
        detectionToleranceX = 0.04f,
        detectionToleranceY = 0.05f,
        boardAnchors = listOf(
            BoardLayoutCalibration.BoardAnchor(
                NormalizedPoint(0.25f, 0.40f), NormalizedPoint(0.25f, 0.61f)
            ),
            BoardLayoutCalibration.BoardAnchor(
                NormalizedPoint(0.50f, 0.40f), NormalizedPoint(0.50f, 0.61f)
            )
        ),
        benchAnchors = listOf(
            BoardLayoutCalibration.BenchAnchor(NormalizedPoint(0.75f, 0.82f), 4)
        ),
        verifiedOnDevice = verified
    )

    @Test fun roundTripsProfileButDoesNotTrustVerifiedFlagByDefault() {
        val encoded = BoardLayoutCalibrationCodec.encode(profile())
        val untrusted = BoardLayoutCalibrationCodec.decode(encoded)!!
        assertFalse(untrusted.verifiedOnDevice)
        val trusted = BoardLayoutCalibrationCodec.decode(encoded, allowVerifiedProfile = true)!!
        assertTrue(trusted.verifiedOnDevice)
        assertEquals(profile().boardAnchors, trusted.boardAnchors)
        assertEquals(profile().benchAnchors, trusted.benchAnchors)
    }

    @Test fun rejectsUnknownSchemaAndMalformedGeometry() {
        assertNull(BoardLayoutCalibrationCodec.decode("""{"schemaVersion":99}"""))
        val invalid = BoardLayoutCalibrationCodec.encode(profile())
            .replace("\"x\":0.25", "\"x\":1.5")
        assertNull(BoardLayoutCalibrationCodec.decode(invalid))
    }

    @Test fun unverifiedProfileStaysUnverifiedEvenWhenOptedIn() {
        val decoded = BoardLayoutCalibrationCodec.decode(
            BoardLayoutCalibrationCodec.encode(profile(false)),
            allowVerifiedProfile = true
        )!!
        assertFalse(decoded.verifiedOnDevice)
    }

    @Test fun runtimeCalibrationGateRejectsOutOfRangeAnchorCoordinates() {
        val invalid = profile().copy(
            boardAnchors = listOf(
                BoardLayoutCalibration.BoardAnchor(
                    NormalizedPoint(1.2f, 0.4f), NormalizedPoint(0.25f, 0.61f)
                )
            )
        )
        assertFalse(invalid.isValidFor(1280, 576, "jcc-cn-s19-build-001"))
    }
}
