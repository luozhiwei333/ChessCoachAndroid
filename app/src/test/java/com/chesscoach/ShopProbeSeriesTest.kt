package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class ShopProbeSeriesTest {
    @Test fun singleModeNeverContinuesAndSeriesHasThreePairsOnly() {
        val complete = ShopProbePair.Outcome.COMPLETE
        assertNull(ShopProbeSeries.start(100,false).next(complete,500))
        val first = ShopProbeSeries.start(100,true)
        val second = first.next(complete,2000)!!
        val third = second.next(complete,4000)!!
        assertEquals(2,second.pairNumber)
        assertEquals(3,third.pairNumber)
        assertNull(third.next(complete,5000))
    }

    @Test fun everyIncompleteOrChangedPairStopsSeries() {
        val first = ShopProbeSeries.start(100,true)
        for (outcome in ShopProbePair.Outcome.values().filter { it != ShopProbePair.Outcome.COMPLETE })
            assertNull(first.next(outcome,1000))
    }

    @Test fun totalDeadlineNeverExtendsAndClockReversalFailsClosed() {
        val first = ShopProbeSeries.start(100,true)
        assertEquals(6000L,first.remainingForPair(100,100))
        assertEquals(0L,first.remainingForPair(100,6100))
        assertEquals(0L,first.remainingForPair(99,100))
        assertEquals(0L,first.remainingForPair(200,199))
        assertEquals(1100L,first.remainingForPair(16000,17000))
        assertEquals(0L,first.remainingForPair(16000,18100))
        assertNull(first.next(ShopProbePair.Outcome.COMPLETE,18100))
    }
}
