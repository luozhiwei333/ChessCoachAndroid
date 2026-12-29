package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardLayoutCalibrationCodecTest {
    private fun profile(verified: Boolean = true): BoardLayoutCalibration {
        val board = (0 until 28).map { index ->
            val x = 0.12f + (index % 7) * 0.11f
            val y = 0.35f + (index / 7) * 0.07f
            BoardLayoutCalibration.BoardAnchor(
                NormalizedPoint(x + 0.005f, y + 0.005f),
                NormalizedPoint(x, y)
            )
        }
        val bench = (0 until 9).map { index ->
            val x = 0.10f + index * 0.10f
            BoardLayoutCalibration.BenchAnchor(
                NormalizedPoint(x + 0.005f, 0.835f), index
            )
        }
        return BoardLayoutCalibration(
            calibrationId = "device-profile-001",
            gameBuild = "jcc-cn-s19-build-001",
            frameAspectRatio = 1280f / 576f,
            detectionToleranceX = 0.04f,
            detectionToleranceY = 0.05f,
            boardAnchors = board,
            benchAnchors = bench,
            verifiedOnDevice = verified
        )
    }

    @Test fun roundTripsFull37CellProfileButDoesNotTrustVerifiedFlagByDefault() {
        val encoded = BoardLayoutCalibrationCodec.encode(profile())
        val untrusted = BoardLayoutCalibrationCodec.decode(encoded)!!
        assertFalse(untrusted.verifiedOnDevice)
        val trusted = BoardLayoutCalibrationCodec.decode(encoded, allowVerifiedProfile = true)!!
        assertTrue(trusted.verifiedOnDevice)
        assertEquals(profile().boardAnchors, trusted.boardAnchors)
        assertEquals(profile().benchAnchors, trusted.benchAnchors)
    }

    @Test fun rejectsUnknownSchemaMalformedGeometryAndPartialProfiles() {
        assertNull(BoardLayoutCalibrationCodec.decode("""{"schemaVersion":99}"""))
        val invalid = BoardLayoutCalibrationCodec.encode(profile())
            .replace("\"x\":0.12", "\"x\":1.5")
        assertNull(BoardLayoutCalibrationCodec.decode(invalid))
        val partialBoard = BoardLayoutCalibrationCodec.encode(
            profile().copy(boardAnchors = profile().boardAnchors.dropLast(1))
        )
        assertNull(BoardLayoutCalibrationCodec.decode(partialBoard))
        val partialBench = BoardLayoutCalibrationCodec.encode(
            profile().copy(benchAnchors = profile().benchAnchors.dropLast(1))
        )
        assertNull(BoardLayoutCalibrationCodec.decode(partialBench))
    }

    @Test fun unverifiedProfileStaysUnverifiedEvenWhenOptedIn() {
        val decoded = BoardLayoutCalibrationCodec.decode(
            BoardLayoutCalibrationCodec.encode(profile(false)),
            allowVerifiedProfile = true
        )!!
        assertFalse(decoded.verifiedOnDevice)
    }

    @Test fun runtimeCalibrationGateRejectsDuplicateAnchorCoordinates() {
        val first = profile().boardAnchors.first()
        val invalid = profile().copy(
            boardAnchors = listOf(first, first.copy(boardPosition = NormalizedPoint(0.50f, 0.61f)))
        )
        assertFalse(invalid.isValidFor(1280, 576, "jcc-cn-s19-build-001"))
    }
}
