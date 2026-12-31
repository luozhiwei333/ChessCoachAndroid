package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Test

class ShopTrialTest {
    private val offer = ShopTrial.Offer("s", "cal", "贾克斯", 2, 10, .22f, .3f, 2.2f)
    private val first = ShopTrial.Sample(offer, "a", 900L)
    private val next = ShopTrial.Sample(offer, "b", 1800L)
    @Test fun requiresNewCaptureAndLocksAfterOneAttempt() {
        val gate = ShopTrial()
        assertEquals(ShopTrial.Decision.REVIEW, gate.press(first, 1000))
        assertEquals(ShopTrial.Decision.WAIT, gate.press(first, 1900))
        assertEquals(ShopTrial.Decision.WAIT, gate.press(next.copy(captured = 990), 1900))
        assertEquals(ShopTrial.Decision.SEND, gate.press(next, 2000))
        assertEquals(ShopTrial.Decision.LOCKED, gate.press(next, 2100))
    }
    @Test fun changesAlwaysRequireReview() {
        for (other in listOf(offer.copy(session="b"), offer.copy(name="巴德"), offer.copy(gold=9),
            offer.copy(calibration="new"), offer.copy(x=.3f))) {
            val gate = ShopTrial()
            gate.press(first, 1000)
            assertEquals(ShopTrial.Decision.REVIEW, gate.press(next.copy(offer=other), 2000))
        }
    }
    @Test fun rejectsMissingStaleFutureUnaffordableAndInvalid() {
        for (sample in listOf(null, first.copy(captured=2500), first.copy(offer=offer.copy(gold=1)),
            first.copy(offer=offer.copy(y=.8f)), first.copy(offer=offer.copy(x=Float.NaN)))) {
            val gate = ShopTrial()
            assertEquals(ShopTrial.Decision.BLOCKED, gate.press(sample, 2000))
        }
        assertEquals(ShopTrial.Decision.BLOCKED, ShopTrial().press(first, 2401))
    }
}
