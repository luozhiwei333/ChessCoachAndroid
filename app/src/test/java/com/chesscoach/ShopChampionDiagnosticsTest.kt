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
        entries = listOf(
            ChampionCatalogEntry("ashe", "艾希", 2, listOf("寒冰射手")),
            ChampionCatalogEntry("jax", "贾克斯", 2, emptyList())
        )
    )

    @Test fun reportsNormalizedCoordinatesWithoutAssumingShopRegion() {
        val result = ShopChampionDiagnostics.findCandidates(
            listOf(OcrLine("艾希", 800, 400, 900, 440, 0.91f)),
            1000, 500, catalog()
        )
        assertEquals(1, result.size)
        assertEquals("ashe", result.single().championId)
        assertEquals(0.85f, result.single().normalizedCenterX, 0.001f)
        assertEquals(0.84f, result.single().normalizedCenterY, 0.001f)
    }

    @Test fun ignoresLowConfidenceAndUnknownText() {
        val result = ShopChampionDiagnostics.findCandidates(
            listOf(
                OcrLine("艾希", 10, 10, 30, 30, 0.4f),
                OcrLine("未知棋子", 10, 10, 80, 30, 0.99f)
            ),
            100, 100, catalog()
        )
        assertTrue(result.isEmpty())
    }
}
