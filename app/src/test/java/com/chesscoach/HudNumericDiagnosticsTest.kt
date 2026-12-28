package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class HudNumericDiagnosticsTest {
    @Test fun reportsNumericTokensWithNormalizedCoordinates() {
        val lines = listOf(OcrLine("金币 42", 100, 50, 180, 80, .96f))
        val result = HudNumericDiagnostics.summarize(lines, 1000, 500)
        assertEquals(1, result.size)
        assertTrue(result[0].contains("nums=42"))
        assertTrue(result[0].contains("box=0.100,0.100,0.180,0.160"))
        assertTrue(result[0].contains("center=0.140,0.130"))
        assertTrue(result[0].contains("region=top-left"))
    }

    @Test fun normalizedCoordinatesRemainStableWhenBitmapIsDoubled() {
        val native = HudNumericDiagnostics.summarize(listOf(OcrLine("42", 100, 50, 180, 80, .96f)), 1000, 500)
        val doubled = HudNumericDiagnostics.summarize(listOf(OcrLine("42", 200, 100, 360, 160, .96f)), 2000, 1000)
        assertEquals(native, doubled)
    }

    @Test fun sortsByScreenPositionBeforeApplyingLimit() {
        val lines = listOf(
            OcrLine("bottom 99", 10, 400, 80, 430, .95f),
            OcrLine("top 42", 10, 20, 80, 50, .95f),
            OcrLine("middle 65", 10, 200, 80, 230, .95f)
        )
        val result = HudNumericDiagnostics.summarize(lines, 100, 500, maxEntries = 2)
        assertEquals(2, result.size)
        assertTrue(result[0].contains("top 42"))
        assertTrue(result[1].contains("middle 65"))
    }

    @Test fun ignoresLowConfidenceAndInvalidDimensions() {
        assertTrue(HudNumericDiagnostics.summarize(listOf(OcrLine("42", 10, 10, 20, 20, .2f)), 100, 100).isEmpty())
        assertTrue(HudNumericDiagnostics.summarize(listOf(OcrLine("42", 10, 10, 20, 20, .9f)), 0, 100).isEmpty())
    }
}
