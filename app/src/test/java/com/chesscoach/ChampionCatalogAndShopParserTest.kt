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
}
