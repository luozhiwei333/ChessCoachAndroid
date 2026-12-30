package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.*
import org.junit.Test

class BoardCellEmptyAppearanceProfileCodecTest {
    private val width = 200
    private val height = 100
    private fun roi(i: Int): BoardCellPixelRoi {
        val x = i % 7; val y = i / 7
        return BoardCellPixelRoi(x / 7f + .01f, y / 6f + .01f,
            (x + 1) / 7f - .01f, (y + 1) / 6f - .01f)
    }
    private fun geometry(): BoardGridGeometryCalibration {
        val centers = (0 until 37).map {
            val r = roi(it)
            NormalizedPoint((r.left + r.right) / 2f, (r.top + r.bottom) / 2f)
        }
        return BoardGridGeometryCalibration("cal-1", "cn-s19-build", 2f, .08f, .08f,
            centers.take(28), centers.drop(28), true)
    }
    private fun profile() = BoardCellEmptyAppearanceProfile.fromExplicitlyLabeledEmptyFrame(
        "empty-frame-1", width, height, "cn-s19-build",
        IntArray(width * height) { 0xff606060.toInt() }, geometry(),
        (0 until 37).map(::roi), true
    )!!

    @Test fun encodeThenOrdinaryDecodeNeverRestoresTrust() {
        val decoded = BoardCellEmptyAppearanceProfileCodec.decode(
            BoardCellEmptyAppearanceProfileCodec.encode(profile())
        )
        assertNotNull(decoded)
        assertFalse(decoded!!.verifiedOnDevice)
        assertFalse(decoded.isValid())
        assertEquals(37, decoded.references.size)
    }

    @Test fun authenticatedDecodeRestoresTrustOnlyAfterStoreBoundary() {
        val json = BoardCellEmptyAppearanceProfileCodec.encode(profile())
        val decoded = BoardCellEmptyAppearanceProfileCodec.decodeAuthenticated(json)
        assertNotNull(decoded)
        assertTrue(decoded!!.verifiedOnDevice)
        assertTrue(decoded.isValid())
    }

    @Test fun malformedOrIncompleteProfilesAreRejected() {
        assertNull(BoardCellEmptyAppearanceProfileCodec.decode("{"))
        val root = org.json.JSONObject(BoardCellEmptyAppearanceProfileCodec.encode(profile()))
        root.put("references", org.json.JSONArray())
        assertNull(BoardCellEmptyAppearanceProfileCodec.decodeAuthenticated(root.toString()))
    }

    @Test fun invalidReferenceDescriptorIsRejected() {
        val root = org.json.JSONObject(BoardCellEmptyAppearanceProfileCodec.encode(profile()))
        val refs = root.getJSONArray("references")
        refs.getJSONObject(0).put("descriptor", org.json.JSONArray(listOf(0.5, 0.5)))
        assertNull(BoardCellEmptyAppearanceProfileCodec.decodeAuthenticated(root.toString()))
    }

    @Test fun duplicateOrInvalidCellReferencesCannotPassAuthenticatedDecode() {
        val root = org.json.JSONObject(BoardCellEmptyAppearanceProfileCodec.encode(profile()))
        val refs = root.getJSONArray("references")
        refs.put(1, refs.getJSONObject(0))
        assertNull(BoardCellEmptyAppearanceProfileCodec.decodeAuthenticated(root.toString()))
    }
}
