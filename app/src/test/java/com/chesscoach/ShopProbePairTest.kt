package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class ShopProbePairTest {
    private val a = ShopProbePair.Sample("s","p","v",1280,576,"a",1000,
        List(5) { ShopNameCoverage.Key("id$it",it+1) },listOf(1,2,3,4,5),19,"3-2")
    private val b = a.copy(frame="b",captured=1700)
    private fun outcome(sample: ShopProbePair.Sample) = ShopProbePair.compare(a,sample,2300).outcome

    @Test fun separateFreshFramesAgreeIncludingRepeatedChampions() {
        assertEquals(ShopProbePair.Outcome.COMPLETE,outcome(b))
        val same = a.copy(row=List(5) { a.row[0] }, digits=List(5) { 1 })
        assertEquals(5,ShopProbePair.compare(same,same.copy(frame="b",captured=1700),2300).confirmed)
    }

    @Test fun missingDigitsAreNeverFilledFromCatalogueOrAnotherFrame() {
        val x = a.copy(digits=listOf(1,null,3,4,5))
        val y = b.copy(digits=listOf(1,2,3,4,null))
        assertEquals(ShopProbePair.Comparison(ShopProbePair.Outcome.PARTIAL,3),
            ShopProbePair.compare(x,y,2300))
        for (digits in listOf(listOf(null,2,3,4,5),listOf(1,2,3,4,4),emptyList<Int?>()))
            assertEquals(ShopProbePair.Outcome.INVALID,outcome(b.copy(digits=digits)))
    }

    @Test fun anySlotOrBalanceChangeStopsAgreement() {
        for (i in 0..4) {
            val changed = b.row.toMutableList()
            changed[i] = ShopNameCoverage.Key("different",i+1)
            assertEquals(ShopProbePair.Outcome.ROW,outcome(b.copy(row=changed)))
        }
        assertEquals(ShopProbePair.Outcome.BALANCE,outcome(b.copy(balance=20)))
        assertEquals(ShopProbePair.Outcome.INVALID,outcome(b.copy(balance=-1)))
    }

    @Test fun differentSessionProfileBuildOrSizeCannotPair() {
        for (x in listOf(b.copy(session="other"),b.copy(profile="x"),b.copy(build="v2"),
            b.copy(width=1600),b.copy(height=580)))
            assertEquals(ShopProbePair.Outcome.CONTEXT,outcome(x))
    }

    @Test fun rejectsDuplicatesReversalAndTimeout() {
        for (x in listOf(b.copy(frame="a"),b.copy(captured=1000),b.copy(captured=999)))
            assertEquals(ShopProbePair.Outcome.TIMING,outcome(x))
        assertEquals(ShopProbePair.Outcome.TIMING,ShopProbePair.compare(a,b,3201).outcome)
        assertEquals(ShopProbePair.Outcome.TIMING,ShopProbePair.compare(a,b.copy(captured=2501),3000).outcome)
        assertEquals(ShopProbePair.Outcome.TIMING,ShopProbePair.compare(a,b,1600).outcome)
    }

    @Test fun requiresIndependentRoundOnBothFramesAndRejectsChangedRound() {
        assertEquals(ShopProbePair.Outcome.ROUND_UNKNOWN,outcome(b.copy(round=null)))
        assertEquals(ShopProbePair.Outcome.ROUND_UNKNOWN,
            ShopProbePair.compare(a.copy(round=null),b,2300).outcome)
        assertEquals(ShopProbePair.Outcome.ROUND_CHANGED,outcome(b.copy(round="3-3")))
        assertEquals(ShopProbePair.Outcome.INVALID,outcome(b.copy(round="3-8")))
        assertEquals(ShopProbePair.Outcome.INVALID,outcome(b.copy(round="3－2")))
    }

    @Test fun independentPriceBoxesStayInsideFrameAndBeyondNames() {
        for (i in 1..4) {
            val original = ShopProbePair.extraPriceBox(i,1280,576,false)
            val shifted = ShopProbePair.extraPriceBox(i,1280,576,true)
            assertTrue(original.left > (474+i*257)*1280/1600)
            assertTrue(shifted.left > original.left && shifted.right <= 1280)
            assertEquals(230,shifted.top)
            assertEquals(266,shifted.bottom)
        }
    }
}
