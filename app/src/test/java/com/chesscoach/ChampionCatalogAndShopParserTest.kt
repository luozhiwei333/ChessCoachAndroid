package com.chesscoach

import org.junit.Assert.*
import java.io.File
import org.junit.Test

class ChampionCatalogAndShopParserTest {
    private fun json(
        patch: String = "19.2d",
        data: String = """{"id":"unit_a","name":"妮蔻","cost":1,"aliases":["妮蔻安可"]},{"id":"unit_b","name":"奥拉夫","cost":1,"aliases":[]},{"id":"unit_c","name":"瑟提","cost":1,"aliases":[]},{"id":"unit_d","name":"韦鲁斯","cost":1,"aliases":[]},{"id":"unit_e","name":"布隆","cost":3,"aliases":[]}"""
    ) = """
        {
          "schemaVersion":1,
          "setId":"19",
          "gamePatch":"$patch",
          "locale":"zh_CN",
          "productId":"jcc_cn",
          "region":"CN",
          "source":"verified-cn-champion-catalog",
          "data":[$data]
        }
    """.trimIndent()

    @Test fun packagedS19CandidateAssetHasExpectedRosterAndCostDistribution() {
        val asset = File("src/main/assets/s19_champions_zh_cn.json")
        assertTrue("S19 candidate asset must exist", asset.isFile)
        val catalog = ChampionCatalogLoader.parse(asset.readText(Charsets.UTF_8))
        assertNotNull("S19 candidate asset must pass strict metadata validation", catalog)
        assertEquals(94, catalog!!.entries.size)
        assertEquals(mapOf(1 to 15, 2 to 18, 3 to 16, 4 to 22, 5 to 19, 7 to 4),
            catalog.entries.groupingBy { it.cost }.eachCount())
        val akaliVariants = catalog.entries.filter { it.name.startsWith("阿卡丽") }
        assertEquals(2, akaliVariants.size)
        assertEquals(setOf("阿卡丽（K/DA）", "阿卡丽（真实伤害）"), akaliVariants.map { it.name }.toSet())
        assertEquals(2, akaliVariants.map { it.id }.distinct().size)
        assertTrue(catalog.source.contains("third_party_unverified"))
        assertTrue(catalog.source.contains("app-local IDs"))
    }

    @Test fun loadsOnlyPinnedCnChampionCatalog() {
        val catalog = ChampionCatalogLoader.parse(json())
        assertNotNull(catalog)
        assertEquals(5, catalog!!.entries.size)
        assertEquals(3, catalog.nameToEntry()["布隆"]!!.cost)
        assertEquals("unit_a", catalog.nameToEntry()["妮蔻安可"]!!.id)
    }

    @Test fun rejectsTftCnProductEvenWhenSetAndPatchMatch() {
        assertNull(ChampionCatalogLoader.parse(json().replace("\"productId\":\"jcc_cn\"", "\"productId\":\"tft_cn\"")))
    }

    @Test fun rejectsNonCnRegion() {
        assertNull(ChampionCatalogLoader.parse(json().replace("\"region\":\"CN\"", "\"region\":\"TW\"")))
    }

    @Test fun rejectsStalePatchDuplicateIdsAndAmbiguousAliases() {
        assertNull(ChampionCatalogLoader.parse(json(patch = "19.2")))
        val duplicateId = """{"id":"same","name":"甲","cost":1},{"id":"same","name":"乙","cost":2}"""
        val duplicateAlias = """{"id":"a","name":"甲","cost":1,"aliases":["共同名"]},{"id":"b","name":"乙","cost":2,"aliases":["共同名"]}"""
        assertNull(ChampionCatalogLoader.parse(json(data = duplicateId)))
        assertNull(ChampionCatalogLoader.parse(json(data = duplicateAlias)))
    }

    @Test fun mapsFiveDistinctOcrNamesToFiveShopSlots() {
        val catalog = ChampionCatalogLoader.parse(json())!!
        val lines = listOf(
            OcrLine("妮蔻", 10, 10, 55, 32, .98f),
            OcrLine("奥拉夫", 110, 10, 160, 32, .97f),
            OcrLine("瑟提", 210, 10, 250, 32, .96f),
            OcrLine("韦鲁斯", 310, 10, 360, 32, .96f),
            OcrLine("布隆", 410, 10, 450, 32, .98f)
        )
        val result = ShopChampionParser.parse(lines, 500, catalog)
        assertTrue(result.complete)
        assertEquals(listOf("unit_a", "unit_b", "unit_c", "unit_d", "unit_e"), result.slots.map { it.unitId })
        assertEquals(listOf(1, 1, 1, 1, 3), result.slots.map { it.cost })
    }

    @Test fun parsesFiveStableCandidateSlotsButKeepsResultDiagnostic() {
        val row = ShopChampionDiagnostics.RowHypothesis(
            candidates = (0..4).map { i ->
                ShopChampionDiagnostics.Candidate(
                    championId = "unit_${i}",
                    championName = "弈子${i}",
                    cost = i + 1,
                    normalizedCenterX = 0.08f + i * 0.21f,
                    normalizedCenterY = 0.82f + (i % 2) * 0.003f,
                    confidence = 0.94f,
                    text = "弈子${i}"
                )
            },
            normalizedCenterY = 0.821f,
            verticalBand = "bottom",
            spacingCoefficientOfVariation = 0.01f
        )
        val result = ShopChampionParser.parseStableCandidateRow(row)
        assertTrue(result.complete)
        assertEquals((0..4).map { "unit_${it}" }, result.slots.map { it.unitId })
        assertEquals((1..5).toList(), result.slots.map { it.cost })
        assertTrue(result.reason.contains("尚未确认商店"))
    }

    @Test fun rejectsLowConfidenceAndUnstableCandidateRows() {
        val lowConfidence = ShopChampionDiagnostics.RowHypothesis(
            candidates = (0..4).map { i ->
                ShopChampionDiagnostics.Candidate("unit_${i}", "弈子${i}", 2,
                    0.08f + i * 0.21f, 0.82f, if (i == 2) 0.50f else 0.95f, "弈子${i}")
            },
            normalizedCenterY = 0.82f, verticalBand = "bottom",
            spacingCoefficientOfVariation = 0.01f
        )
        assertFalse(ShopChampionParser.parseStableCandidateRow(lowConfidence).complete)
        val unstable = lowConfidence.copy(
            candidates = lowConfidence.candidates.mapIndexed { i, c ->
                c.copy(normalizedCenterX = 0.08f + i * 0.21f,
                    normalizedCenterY = if (i == 4) 0.90f else 0.82f,
                    confidence = 0.95f)
            }
        )
        assertFalse(ShopChampionParser.parseStableCandidateRow(unstable).complete)
    }

    @Test fun refusesTwoDifferentChampionNamesInOneSlot() {
        val catalog = ChampionCatalogLoader.parse(json())!!
        val lines = listOf(
            OcrLine("妮蔻", 10, 10, 55, 32, .98f),
            OcrLine("奥拉夫", 20, 40, 70, 62, .97f)
        )
        val result = ShopChampionParser.parse(lines, 500, catalog)
        assertFalse(result.complete)
        assertNull(result.slots[0].unitId)
        assertTrue(result.reason.contains("多个不同弈子"))
    }

    @Test fun ignoresLowConfidenceAndOutOfCropLines() {
        val catalog = ChampionCatalogLoader.parse(json())!!
        val lines = listOf(
            OcrLine("妮蔻", 10, 10, 55, 32, .50f),
            OcrLine("奥拉夫", 510, 10, 560, 32, .99f)
        )
        val result = ShopChampionParser.parse(lines, 500, catalog)
        assertFalse(result.complete)
        assertTrue(result.slots.all { it.unitId == null })
    }

    @Test fun calibratedCropKeepsSingleGlyphIdentityExactOnly() {
        val catalog=ChampionCatalogLoader.parse(json(data="""{"id":"vi","name":"蔚","cost":5}"""))!!
        fun parse(text: String, confidence: Float=.99f) = ShopChampionParser.parse(
            listOf(OcrLine(text,10,10,30,32,confidence)),500,catalog)
        assertEquals("vi",parse("蔚").slots[0].unitId)
        assertNull(parse("蔚蓝").slots[0].unitId)
        assertNull(parse("蔚",.89f).slots[0].unitId)
        assertNull(parse("蔚",Float.NaN).slots[0].unitId)
        assertNull(parse("蔚",1.1f).slots[0].unitId)
    }
}
