package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class ShopTargetedNameRetryTest {
    private val cal=ShopRegionCalibration("cal","build",1600f/720f,.12f,.25f,.95f,.50f,
        listOf(.20f,.36f,.52f,.68f,.84f),310f/720f,.05f,.05f,true)
    private fun anchor(slot:Int)=ShopChampionDiagnostics.Candidate("unit$slot","弈子$slot",2,
        (292f+256f*slot+35f)/1600f,310f/720f,.97f,"弈子$slot",70f/1600f,24f/720f)
    private val coverage=ShopNameCoverage.Result(listOf(
        ShopNameCoverage.Slot(0,ShopNameCoverage.State.EXACT,ShopNameCoverage.Key("unit0",2)),
        ShopNameCoverage.Slot(1,ShopNameCoverage.State.NO_LABEL),
        ShopNameCoverage.Slot(2,ShopNameCoverage.State.EXACT,ShopNameCoverage.Key("unit2",2)),
        ShopNameCoverage.Slot(3,ShopNameCoverage.State.UNRENDERED),
        ShopNameCoverage.Slot(4,ShopNameCoverage.State.WEAK)))
    @Test fun wideNameCropsRequireTwoSameRowAnchorsAndSkipBlockedSlots() {
        val crops=ShopTargetedNameRetry.plan(cal,coverage,listOf(anchor(0),anchor(2)),1600,720)
        assertEquals(listOf(1,4),crops.map { it.slot })
        for (c in crops) {
            assertTrue(c.left <= 292+256*c.slot)
            assertTrue(c.right >= 462+256*c.slot)
            assertTrue(c.right < 492+256*c.slot)
            assertTrue(c.top <= 292 && c.bottom >= 325)
        }
        assertTrue(ShopTargetedNameRetry.plan(cal,coverage,listOf(anchor(0)),1600,720).isEmpty())
        assertTrue(ShopTargetedNameRetry.plan(cal,coverage,listOf(anchor(0),anchor(2)),640,288).isEmpty())
        assertTrue(ShopTargetedNameRetry.plan(cal,coverage,listOf(anchor(0),
            anchor(2).copy(normalizedCenterX=anchor(2).normalizedCenterX+.025f)),1600,720).isEmpty())
    }
    @Test fun retryOnlyOffersUniqueExactCatalogueIdentityAtHighConfidence() {
        val catalog=ChampionCatalog("19","19.2d","zh_CN","fixture",listOf(
            ChampionCatalogEntry("vi","蔚",5,emptyList()),
            ChampionCatalogEntry("renata","烈娜塔·戈拉斯克",2,listOf("烈娜塔"))
        ),GameDataIdentity.PRODUCT_JCC_CN,GameDataIdentity.REGION_CN)
        assertEquals(ShopNameCoverage.Key("vi",5),ShopTargetedNameRetry.exactCandidate(catalog,"蔚" to .95f))
        assertEquals(ShopNameCoverage.Key("renata",2),ShopTargetedNameRetry.exactCandidate(catalog,"烈娜塔戈拉斯克" to .96f))
        assertNull(ShopTargetedNameRetry.exactCandidate(catalog,"购买蔚" to .99f))
        assertNull(ShopTargetedNameRetry.exactCandidate(catalog,"蔚" to .89f))
    }
}
