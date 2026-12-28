package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualAssetCatalogLoaderTest {
    @Test
    fun acceptsOnlyPinnedJccCnPatchAndTypedAssets() {
        val parsed = VisualAssetCatalogLoader.parse(json())!!
        assertEquals("jcc_cn", parsed.identity.productId)
        assertEquals("19.2d", parsed.identity.gamePatch)
        assertEquals(1, parsed.entries(VisualAssetKind.EQUIPMENT).size)
        assertEquals(1, parsed.entries(VisualAssetKind.AUGMENT).size)
        assertTrue(parsed.entries.single { it.kind == VisualAssetKind.EQUIPMENT }.redistributionAllowed)
        assertFalse(parsed.entries.single { it.kind == VisualAssetKind.AUGMENT }.redistributionAllowed)
    }

    @Test
    fun acceptsExplicitEmptyManifestWithoutInventingTemplates() {
        val source = json()
        val quote = 34.toChar()
        val assetsStart = source.indexOf(quote + "assets" + quote + ":[")
        val emptyJson = source.substring(0, assetsStart) + quote + "assets" + quote + ":[]\n}"
        val empty = VisualAssetCatalogLoader.parse(emptyJson)!!
        assertTrue(empty.entries.isEmpty())
        assertTrue(empty.entries(VisualAssetKind.CHAMPION_PORTRAIT).isEmpty())
    }

    @Test
    fun rejectsTftProductAndStalePatch() {
        assertNull(VisualAssetCatalogLoader.parse(json().replace("jcc_cn", "tft_cn")))
        assertNull(VisualAssetCatalogLoader.parse(json().replace("19.2d", "19.1")))
    }

    @Test
    fun rejectsMissingProvenanceAndUnsafePaths() {
        assertNull(VisualAssetCatalogLoader.parse(json().replace("\"rightsNote\":\"authorized test fixture\"", "\"rightsNote\":\"\"")))
        assertNull(VisualAssetCatalogLoader.parse(json().replace("s19_visual/item.png", "s19_visual/../item.png")))
    }


    @Test
    fun acceptsChampionPortraitOnlyWithChampionIdentityMetadata() {
        val portrait = """
          {"id":"portrait_hero_a_1","name":"Hero A portrait","kind":"CHAMPION_PORTRAIT",
           "assetPath":"s19_visual/hero_a.png",
           "sha256":"cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc",
           "sourceUrl":"https://jcc.qq.com/asset","rightsNote":"authorized test fixture",
           "redistributionAllowed":true,"championId":"hero_a","starLevel":1}
        """.trimIndent()
        val withPortrait = json().replace(
            "\"assets\":[", "\"assets\":[$portrait,")
        val parsed = VisualAssetCatalogLoader.parse(withPortrait)!!
        val entry = parsed.entries(VisualAssetKind.CHAMPION_PORTRAIT).single()
        assertEquals("hero_a", entry.championId)
        assertEquals(1, entry.starLevel)
        assertTrue(entry.redistributionAllowed)
    }

    @Test
    fun rejectsPortraitWithoutChampionIdOrWithInvalidStarLevel() {
        val base = """
          {"id":"portrait_hero_a","name":"Hero A","kind":"CHAMPION_PORTRAIT",
           "assetPath":"s19_visual/hero_a.png",
           "sha256":"cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc",
           "sourceUrl":"https://jcc.qq.com/asset","rightsNote":"authorized test fixture",
           "redistributionAllowed":true,"starLevel":4}
        """.trimIndent()
        assertNull(VisualAssetCatalogLoader.parse(json().replace(
            "\"assets\":[", "\"assets\":[$base,")
        ))
        val missingId = base.replace(",\"starLevel\":4", "")
        assertNull(VisualAssetCatalogLoader.parse(json().replace(
            "\"assets\":[", "\"assets\":[$missingId,")
        ))
    }

    @Test
    fun rejectsUnknownTemplateMode() {
        assertNull(VisualAssetCatalogLoader.parse(
            json().replace("\"redistributionAllowed\":true", "\"redistributionAllowed\":true,\"templateMode\":\"GUESS_MODE\"")
        ))
    }

    @Test
    fun sha256IsStableAndLowercaseHex() {
        assertEquals(
            "2d711642b726b04401627ca9fbac32f5c8530fb1903cc4db02258717921a4881",
            VisualAssetCatalogLoader.sha256("x".toByteArray())
        )
    }

    private fun json(): String = """
        {
          "schemaVersion":1,
          "productId":"jcc_cn",
          "region":"CN",
          "setId":"19",
          "gamePatch":"19.2d",
          "locale":"zh_CN",
          "source":"official client asset extraction; pending item-by-item validation",
          "assets":[
            {"id":"item_test","name":"测试装备","kind":"EQUIPMENT","assetPath":"s19_visual/item.png","sha256":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","sourceUrl":"https://jcc.qq.com/asset","rightsNote":"authorized test fixture","redistributionAllowed":true},
            {"id":"augment_test","name":"测试符文","kind":"AUGMENT","assetPath":"s19_visual/augment.png","sha256":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","sourceUrl":"https://jcc.qq.com/asset","rightsNote":"authorized test fixture","redistributionAllowed":false}
          ]
        }
    """.trimIndent()
}
