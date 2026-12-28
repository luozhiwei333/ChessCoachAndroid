package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShopChampionDiagnosticsTest {
    private fun catalog() = ChampionCatalog(
        setId = "19",
        gamePatch = "19.2d",
        locale = "zh_CN",
        source = "unit-test",
        productId = GameDataIdentity.PRODUCT_JCC_CN,
        region = GameDataIdentity.REGION_CN,
        entries = (0..5).map { i ->
            ChampionCatalogEntry("unit$i", "弈子$i", 2, emptyList())
        }
    )

    @Test fun reportsNormalizedCoordinatesWithoutAssumingShopRegion() {
        val result = ShopChampionDiagnostics.findCandidates(
            listOf(OcrLine("弈子0", 800, 400, 900, 440, 0.91f)),
            1000, 500, catalog()
        )
        assertEquals(1, result.size)
        assertEquals("unit0", result.single().championId)
        assertEquals(0.85f, result.single().normalizedCenterX, 0.001f)
        assertEquals(0.84f, result.single().normalizedCenterY, 0.001f)
    }

    @Test fun recordsNormalizedOcrBoxDimensions() {
        val result = ShopChampionDiagnostics.findCandidates(
            listOf(OcrLine("弈子0", 100, 50, 180, 90, 0.95f)),
            400, 200, catalog()
        ).single()
        assertEquals(0.20f, result.normalizedBoxWidth, 0.001f)
        assertEquals(0.20f, result.normalizedBoxHeight, 0.001f)
    }

    @Test fun ignoresLowConfidenceAndUnknownText() {
        val result = ShopChampionDiagnostics.findCandidates(
            listOf(
                OcrLine("弈子0", 10, 10, 30, 30, 0.4f),
                OcrLine("未知棋子", 10, 10, 80, 30, 0.99f)
            ),
            100, 100, catalog()
        )
        assertTrue(result.isEmpty())
    }

    @Test fun findsFiveEvenlySpacedCardsAtTopAndBottom() {
        for (y in listOf(0.18f, 0.82f)) {
            val candidates = (0..4).map { i ->
                ShopChampionDiagnostics.Candidate(
                    championId = "unit$i",
                    championName = "弈子$i",
                    cost = 2,
                    normalizedCenterX = 0.08f + i * 0.21f,
                    normalizedCenterY = y + (i % 2) * 0.006f,
                    confidence = 0.91f,
                    text = "弈子$i"
                )
            }
            val rows = ShopChampionDiagnostics.findFiveCardRowHypotheses(candidates)
            assertEquals(1, rows.size)
            assertEquals(if (y < 0.5f) "top" else "bottom", rows.single().verticalBand)
            assertEquals(5, rows.single().candidates.size)
        }
    }

    @Test fun allowsRepeatedChampionLabelsInSeparateGeometricSlots() {
        val candidates = (0..4).map { i ->
            ShopChampionDiagnostics.Candidate(
                championId = if (i == 4) "unit3" else "unit$i",
                championName = "弈子$i",
                cost = 2,
                normalizedCenterX = 0.08f + i * 0.21f,
                normalizedCenterY = 0.82f,
                confidence = 0.95f,
                text = "弈子$i"
            )
        }
        val rows = ShopChampionDiagnostics.findFiveCardRowHypotheses(candidates)
        assertEquals(1, rows.size)
        assertEquals(5, rows.single().candidates.size)
    }

    @Test fun rejectsFourCandidatesAndRowsWithPoorHorizontalCoverage() {
        val four = (0..3).map { i ->
            ShopChampionDiagnostics.Candidate("unit$i", "弈子$i", 2,
                0.1f + i * 0.2f, 0.8f, 0.95f, "弈子$i")
        }
        assertTrue(ShopChampionDiagnostics.findFiveCardRowHypotheses(four).isEmpty())
        val narrow = (0..4).map { i ->
            ShopChampionDiagnostics.Candidate("unit$i", "弈子$i", 2,
                0.2f + i * 0.05f, 0.8f, 0.95f, "弈子$i")
        }
        assertTrue(ShopChampionDiagnostics.findFiveCardRowHypotheses(narrow).isEmpty())
    }
    @Test fun keepsOnlyUpperAndLowerCandidateBands() {
        val rows = listOf(0.18f, 0.52f, 0.82f).map { y ->
            ShopChampionDiagnostics.RowHypothesis(
                candidates = (0..4).map { i ->
                    ShopChampionDiagnostics.Candidate("u$i", "u$i", 2,
                        0.1f + i * 0.2f, y, 0.95f, "u$i")
                },
                normalizedCenterY = y,
                verticalBand = if (y < 0.5f) "top" else "bottom",
                spacingCoefficientOfVariation = 0.01f
            )
        }
        val filtered = ShopChampionDiagnostics.keepRowsInCandidateBands(rows)
        assertEquals(listOf(0.18f, 0.82f), filtered.map { it.normalizedCenterY })
    }

}
