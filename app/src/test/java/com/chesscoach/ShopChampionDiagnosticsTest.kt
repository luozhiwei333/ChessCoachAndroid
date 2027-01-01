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

    @Test fun allowsUniqueOneCharacterOcrTypoWithReducedConfidence() {
        val typoCatalog = ChampionCatalog(
            setId = "19", gamePatch = "19.2d", locale = "zh_CN", source = "unit-test",
            productId = GameDataIdentity.PRODUCT_JCC_CN, region = GameDataIdentity.REGION_CN,
            entries = listOf(
                ChampionCatalogEntry("akali", "阿卡丽", 2, emptyList()),
                ChampionCatalogEntry("yasuo", "亚索", 2, emptyList())
            )
        )
        val result = ShopChampionDiagnostics.findCandidates(
            listOf(OcrLine("阿卡利", 10, 10, 70, 35, 0.99f)),
            100, 50, typoCatalog
        )
        assertEquals(1, result.size)
        assertEquals("akali", result.single().championId)
        assertEquals("fuzzy_1_edit", result.single().matchMethod)
        assertTrue(result.single().confidence < 0.99f)
        assertTrue(result.single().confidence > 0.85f)
    }

    @Test fun rejectsAmbiguousAndMultiEditOcrMatches() {
        val ambiguous = ChampionCatalog(
            setId = "19", gamePatch = "19.2d", locale = "zh_CN", source = "unit-test",
            productId = GameDataIdentity.PRODUCT_JCC_CN, region = GameDataIdentity.REGION_CN,
            entries = listOf(
                ChampionCatalogEntry("a", "阿卡丽", 2, emptyList()),
                ChampionCatalogEntry("b", "阿卡利", 2, emptyList())
            )
        )
        val ambiguousResult = ShopChampionDiagnostics.findCandidates(
            listOf(OcrLine("阿卡黎", 10, 10, 70, 35, 0.99f)),
            100, 50, ambiguous
        )
        assertTrue(ambiguousResult.isEmpty())

        val strict = ChampionCatalog(
            setId = "19", gamePatch = "19.2d", locale = "zh_CN", source = "unit-test",
            productId = GameDataIdentity.PRODUCT_JCC_CN, region = GameDataIdentity.REGION_CN,
            entries = listOf(ChampionCatalogEntry("akali", "阿卡丽", 2, emptyList()))
        )
        val multiEditResult = ShopChampionDiagnostics.findCandidates(
            listOf(OcrLine("阿克黎", 10, 10, 70, 35, 0.99f)),
            100, 50, strict
        )
        assertTrue(multiEditResult.isEmpty())
    }

    @Test fun doesNotFuzzyMatchShortTwoCharacterAliases() {
        val short = ChampionCatalog(
            setId = "19", gamePatch = "19.2d", locale = "zh_CN", source = "unit-test",
            productId = GameDataIdentity.PRODUCT_JCC_CN, region = GameDataIdentity.REGION_CN,
            entries = listOf(ChampionCatalogEntry("short", "阿狸", 2, emptyList()))
        )
        val result = ShopChampionDiagnostics.findCandidates(
            listOf(OcrLine("阿理", 10, 10, 50, 35, 0.99f)),
            100, 50, short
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
    @Test fun keepsUpperElevatedShopAndLowerCandidateBandsButRejectsMiddleRows() {
        val rows = listOf(0.18f, 0.38f, 0.52f, 0.82f).map { y ->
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
        assertEquals(listOf(0.18f, 0.38f, 0.82f), filtered.map { it.normalizedCenterY })
    }


    @Test fun onlyWholeNormalizedNameIsExactAndContainedAliasIsDiagnosticOnly() {
        val c = catalog()
        val exact = ShopChampionDiagnostics.findCandidates(
            listOf(OcrLine("【弈子0】", 10, 10, 70, 35, 0.99f)), 100, 50, c
        ).single()
        assertEquals("exact", exact.matchMethod)
        val contained = ShopChampionDiagnostics.findCandidates(
            listOf(OcrLine("购买弈子0", 10, 10, 70, 35, 0.99f)), 100, 50, c
        ).single()
        assertEquals("contained_alias", contained.matchMethod)
        assertTrue(contained.confidence < 0.85f)
    }

    @Test fun rejectsCombinedNamesInsteadOfPickingAnArbitraryChampion() {
        val candidates = ShopChampionDiagnostics.findCandidates(
            listOf(OcrLine("弈子0、弈子1", 10, 10, 70, 35, 0.99f)), 100, 50, catalog()
        )
        assertTrue(candidates.isEmpty())
    }

    @Test fun rejectsDistinctChampionsWithSameNormalizedAlias() {
        val c = catalog().copy(entries = listOf(
            ChampionCatalogEntry("a", "阿卡丽", 2, emptyList()),
            ChampionCatalogEntry("b", "其他", 2, listOf("阿卡-丽"))
        ))
        val candidates = ShopChampionDiagnostics.findCandidates(
            listOf(OcrLine("阿卡丽", 10, 10, 70, 35, 0.99f)), 100, 50, c
        )
        assertTrue(candidates.isEmpty())
    }

    @Test fun invalidBoxesAndConfidenceCannotBecomeShopLabels() {
        val lines = listOf(
            OcrLine("弈子0", -1, 10, 50, 30, .99f),
            OcrLine("弈子0", 20, 10, 20, 30, .99f),
            OcrLine("弈子0", 10, 10, 101, 30, .99f),
            OcrLine("弈子0", 10, 10, 50, 51, .99f),
            OcrLine("弈子0", 10, 10, 50, 30, Float.NaN),
            OcrLine("弈子0", 10, 10, 50, 30, 1.1f)
        )
        assertTrue(ShopChampionDiagnostics.findCandidates(lines, 100, 50, catalog()).isEmpty())
    }

    @Test fun singleCharacterS19NamesMatchOnlyWholeHighConfidenceLabels() {
        val c=catalog().copy(entries=listOf(
            ChampionCatalogEntry("vi","蔚",5,emptyList()),
            ChampionCatalogEntry("jhin","烬",4,emptyList()),
            ChampionCatalogEntry("renata","烈娜塔·戈拉斯克",2,listOf("烈娜塔"))
        ))
        fun find(text: String, confidence: Float=.99f) = ShopChampionDiagnostics.findCandidates(
            listOf(OcrLine(text,10,10,70,35,confidence)),100,50,c)
        assertEquals("vi",find("【蔚】").single().championId)
        assertEquals("jhin",find("烬").single().championId)
        assertEquals("exact",find("烈娜塔·戈拉斯克").single().matchMethod)
        assertTrue(find("蔚蓝").isEmpty())
        assertTrue(find("蔚烬").isEmpty())
        assertTrue(find("蔚",.89f).isEmpty())
    }

    @Test fun rawAndNormalizedCollisionsNeverSelectLastChampion() {
        for (other in listOf("双名", "双·名")) {
            val collision = catalog().copy(entries = listOf(
                ChampionCatalogEntry("a", "甲", 1, listOf("双名")),
                ChampionCatalogEntry("b", "乙", 2, listOf(other))))
            val lines = listOf(OcrLine("双 名", 10, 10, 80, 40, .99f))
            assertTrue(ShopChampionDiagnostics.findCandidates(lines, 100, 50, collision).isEmpty())
            assertEquals(null, ShopTargetedNameRetry.exactCandidate(collision, "双名" to .99f))
        }
    }

    @Test fun repeatedSpellingOfSameChampionKeepsExactIdentity() {
        val names = catalog().copy(entries = listOf(
            ChampionCatalogEntry("x", "测试·名", 1, listOf("测试名", "测试 名"))))
        val lines = List(40) { OcrLine("测试名", 10, 10, 80, 40, .99f) }
        val hits = ShopChampionDiagnostics.findCandidates(lines, 100, 50, names)
        assertEquals(40, hits.size)
        assertTrue(hits.all { it.championId == "x" && it.matchMethod == "exact" })
    }
}
