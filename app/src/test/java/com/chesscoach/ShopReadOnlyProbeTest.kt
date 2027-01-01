package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class ShopReadOnlyProbeTest {
    private val profile = ShopRegionCalibration("id", "build", 1600f/720, .1f,.05f,.99f,.5f,
        List(5) { (400f+257*it)/1600f }, .33f, .06f, .1f, true)
    private val catalog = ChampionCatalog("19","19.2d","zh_CN","test",
        listOf(ChampionCatalogEntry("a","贾克斯",2, emptyList())), "jcc","cn")
    private val reader = ShopReadOnlyProbe
    @Test fun usesUnscaledSourceAndEnclosesHeldOutLabelStrips() {
        val boxes = reader.crops(profile, "build", 1280,576)
        assertEquals(6, boxes.size)
        assertEquals(ShopReadOnlyProbe.Box(227,230,380,266), boxes.first())
        assertEquals(ShopReadOnlyProbe.Box(393,230,416,266), boxes[1])
        assertEquals(ShopReadOnlyProbe.Box(1049,230,1202,266), boxes.last())
        assertEquals(ShopReadOnlyProbe.Box(284,288,474,332), reader.crops(profile,"build",1600,720).first())
    }
    @Test fun refusesDifferentLayoutBuildOrCalibration() {
        assertTrue(reader.crops(profile,"other",1280,576).isEmpty())
        assertTrue(reader.crops(profile,"build",1280,720).isEmpty())
        assertTrue(reader.crops(profile,"build",640,288).isEmpty())
        for (p in listOf(profile.copy(verifiedOnDevice=false),profile.copy(slotCenterY=.7f),
            profile.copy(slotCentersX=List(5) { .2f }), profile.copy(screenAspectRatio=Float.NaN)))
            assertTrue(reader.crops(p,"build",1280,576).isEmpty())
    }
    @Test fun rejectsOldOrExpiredCaptureEvenIfStartedOnTime() {
        assertFalse(reader.fresh(100,100,110))
        assertFalse(reader.fresh(100,101,100))
        assertTrue(reader.mayStart(100,200,1350))
        assertFalse(reader.mayStart(100,200,1351))
        assertTrue(reader.fresh(100,200,1700))
        assertFalse(reader.fresh(100,200,1701))
        assertFalse(reader.fresh(100,6000,6100))
    }
    @Test fun exactIdentityRequiresSeparateDisplayedDigitAndKeepsSkippedSlotsUnknown() {
        val name = "贾克斯" to .94f
        fun result(digit: Pair<String, Float>?) = reader.summarize(catalog, listOf(name,digit,null,name))
        assertEquals("shop_probe_enexx_match", result("2" to .99f).code)
        assertFalse(result(null).message.contains("贾克斯"))
        assertFalse(result("2" to .89f).message.contains("贾克斯"))
        assertEquals("shop_probe_enexx_conflict",result("1" to .99f).code)
        assertEquals("shop_probe_nxxxx_no_name",
            reader.summarize(catalog,listOf("贾克斯2" to 1f,"2" to 1f)).code)
    }

    @Test fun oldRightPanelBlockedAndCenteredStripClearsShopAndBothHudCorners() {
        assertFalse(reader.clearOfShopAndHud(2560,1152,1640,180,870,750))
        assertTrue(reader.clearOfShopAndHud(2560,1152,845,800,870,330))
        assertTrue(reader.clearOfShopAndHud(1280,576,420,380,440,180))
        assertFalse(reader.clearOfShopAndHud(1280,576,40,380,440,180))
        assertFalse(reader.clearOfShopAndHud(1280,576,820,380,440,180))
        assertFalse(reader.clearOfShopAndHud(1280,576,420,240,440,180))
    }

    @Test fun rejectsOffscreenPortraitAndUnmeasuredStrip() {
        assertFalse(reader.clearOfShopAndHud(576,1280,140,800,300,180))
        assertFalse(reader.clearOfShopAndHud(1280,576,420,380,0,0))
        assertFalse(reader.clearOfShopAndHud(1280,576,420,500,440,180))
        assertFalse(reader.clearOfShopAndHud(1280,576,420,380,Int.MAX_VALUE,180))
    }

    @Test fun retryIsBoundedAndCannotOverrideReliableMismatch() {
        val box = reader.crops(profile,"build",1280,576)[1]
        assertEquals(listOf(398,388),reader.priceRetries(box,1280,576,null).map { it.left })
        assertTrue(reader.priceRetries(box,1280,576,"4" to .90f).isEmpty())
        val readings = listOf("贾克斯" to .99f,"4" to .90f)
        assertEquals("shop_probe_exxxx_conflict",
            reader.summarize(catalog,readings,listOf("2" to .99f)).code)
    }

    @Test fun missingPriceCanRecoverButConflictsAndWeakReadingsStayUnknown() {
        val readings = listOf("贾克斯" to .99f,null)
        fun state(vararg attempts: Pair<String, Float>?) =
            reader.summarize(catalog, readings, attempts.toList()).code
        assertEquals("shop_probe_exxxx_match",state("2" to .95f,null))
        assertEquals("shop_probe_exxxx_conflict",state("2" to .95f,"3" to .93f))
        assertEquals("shop_probe_exxxx_no_price",state("2" to .89f,"22" to .99f))
    }

    @Test fun independentBalanceRequiresPurchaseAnchorAndPixelAgreement() {
        val pixels = MobileHudEvidence("f",1600,720,15,null,null,null,null)
        val marker = OcrLine("购买经验",82,637,177,667,.97f)
        val digits = OcrLine("15",1484,620,1532,656,.98f)
        assertEquals("agree",reader.goldStatus(pixels,listOf(marker,digits)))
        assertEquals("anchor_missing",reader.goldStatus(pixels,listOf(digits)))
        assertEquals("disagree",reader.goldStatus(pixels.copy(gold=16),listOf(marker,digits)))
        assertEquals("pixels_missing",reader.goldStatus(pixels.copy(gold=null),listOf(marker,digits)))
        assertEquals("ocr_missing",reader.goldStatus(pixels,listOf(marker)))
    }

    @Test fun roundBadgeUsesOnlyVerifiedOpenShopRecordingLayout() {
        assertEquals(ShopReadOnlyProbe.Box(459,2,496,22),reader.roundBox(profile,"build",1280,576))
        assertEquals(ShopReadOnlyProbe.Box(574,3,619,27),reader.roundBox(profile,"build",1600,720))
        assertNull(reader.roundBox(profile,"other",1280,576))
        assertNull(reader.roundBox(profile,"build",640,288))
        assertNull(reader.roundBox(profile.copy(verifiedOnDevice=false),"build",1280,576))
        assertNull(reader.roundBox(profile.copy(slotCenterY=.65f),"build",1280,576))
    }

    @Test fun roundRequiresExactHighConfidenceBadgeInsteadOfInferringFromOtherDigits() {
        assertEquals("3-2",reader.readRound("3－2" to .95f))
        assertEquals("3-2",reader.readRound("3 . 2" to .90f))
        for (value in listOf("3-8","0-2","32","3-2 14","阶段3-2","3:2","3-2-1"))
            assertNull(reader.readRound(value to 1f))
        assertNull(reader.readRound("3-2" to .89f))
        assertNull(reader.readRound("3-2" to Float.NaN))
        assertNull(reader.readRound(null))
    }

    @Test fun devicePatternOnlyCarriesExplicitFirstDigitWithAllFiveIdentities() {
        val labels = List(5) { "贾克斯" to .98f }
        val readings = labels.toMutableList().apply { add(1, "" to 0f) }
        val retry = listOf("2" to .96f, null)
        val complete = reader.summarize(catalog,readings,retry)
        assertEquals("shop_probe_eeeee_match",complete.code)
        assertEquals(5,complete.row.size)
        assertEquals(2,complete.firstPrice)
        val missing = reader.summarize(catalog,readings.dropLast(1),retry)
        assertTrue(missing.row.isEmpty())
        assertNull(missing.firstPrice)
        val conflict = reader.summarize(catalog,readings,listOf("2" to .96f,"3" to .97f))
        assertTrue(conflict.row.isEmpty())
        assertNull(conflict.firstPrice)
    }
}
