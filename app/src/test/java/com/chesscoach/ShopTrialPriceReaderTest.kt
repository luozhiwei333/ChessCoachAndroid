package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class ShopTrialPriceReaderTest {
    private val calibration = ShopRegionCalibration("cal","build",1600f/720f,
        .12f,.25f,.95f,.50f,listOf(.20f,.36f,.52f,.68f,.84f),.43f,.05f,.05f,true)
    // Native recording: name starts around x=292, baseline near y=310.
    private val first = ShopChampionDiagnostics.Candidate("unit","贾克斯",2,
        327f/1600f,310f/720f,.99f,"贾克斯",70f/1600f,24f/720f)

    @Test fun priceCropFollowsSelectedSlotAndRejectsAnotherCenter() {
        for (slot in 0..4) {
            val candidate = first.copy(normalizedCenterX = first.normalizedCenterX + slot * .16f)
            val box = ShopTrialPriceReader.crop(calibration,candidate,1600,720,slot)!!
            assertTrue(507 + slot * 256 in box.left until box.right)
            assertNull(ShopTrialPriceReader.crop(calibration,candidate,1600,720,(slot+1)%5))
        }
        assertNull(ShopTrialPriceReader.crop(calibration,first,1600,720,-1))
        assertNull(ShopTrialPriceReader.crop(calibration,first,1600,720,5))
    }

    @Test fun calibratedCropKeepsActualPriceSeparateFromNameAcrossResolutions() {
        for ((width,height) in listOf(1600 to 720,1280 to 576)) {
            val box=ShopTrialPriceReader.crop(calibration,first,width,height)!!
            val scale=width/1600f
            assertTrue(box.left <= 499*scale && box.right >= 515*scale)
            assertTrue(box.left > 362*scale)
            assertTrue(box.top <= 308*scale && box.bottom >= 322*scale)
        }
        assertNull(ShopTrialPriceReader.crop(calibration,first,640,288))
        assertNull(ShopTrialPriceReader.crop(calibration.copy(verifiedOnDevice=false),first,1280,576))
        assertNull(ShopTrialPriceReader.crop(calibration,first.copy(matchMethod="fuzzy_1_edit"),1280,576))
    }

    @Test fun readsOnlySingleDigitInsideThePriceBoxAndRejectsConflicts() {
        val box=ShopTrialPriceReader.crop(calibration,first,1600,720)!!
        val good=OcrLine("2",499,296,515,325,.97f)
        val wrongLocation=OcrLine("7",100,296,120,325,.99f)
        val merged=OcrLine("贾克斯2",499,296,515,325,.99f)
        assertEquals(2,ShopTrialPriceReader.fromLines(listOf(good,wrongLocation,merged),box,
            1600,720,1600,720).price)
        assertTrue(ShopTrialPriceReader.fromLines(listOf(good,good.copy(text="3")),box,
            1600,720,1600,720).conflict)
        assertNull(ShopTrialPriceReader.fromLines(listOf(good.copy(confidence=.89f)),box,
            1600,720,1600,720).price)
        assertEquals(2,ShopTrialPriceReader.fromLines(listOf(good.copy(left=998,top=592,right=1030,bottom=650)),
            box,3200,1440,1600,720).price)
    }

    @Test fun cropRecognitionNeverAcceptsAnUncertainOrCombinedPrice() {
        assertEquals(3,ShopTrialPriceReader.fromCrop("3" to .95f))
        assertNull(ShopTrialPriceReader.fromCrop("3" to .89f))
        assertNull(ShopTrialPriceReader.fromCrop("33" to .99f))
        assertNull(ShopTrialPriceReader.fromCrop("3元" to .99f))
        assertNull(ShopTrialPriceReader.fromCrop("0" to .99f))
        assertNull(ShopTrialPriceReader.fromCrop("3" to Float.NaN))
    }

    @Test fun longerVisibleNameStillLeavesASeparatePriceCrop() {
        val long=first.copy(normalizedCenterX=377f/1600f, normalizedBoxWidth=170f/1600f)
        val box=ShopTrialPriceReader.crop(calibration,long,1600,720)!!
        assertTrue(box.left > 462)
        assertTrue(box.left <= 499 && box.right >= 515)
        assertNull(ShopTrialPriceReader.crop(calibration,
            long.copy(normalizedCenterX=392f/1600f, normalizedBoxWidth=200f/1600f),1600,720))
    }

    @Test fun rightShiftIsBoundedAndOnlyForUncertainPrimaryReading() {
        val box=ShopTrialPriceReader.crop(calibration,first,1280,576)!!
        val shifted=ShopTrialPriceReader.shiftedRight(box,calibration,1280)!!
        assertTrue(shifted.left > box.left)
        assertEquals(box.right-box.left,shifted.right-shifted.left)
        assertNull(ShopTrialPriceReader.shiftedRight(box.copy(left=1260,right=1280),calibration,1280))
        assertTrue(ShopTrialPriceReader.canTryShift(null,false,1000,100,1080))
        assertFalse(ShopTrialPriceReader.canTryShift(3,false,1000,100,1080))
        assertFalse(ShopTrialPriceReader.canTryShift(null,true,1000,100,1080))
        assertFalse(ShopTrialPriceReader.canTryShift(null,false,1000,100,1121))
        assertFalse(ShopTrialPriceReader.canTryShift(null,false,1000,1,1152))
    }
}
