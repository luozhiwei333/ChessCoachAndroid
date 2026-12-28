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
    }

    @Test fun normalizedCoordinatesRemainStableWhenBitmapIsDoubled() {
        val native = HudNumericDiagnostics.summarize(listOf(OcrLine("42", 100, 50, 180, 80, .96f)), 1000, 500)
        val doubled = HudNumericDiagnostics.summarize(listOf(OcrLine("42", 200, 100, 360, 160, .96f)), 2000, 1000)
        assertEquals(native, doubled)
    }

    @Test fun ignoresLowConfidenceAndInvalidDimensions() {
        assertTrue(HudNumericDiagnostics.summarize(listOf(OcrLine("42", 10, 10, 20, 20, .2f)), 100, 100).isEmpty())
        assertTrue(HudNumericDiagnostics.summarize(listOf(OcrLine("42", 10, 10, 20, 20, .9f)), 0, 100).isEmpty())
    }
}
