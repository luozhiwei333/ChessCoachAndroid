package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Test

class ShopTrialTest {
    private val offer = ShopTrial.Offer("s", "cal", "贾克斯", 2, 10, .22f, .3f, 2.2f, "2-1", (0..4).map { ShopNameCoverage.Key("unit$it", 2) }, 2)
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
            offer.copy(calibration="new"), offer.copy(x=.3f), offer.copy(stage="2-2"), offer.copy(quote=offer.quote.mapIndexed { i, key -> if (i == 4) key.copy(championId="other") else key }))) {
            val gate = ShopTrial()
            gate.press(first, 1000)
            assertEquals(ShopTrial.Decision.REVIEW, gate.press(next.copy(offer=other), 2000))
        }
    }
    @Test fun rejectsMissingStaleFutureUnaffordableAndInvalid() {
        for (sample in listOf(null, first.copy(captured=2500), first.copy(offer=offer.copy(gold=1)),
            first.copy(offer=offer.copy(y=.8f)), first.copy(offer=offer.copy(x=Float.NaN)),
            first.copy(offer=offer.copy(displayedPrice=null)), first.copy(offer=offer.copy(displayedPrice=3)))) {
            val gate = ShopTrial()
            assertEquals(ShopTrial.Decision.BLOCKED, gate.press(sample, 2000))
        }
        assertEquals(ShopTrial.Decision.BLOCKED, ShopTrial().press(first, 2401))
    }

    @Test fun invalidationRejectsLateFramesAndClearsReviewWithoutUnlockingSent() {
        val gate = ShopTrial()
        gate.publish(first, 0)
        assertEquals(ShopTrial.Decision.REVIEW, gate.press(first, 1000))
        assertEquals(true, gate.needsFreshFrame(1001))
        assertEquals(false, gate.needsFreshFrame(7001))
        gate.invalidate()
        assertEquals(false, gate.needsFreshFrame(1001))
        gate.publish(next, 0)
        assertEquals(null, gate.latestSample)
        assertEquals(ShopTrial.Decision.BLOCKED, gate.press(next, 2000))
        val newFirst = first.copy(generation = gate.generation(), captured = 2100)
        val newNext = next.copy(generation = gate.generation(), captured = 3000)
        gate.publish(newFirst, gate.generation())
        assertEquals(ShopTrial.Decision.REVIEW, gate.press(newFirst, 2200))
        assertEquals(ShopTrial.Decision.SEND, gate.press(newNext, 3100))
        gate.invalidate()
        assertEquals(ShopTrial.Decision.LOCKED, gate.press(null, 3200))
    }

    @Test fun missingQuoteClearsArmedReview() {
        val gate = ShopTrial()
        gate.press(first, 1000)
        gate.publish(null, 0)
        assertEquals(ShopTrial.Decision.REVIEW, gate.press(next, 2000))
    }

    @Test fun goldEvidenceNeverTreatsUnrelatedChangesAsExpectedDebit() {
        val gate = ShopTrial()
        val pending = ShopTrial.Pending(next, 2100L)
        fun observe(gold: Int?, stage: String? = "2-1", session: String = "s", captured: Long = 2300L,
                    frame: String = "c", now: Long = 2400L) =
            gate.observeGold(pending, session, frame, captured, stage, gold, now)
        assertEquals(ShopTrial.GoldEvidence.EXPECTED_COST, observe(8))
        assertEquals(ShopTrial.GoldEvidence.DIFFERENT_CHANGE, observe(9))
        assertEquals(ShopTrial.GoldEvidence.DIFFERENT_CHANGE, observe(11))
        assertEquals(ShopTrial.GoldEvidence.WAIT, observe(10))
        assertEquals(ShopTrial.GoldEvidence.WAIT, observe(null))
        assertEquals(ShopTrial.GoldEvidence.WAIT, observe(8, stage = null))
        assertEquals(ShopTrial.GoldEvidence.WAIT, observe(8, captured = 2099))
        assertEquals(ShopTrial.GoldEvidence.WAIT, observe(8, frame = "b"))
        assertEquals(ShopTrial.GoldEvidence.WAIT, observe(8, now = 3900))
        assertEquals(ShopTrial.GoldEvidence.CONTEXT_CHANGED, observe(8, stage = "2-2"))
        assertEquals(ShopTrial.GoldEvidence.CONTEXT_CHANGED, observe(8, session = "other"))
        gate.invalidate()
        assertEquals(ShopTrial.GoldEvidence.CONTEXT_CHANGED, observe(8))
    }
}
