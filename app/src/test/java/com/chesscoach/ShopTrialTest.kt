package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Test

class ShopTrialTest {
    private val offer = ShopTrial.Offer("s", "cal", "贾克斯", 2, 10, .22f, .3f, 2.2f, "2-1", (0..4).map { ShopNameCoverage.Key("unit$it", 2) }, 2)
    private val first = ShopTrial.Sample(offer, "a", 900L)
    private val next = ShopTrial.Sample(offer, "b", 1800L)
    private val target = ChampionCatalogEntry("unit0", "贾克斯", 2, emptyList())

    private fun auto(gate: ShopTrial = ShopTrial()) =
        AutoShopOnce.start(gate, "s", "unit0|a", target, 500L)!!

    private fun AutoShopOnce.feed(input: ShopTrial.Sample?, now: Long, clear: Boolean = true): AutoShopOnce.State {
        val sample = input?.copy(generation = gate.generation())
        gate.publish(sample, gate.generation())
        return evaluate(gate, "s", token, now, sample, clear)
    }

    @Test fun autoRequiresIndependentPublishedQuotesAndLocksExactlyOnce() {
        val request = auto()
        assertEquals(AutoShopOnce.State.SEARCH, request.feed(null, 700))
        assertEquals(AutoShopOnce.State.VERIFY, request.feed(first, 1000))
        assertEquals(AutoShopOnce.State.VERIFY, request.feed(first, 1800))
        assertEquals(AutoShopOnce.State.SEND, request.feed(next, 1900))
        assertEquals(AutoShopOnce.State.STOP, request.feed(next, 2000))
        assertEquals(null, AutoShopOnce.start(request.gate, "s", request.token, target, 2100))
    }

    @Test fun autoDoesNotInheritManualReviewOrAuthorizeManualSecondPress() {
        val gate = ShopTrial()
        gate.pressTarget(first, 1000, "unit0|a", target)
        val request = AutoShopOnce.start(gate, "s", "unit0|a", target, 1100)!!
        assertEquals(AutoShopOnce.State.VERIFY, request.feed(next, 1900))
        request.cancel()
        val third = next.copy(frame="c", captured=2700, generation=gate.generation())
        assertEquals(ShopTrial.Decision.REVIEW,gate.pressTarget(third, 2800, "unit0|a", target))
        assertEquals(AutoShopOnce.State.STOP,request.feed(third,2800))
    }

    @Test fun autoAbortsOnBalanceChangePriceLossOcclusionOrMissingFrame() {
        for (mode in 0..5) {
            val request = auto()
            assertEquals(AutoShopOnce.State.VERIFY, request.feed(first, 1000))
            val changed = when (mode) {
                0 -> next.copy(offer=offer.copy(gold=1))
                1 -> next.copy(offer=offer.copy(displayedPrice=null))
                2 -> next.copy(offer=offer.copy(stage="2-2"))
                3 -> null
                4 -> next.copy(offer=offer.copy(gold=9))
                else -> next
            }
            assertEquals(AutoShopOnce.State.STOP,request.feed(changed,1900,mode != 5))
            assertEquals(AutoShopOnce.State.STOP,request.feed(next,2000))
        }
    }

    @Test fun autoRejectsExpiredFramesAndPreAuthorizationCaptures() {
        assertEquals(AutoShopOnce.State.STOP,auto().feed(first.copy(captured=500),1000))
        assertEquals(AutoShopOnce.State.STOP,auto().feed(first,2401))
        assertEquals(AutoShopOnce.State.STOP,auto().feed(first.copy(captured=30400),30500))
        val request = auto()
        request.feed(first,1000)
        assertEquals(AutoShopOnce.State.STOP,request.feed(next.copy(captured=6900),7001))
    }

    @Test fun autoRejectsChangedOwnerTokenSessionAndCalibration() {
        val request = auto()
        assertEquals(false, request.current(ShopTrial(),"s",request.token,800))
        assertEquals(false, request.current(request.gate,"other",request.token,800))
        assertEquals(false, request.current(request.gate,"s","unit0|b",800))
        request.gate.invalidate()
        assertEquals(AutoShopOnce.State.STOP,request.feed(first,1000))
    }

    @Test fun everySlotRequiresSameIndependentOfferAndUsesSelectedLabelForReceipt() {
        for (slot in 0..4) {
            val request = auto()
            val row = offer.quote.toMutableList().apply {
                this[0] = offer.quote[slot]
                this[slot] = offer.quote[0]
            }
            val chosen = offer.copy(slot=slot, quote=row, x=.16f+slot*.16f)
            assertEquals(slot,request.slotFor(row))
            assertEquals(AutoShopOnce.State.VERIFY,request.feed(first.copy(offer=chosen),1000))
            assertEquals(AutoShopOnce.State.SEND,request.feed(next.copy(offer=chosen),1900))
            val after = ShopNameCoverage.Result(row.mapIndexed { i,key ->
                if (i == slot) ShopNameCoverage.Slot(i, ShopNameCoverage.State.NO_LABEL)
                else ShopNameCoverage.Slot(i, ShopNameCoverage.State.EXACT, key)
            })
            assertEquals(ShopNameCoverage.FirstLabelChange.ABSENT_WITH_OTHERS_UNCHANGED,
                after.compareFirstAfter(row,slot))
            assertEquals(ShopNameCoverage.FirstLabelChange.INCONCLUSIVE,
                after.compareFirstAfter(row,(slot+1)%5))
        }
    }

    @Test fun duplicateTargetsNeverAuthorizeAnotherSlotOrMissingPrice() {
        val request = auto()
        val row = List(5) { offer.quote.first() }
        assertEquals(0,request.slotFor(row))
        assertEquals(-1,request.slotFor(row.take(4)))
        assertEquals(-1,request.slotFor(row.map { it.copy(cost=3) }))
        assertEquals(AutoShopOnce.State.STOP,
            request.feed(first.copy(offer=offer.copy(quote=row,slot=2)),1000))
        assertEquals(false, ShopTrial().valid(first.copy(offer=offer.copy(slot=5)),1000))
    }

    @Test fun delayedCallbackMustMeetElapsedDeadlineEvenBeforeTimerRuns() {
        val attempt = ShopTrial.Dispatch(ShopTrial(), next, "unit0|a", 2000)
        assertEquals(false, attempt.withinDeadline(1999))
        assertEquals(true, attempt.withinDeadline(2000))
        assertEquals(true, attempt.withinDeadline(3999))
        assertEquals(false, attempt.withinDeadline(4000))
        assertEquals(false, attempt.withinDeadline(20000))
    }

    @Test fun dispatchDoesNotBelongToReplacementSessionSelectionOrCalibration() {
        val gate = ShopTrial()
        val attempt = ShopTrial.Dispatch(gate, next, "unit0|a", 2000)
        assertEquals(true, attempt.current(gate, "s", "unit0|a"))
        assertEquals(false, attempt.current(ShopTrial(), "s", "unit0|a"))
        assertEquals(false, attempt.current(gate, "new", "unit0|a"))
        assertEquals(false, attempt.current(gate, "s", "unit0|b"))
        assertEquals(false, attempt.current(gate, "s", null))
        gate.invalidate()
        assertEquals(false, attempt.current(gate, "s", "unit0|a"))
    }

    private fun ShopTrial.row(at: Long, token: String = "unit0|a", now: Long = at + 700,
                              stage: String = "2-1", generation: Long = 0L) =
        observeUnstableRow(generation,"s","cal",stage,offer.quote,token,at,now)

    @Test fun staticShopGetsBoundedFollowupsWithoutArmingOrPublishing() {
        val gate = ShopTrial()
        var last = 1000L
        fun due(now: Long, busy: Boolean = false) = isOcrDue(last, now, busy) {
            gate.needsRowFrame(last, now, "s") { "unit0|a" }
        }
        repeat(3) {
            gate.row(last)
            assertEquals(false, due(last + 1199))
            assertEquals(false, due(last + 1200, busy = true))
            assertEquals(true, due(last + 1200))
            last += 1200
            assertEquals(false, due(last + 1200))
        }
        gate.row(last)
        assertEquals(false, due(last + 1200))
        assertEquals(true, due(last + 5000))
        last += 5000
        gate.row(last)
        assertEquals(false, due(last + 1200))
        assertEquals(null, gate.latestSample)
        assertEquals(false, gate.needsFreshFrame(last))
    }

    @Test fun staleSelectionSessionAndInvalidationCannotRequestExtraOcr() {
        val gate = ShopTrial()
        fun needs() = gate.needsRowFrame(1000, 2501, "s") { "unit0|a" }
        gate.row(1000, now = 2501)
        gate.row(1000, token = "unit1|x")
        assertEquals(false, needs())
        gate.row(1000, now = 2500)
        assertEquals(true, needs())
        assertEquals(false, gate.needsRowFrame(1000, 2501, "s") { "unit0|b" })
        assertEquals(false, gate.needsRowFrame(1000, 2501, "other") { "unit0|a" })
        assertEquals(false, gate.needsRowFrame(1000, 6000, "s") { "unit0|a" })
        gate.invalidate()
        gate.row(1000)
        assertEquals(false, needs())
    }

    @Test fun changedStageCannotRestartBurstEarlyAndFullQuoteStopsFollowup() {
        val gate = ShopTrial()
        gate.row(1000)
        gate.row(2200, stage = "2-2")
        assertEquals(false, gate.needsRowFrame(2200,3400,"s") { "unit0|a" })
        gate.row(6200, stage = "2-2")
        assertEquals(true, gate.needsRowFrame(6200,7400,"s") { "unit0|a" })
        gate.publish(next.copy(captured = 6200L), 0)
        assertEquals(false, gate.needsRowFrame(6200,7400,"s") { "unit0|a" })
    }

    @Test fun previewOnlyUsesFreshPublishedExactTargetAndNeverArms() {
        val gate = ShopTrial()
        fun hint(now: Long) = gate.hint(first, now, "unit0|a", target)
        assertEquals(null, hint(1000))
        gate.publish(first, 0)
        assertEquals(null, gate.hint(first, 1000, null, target))
        assertEquals(null, gate.hint(first, 1000, "unit0|a", target.copy(cost = 3)))
        assertEquals(null, gate.hint(first.copy(), 1000, "unit0|a", target))
        assertEquals(true, hint(1000)?.text?.contains("可按试购"))
        assertEquals(1L, hint(2400)?.refreshMs)
        assertEquals(null, hint(2401))
        assertEquals(false, gate.needsFreshFrame(1000))
    }

    @Test fun previewTracksIndependentFrameAndDoesNotConsumeConfirmation() {
        val gate = ShopTrial()
        gate.publish(first, 0)
        assertEquals(ShopTrial.Decision.REVIEW, gate.pressTarget(first, 1000, "unit0|a", target))
        assertEquals(true, gate.hint(first, 1800, "unit0|a", target)?.text?.contains("等待"))
        gate.publish(next, 0)
        assertEquals(true, gate.hint(next, 1900, "unit0|a", target)?.text?.contains("再按"))
        assertEquals(true, gate.hint(next, 1900, "unit0|b", target)?.text?.contains("可按试购"))
        assertEquals(ShopTrial.Decision.SEND, gate.pressTarget(next, 1900, "unit0|a", target))
        assertEquals(null, gate.hint(next, 1900, "unit0|a", target))
    }

    @Test fun lostQuoteAndExpiredReviewCannotInviteSecondPress() {
        val gate = ShopTrial()
        gate.publish(first, 0)
        gate.pressTarget(first, 1000, "unit0|a", target)
        val late = next.copy(captured = 6800L)
        gate.publish(late, 0)
        assertEquals(2L, gate.hint(late, 6999, "unit0|a", target)?.refreshMs)
        assertEquals(true, gate.hint(late, 7001, "unit0|a", target)?.text?.contains("可按试购"))
        gate.publish(null, 0)
        assertEquals(null, gate.hint(late, 7002, "unit0|a", target))
        gate.publish(late, 0)
        gate.invalidate()
        assertEquals(null, gate.hint(late, 7003, "unit0|a", target))
    }

    @Test fun chosenTargetRequiresExactIdentityNameAndPrice() {
        val gate = ShopTrial()
        for (entry in listOf(null, target.copy(id = "unit1"), target.copy(name = "其他"), target.copy(cost = 3))) {
            assertEquals(ShopTrial.Decision.BLOCKED, gate.pressTarget(first, 1000, "${entry?.id}|a", entry))
        }
        for (token in listOf(null, "", "unit0", "unit0|", "unit1|x")) {
            assertEquals(ShopTrial.Decision.BLOCKED, gate.pressTarget(first, 1000, token, target))
        }
    }

    @Test fun reselectingRequiresNewReviewAndNeverUnlocksSentTrial() {
        val gate = ShopTrial()
        assertEquals(ShopTrial.Decision.REVIEW, gate.pressTarget(first, 1000, "unit0|a", target))
        assertEquals(ShopTrial.Decision.REVIEW, gate.pressTarget(next, 1900, "unit0|b", target))
        val third = next.copy(frame = "c", captured = 2700L)
        assertEquals(ShopTrial.Decision.SEND, gate.pressTarget(third, 2800, "unit0|b", target))
        assertEquals(ShopTrial.Decision.LOCKED, gate.pressTarget(third, 2900, "unit0|c", target))
    }

    @Test fun wrongTargetCancelsPendingConfirmation() {
        val gate = ShopTrial()
        assertEquals(ShopTrial.Decision.REVIEW, gate.pressTarget(first, 1000, "unit0|a", target))
        assertEquals(ShopTrial.Decision.BLOCKED, gate.pressTarget(next.copy(offer = offer.copy(name = "其他")), 1900, "unit0|a", target))
        assertEquals(ShopTrial.Decision.REVIEW, gate.pressTarget(next, 2000, "unit0|a", target))
    }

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

    @Test fun intermediateOfferChangeCancelsReviewEvenIfTheFirstOfferReturns() {
        val gate = ShopTrial()
        gate.publish(first, 0)
        gate.press(first, 1000)
        gate.publish(next.copy(offer = offer.copy(gold = 11)), 0)
        gate.publish(next, 0)
        assertEquals(ShopTrial.Decision.REVIEW, gate.press(next, 2000))
    }

    private fun afterRow(missing: Boolean) = ShopNameCoverage.Result(offer.quote.mapIndexed { i, key ->
        if (missing && i == 0) ShopNameCoverage.Slot(i, ShopNameCoverage.State.NO_LABEL)
        else ShopNameCoverage.Slot(i, ShopNameCoverage.State.EXACT, key)
    })

    @Test fun duplicateOrEarlierCaptureCannotCorroborateAbsence() {
        val p = ShopTrial.Pending(next, 2100)
        fun read(id: String, t: Long) = p.repeatedChange(id, t,
            ShopTrial.GoldEvidence.EXPECTED_COST, "cal", afterRow(true), false)
        assertEquals(null, read("b", 2200))
        assertEquals(null, read("c", 2300))
        assertEquals(null, read("c", 2400))
        assertEquals(null, read("d", 2300))
        assertEquals(null, read("d", 2250))
        assertEquals(ShopNameCoverage.FirstLabelChange.ABSENT_WITH_OTHERS_UNCHANGED, read("e", 2600))
    }

    @Test fun retryCalibrationAndDebitDisagreementBreakContinuity() {
        for (mode in 0..4) {
            val p = ShopTrial.Pending(next, 2100)
            fun read(id: String, t: Long, disrupt: Boolean = false) = p.repeatedChange(id, t,
                if (disrupt && mode == 0) ShopTrial.GoldEvidence.WAIT else ShopTrial.GoldEvidence.EXPECTED_COST,
                if (disrupt && mode == 1) "other" else "cal",
                if (disrupt && mode == 2) null else afterRow(!(disrupt && mode == 3)),
                disrupt && mode == 4)
            assertEquals(null, read("c", 2300))
            assertEquals(null, read("d", 2600, true))
            assertEquals(null, read("e", 2900))
            assertEquals(ShopNameCoverage.FirstLabelChange.ABSENT_WITH_OTHERS_UNCHANGED, read("f", 3200))
        }
    }

    @Test fun twoIndependentUnchangedRowsReportOnlyPersistentLabel() {
        val p = ShopTrial.Pending(next, 2100)
        fun read(id: String, t: Long) = p.repeatedChange(id, t,
            ShopTrial.GoldEvidence.EXPECTED_COST, "cal", afterRow(false), false)
        assertEquals(null, read("c", 2300))
        assertEquals(ShopNameCoverage.FirstLabelChange.UNCHANGED, read("d", 2600))
    }

    @Test fun checkOnlyNeverArmsAndCancelsAnEarlierReview() {
        val gate = ShopTrial()
        gate.publish(first, 0)
        assertEquals(true, gate.inspect(1000) { true }.contains("贾克斯"))
        assertEquals(false, gate.needsFreshFrame(1000))
        assertEquals(ShopTrial.Decision.REVIEW, gate.press(first, 1000))
        gate.inspect(1100) { true }
        assertEquals(ShopTrial.Decision.REVIEW, gate.press(next, 2000))
        assertEquals(ShopTrial.Decision.SEND, gate.press(next.copy(frame="c", captured=2900), 3000))
        gate.inspect(3100) { true }
        assertEquals(ShopTrial.Decision.LOCKED, gate.press(next, 3200))
    }

    @Test fun checkOnlyRejectsOldFramesAndPreservesBlocker() {
        val gate = ShopTrial()
        gate.publish(null, 0, "等待价格")
        assertEquals("等待价格", gate.inspect(1000) { true })
        gate.publish(first, 0)
        assertEquals(false, gate.inspect(1000) { false }.contains("贾克斯"))
        assertEquals(false, gate.inspect(2401) { true }.contains("贾克斯"))
        gate.invalidate()
        gate.publish(first, 0)
        assertEquals(false, gate.inspect(1100) { true }.contains("贾克斯"))
    }

    @Test fun feedbackSurvivesRedrawButExpiresAndIsReplaced() {
        val status = TrialFeedback()
        val gate = ShopTrial()
        status.put(gate, 0, 100, "check")
        assertEquals("check", status.read(gate, 0, 250))
        status.put(gate, 0, 500, "blocked")
        assertEquals("blocked", status.read(gate, 0, 6100))
        assertEquals(null, status.read(gate, 0, 6500))
    }

    @Test fun feedbackCannotCrossTrialOrCalibration() {
        val status = TrialFeedback()
        val gate = ShopTrial()
        status.put(gate, gate.generation(), 100, "review")
        assertEquals(null, status.read(ShopTrial(), 0, 200))
        gate.invalidate()
        assertEquals(null, status.read(gate, gate.generation(), 200))
    }
}
