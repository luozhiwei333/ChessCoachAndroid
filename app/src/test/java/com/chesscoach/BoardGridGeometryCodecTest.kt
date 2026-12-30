package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.json.JSONObject
import org.junit.Test

class BoardGridGeometryCodecTest {
    private fun calibration(verified: Boolean = true): BoardGridGeometryCalibration {
        val board = (0 until 28).map { index ->
            val row = index / 7
            val column = index % 7
            NormalizedPoint(
                (if (row % 2 == 0) 0.32f else 0.29f) + column * 0.06f,
                listOf(0.465f, 0.588f, 0.710f, 0.832f)[row]
            )
        }
        val bench = (0 until 9).map { index ->
            NormalizedPoint(0.10f + index * 0.10f, 0.92f)
        }
        return BoardGridGeometryCalibration(
            "geometry-codec-001", "jcc-cn-s19-test-build", 1600f / 720f,
            0.025f, 0.025f, board, bench, verified
        )
    }

    @Test fun roundTripsStaticGeometryButNeverRestoresPersistedTrust() {
        val encoded = BoardGridGeometryCodec.encode(calibration())
        val untrusted = BoardGridGeometryCodec.decode(encoded)!!
        assertFalse(untrusted.verifiedOnDevice)
        assertEquals(calibration().boardCellCenters, untrusted.boardCellCenters)
        assertEquals(calibration().benchSlotCenters, untrusted.benchSlotCenters)
        val forgedVerified = JSONObject(encoded).put("verifiedOnDevice", true).toString()
        val explicitUnverified = JSONObject(encoded).put("verifiedOnDevice", false).toString()
        assertFalse(BoardGridGeometryCodec.decode(forgedVerified)!!.verifiedOnDevice)
        assertFalse(BoardGridGeometryCodec.decode(explicitUnverified)!!.verifiedOnDevice)
    }

    @Test fun rejectsUnknownSchemaPartialAndDuplicateGeometry() {
        assertNull(BoardGridGeometryCodec.decode("""{"schemaVersion":99}"""))
        val partial = BoardGridGeometryCodec.encode(
            calibration().copy(boardCellCenters = calibration().boardCellCenters.dropLast(1))
        )
        assertNull(BoardGridGeometryCodec.decode(partial))
        val duplicate = calibration().copy(
            benchSlotCenters = calibration().benchSlotCenters.toMutableList().also {
                it[0] = calibration().boardCellCenters[0]
            }
        )
        assertNull(BoardGridGeometryCodec.decode(BoardGridGeometryCodec.encode(duplicate)))
    }

    @Test fun runtimeGateRequiresVerifiedBuildAspectAndFullGeometry() {
        val profile = calibration(true)
        assertTrue(profile.isValidFor(1600, 720, "jcc-cn-s19-test-build"))
        assertFalse(profile.isValidFor(1000, 1000, "jcc-cn-s19-test-build"))
        assertFalse(profile.isValidFor(1600, 720, "other-build"))
        assertFalse(calibration(false).isValidFor(1600, 720, "jcc-cn-s19-test-build"))
    }
}
