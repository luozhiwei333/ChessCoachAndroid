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

    @Test fun findsFiveEvenlySpacedCardsAtEitherVerticalBand() {
        val candidates = (0..4).map { i ->
            ShopChampionDiagnostics.Candidate(
                championId = "unit$i",
                championName = "弈子$i",
                cost = 2,
                normalizedCenterX = 0.08f + i * 0.21f,
                normalizedCenterY = 0.18f + (i % 2) * 0.006f,
                confidence = 0.91f,
                text = "弈子$i"
            )
        }
        val rows = ShopChampionDiagnostics.findFiveCardRowHypotheses(candidates)
        assertEquals(1, rows.size)
        assertEquals("top", rows.single().verticalBand)
        assertEquals(5, rows.single().candidates.size)
    }

    @Test fun refusesRowsWithDuplicateChampionOrPoorHorizontalCoverage() {
        val duplicate = (0..4).map { i ->
            ShopChampionDiagnostics.Candidate(
                championId = if (i == 4) "unit3" else "unit$i",
                championName = "弈子$i",
                cost = 2,
                normalizedCenterX = 0.1f + i * 0.2f,
                normalizedCenterY = 0.8f,
                confidence = 0.95f,
                text = "弈子$i"
            )
        }
        assertTrue(ShopChampionDiagnostics.findFiveCardRowHypotheses(duplicate).isEmpty())
    }
}
