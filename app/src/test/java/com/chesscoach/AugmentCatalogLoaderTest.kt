package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class AugmentCatalogLoaderTest {
    private fun json(
        patch: String = "19.2d",
        data: String = """{"id":"aug_001","name":"测试强化符文","description":"获得明确的测试效果。"}"""
    ) = """
        {
          "schemaVersion": 1,
          "setId": "19",
          "gamePatch": "$patch",
          "locale": "zh_CN",
          "productId": "jcc_cn",
          "region": "CN",
          "source": "verified-cn-build",
          "data": [$data]
        }
    """.trimIndent()

    @Test fun acceptsVersionPinnedLocalizedEntryWithDescription() {
        val catalog = AugmentCatalogLoader.parse(json())
        assertNotNull(catalog)
        assertEquals("19", catalog!!.setId)
        assertEquals("19.2d", catalog.gamePatch)
        assertEquals("zh_CN", catalog.locale)
        assertEquals("aug_001", catalog.aliases()["测试强化符文"])
        assertEquals("获得明确的测试效果。", catalog.entries.single().description)
    }

    @Test fun rejectsTftCnCatalogAndNonCnRegion() {
        assertNull(AugmentCatalogLoader.parse(json().replace("\"productId\": \"jcc_cn\"", "\"productId\": \"tft_cn\"")))
        assertNull(AugmentCatalogLoader.parse(json().replace("\"region\": \"CN\"", "\"region\": \"TW\"")))
    }

    @Test fun rejectsWrongPatchOrLocale() {
        assertNull(AugmentCatalogLoader.parse(json(patch = "19.2")))
        assertNull(AugmentCatalogLoader.parse(json().replace("zh_CN", "en_us")))
    }

    @Test fun rejectsMissingDescriptionAndEmptyCatalog() {
        assertNull(AugmentCatalogLoader.parse(json(data = """{"id":"a","name":"名称"}""")))
        assertNull(AugmentCatalogLoader.parse(json(data = "")))
    }

    @Test fun rejectsDuplicateIdsAndNames() {
        val duplicateId = """{"id":"a","name":"甲","description":"效果"},{"id":"a","name":"乙","description":"效果"}"""
        val duplicateName = """{"id":"a","name":"甲","description":"效果"},{"id":"b","name":"甲","description":"效果"}"""
        assertNull(AugmentCatalogLoader.parse(json(data = duplicateId)))
        assertNull(AugmentCatalogLoader.parse(json(data = duplicateName)))
    }

    @Test fun rejectsInvalidJsonAndSchema() {
        assertNull(AugmentCatalogLoader.parse("not-json"))
        assertNull(AugmentCatalogLoader.parse(json().replace("\"schemaVersion\": 1", "\"schemaVersion\": 2")))
    }
}
