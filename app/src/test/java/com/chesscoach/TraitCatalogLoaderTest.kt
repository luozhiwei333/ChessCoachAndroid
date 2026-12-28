package com.chesscoach

import org.junit.Assert.*
import java.io.File
import org.junit.Test

class TraitCatalogLoaderTest {
    private fun packagedChampions() = ChampionCatalogLoader.parse(
        File("src/main/assets/s19_champions_zh_cn.json").readText(Charsets.UTF_8)
    )!!

    @Test fun packagedS19TraitCatalogCrossLinksAllChampions() {
        val champions = packagedChampions()
        val asset = File("src/main/assets/s19_traits_zh_cn.json")
        assertTrue("S19 trait asset must exist", asset.isFile)
        val catalog = TraitCatalogLoader.parse(asset.readText(Charsets.UTF_8), champions)
        assertNotNull("Trait membership and champion references must agree", catalog)
        assertEquals(49, catalog!!.entries.size)
        assertEquals(94, champions.entries.size)
        assertTrue(champions.entries.all { it.traits.isNotEmpty() })
        assertEquals(192, catalog.entries.sumOf { it.members.size })
        assertEquals(
            champions.entries.flatMap { it.traits }.sorted(),
            catalog.entries.flatMap { trait -> trait.members.map { trait.name } }.sorted()
        )
    }

    @Test fun rejectsTraitCatalogForWrongProductOrPatch() {
        val asset = File("src/main/assets/s19_traits_zh_cn.json").readText(Charsets.UTF_8)
        assertNull(TraitCatalogLoader.parse(asset.replace("\"productId\": \"jcc_cn\"", "\"productId\": \"tft_cn\""), packagedChampions()))
        assertNull(TraitCatalogLoader.parse(asset.replace("\"gamePatch\": \"19.2d\"", "\"gamePatch\": \"19.2\""), packagedChampions()))
    }

    @Test fun rejectsTraitMemberThatDoesNotMatchChampionCatalog() {
        val asset = File("src/main/assets/s19_traits_zh_cn.json").readText(Charsets.UTF_8)
        val corrupted = asset.replaceFirst("\"championId\": \"jcc_s19_1_01\"", "\"championId\": \"unknown_champion\"")
        assertNotEquals(asset, corrupted)
        assertNull(TraitCatalogLoader.parse(corrupted, packagedChampions()))
    }
}
