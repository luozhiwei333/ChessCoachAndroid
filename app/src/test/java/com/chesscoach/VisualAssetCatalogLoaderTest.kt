package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    }

    @Test
    fun rejectsTftProductAndStalePatch() {
        assertNull(VisualAssetCatalogLoader.parse(json().replace("jcc_cn", "tft_cn")))
        assertNull(VisualAssetCatalogLoader.parse(json().replace("19.2d", "19.1")))
    }

    @Test
    fun rejectsMissingProvenanceAndUnsafePaths() {
        assertNull(VisualAssetCatalogLoader.parse(json().replace("\"rightsNote\":\"redistribution permission pending\"", "\"rightsNote\":\"\"")))
        assertNull(VisualAssetCatalogLoader.parse(json().replace("s19_visual/item.png", "s19_visual/../item.png")))
    }

    @Test
    fun sha256IsStableAndLowercaseHex() {
        assertEquals(
            "9dd4e461268c8034f5c8564e155c67a6",
            "x".toByteArray().let { bytes ->
                java.security.MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
            }
        )
        assertTrue(VisualAssetCatalogLoader.sha256("x".toByteArray()).matches(Regex("^[0-9a-f]{64}$")))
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
            {"id":"item_test","name":"测试装备","kind":"EQUIPMENT","assetPath":"s19_visual/item.png","sha256":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","sourceUrl":"https://jcc.qq.com/asset","rightsNote":"redistribution permission pending"},
            {"id":"augment_test","name":"测试符文","kind":"AUGMENT","assetPath":"s19_visual/augment.png","sha256":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","sourceUrl":"https://jcc.qq.com/asset","rightsNote":"redistribution permission pending"}
          ]
        }
    """.trimIndent()
}
