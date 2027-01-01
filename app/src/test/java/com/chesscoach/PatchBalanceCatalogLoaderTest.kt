package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class PatchBalanceCatalogLoaderTest {
    private fun json(
        patch: String = "19.2d",
        product: String = "jcc_cn",
        data: String = """{"category":"champion","target":"艾希","attribute":"每支箭矢的伤害","before":"35/53/80","after":"33/50/76","unit":"数值"}"""
    ) = """
        {
          "schemaVersion":1,
          "setId":"19",
          "gamePatch":"$patch",
          "locale":"zh_CN",
          "productId":"$product",
          "region":"CN",
          "source":"official CN patch notes",
          "sourceUrl":"https://example.com/patch",
          "changes":[$data]
        }
    """.trimIndent()

    @Test fun loadsPatchPinnedJccCnChanges() {
        val catalog = PatchBalanceCatalogLoader.parse(json())
        assertNotNull(catalog)
        assertEquals("19.2d", catalog!!.gamePatch)
        assertEquals("jcc_cn", catalog.productId)
        assertEquals("33/50/76", catalog.changesFor("champion", "艾希").single().after)
    }

    @Test fun rejectsTftAndWrongPatch() {
        assertNull(PatchBalanceCatalogLoader.parse(json(product = "tft_cn")))
        assertNull(PatchBalanceCatalogLoader.parse(json(patch = "19.2")))
    }

    @Test fun rejectsMissingSourceAndInvalidUrl() {
        assertNull(PatchBalanceCatalogLoader.parse(json().replace("official CN patch notes", "")))
        assertNull(PatchBalanceCatalogLoader.parse(json().replace("https://example.com/patch", "http://example.com/patch")))
    }

    @Test fun rejectsDuplicateKeysAndMalformedChanges() {
        val duplicate = """{"category":"item","target":"装备","attribute":"效果","before":"1","after":"2","unit":"数值"},{"category":"item","target":"装备","attribute":"效果","before":"2","after":"3","unit":"数值"}"""
        assertNull(PatchBalanceCatalogLoader.parse(json(data = duplicate)))
        assertNull(PatchBalanceCatalogLoader.parse(json(data = """{"category":"augment","target":"强化","attribute":"效果","before":"1","after":"2","unit":"数值"}""")))
    }

    @Test fun packagedPatchDoesNotInventUnspecifiedChampionUnits() {
        val file = java.io.File("src/main/assets/s19_19_2d_balance_overrides_zh_cn.json")
        val catalog = requireNotNull(PatchBalanceCatalogLoader.parse(file.readText(Charsets.UTF_8)))
        val champions = catalog.changes.filter { it.category == "champion" }
        assertEquals(14, champions.size)
        val unknown = champions.filter { it.unit == "公告未明确" }
        assertEquals(setOf(
            "俄洛伊|治疗", "萨勒芬妮|伤害", "萨勒芬妮|额外音符伤害",
            "艾希|每支箭矢的伤害", "莫德凯撒|猛击目标伤害", "莫德凯撒|猛击圆形伤害",
            "辛德拉|伤害", "辛德拉|次要伤害", "烬|小提琴伤害"
        ), unknown.map { "${it.target}|${it.attribute}" }.toSet())
        val explicit = champions.filter { it.unit != "公告未明确" }
        assertEquals(mapOf(
            "安妮|护盾值" to "法术加成", "贾克斯|伤害" to "法术加成",
            "伊泽瑞尔|伤害物理加成" to "物理加成", "伊泽瑞尔|伤害法术加成" to "法术加成",
            "烬|伤害物理加成" to "物理加成"
        ), explicit.associate { "${it.target}|${it.attribute}" to it.unit })
    }

    @Test fun packaged19_2dPatchAssetContainsExpectedChanges() {
        val file = java.io.File("src/main/assets/s19_19_2d_balance_overrides_zh_cn.json")
        assertTrue(file.isFile)
        val catalog = PatchBalanceCatalogLoader.parse(file.readText(Charsets.UTF_8))
        assertNotNull(catalog)
        assertEquals(17, catalog!!.changes.size)
        assertEquals("33/50/76", catalog.changesFor("champion", "艾希").single().after)
        assertEquals("5%", catalog.changesFor("item", "投机者之刃").single().after)
    }
}
