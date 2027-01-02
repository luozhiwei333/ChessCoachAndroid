package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.*
import org.junit.Test
import com.chesscoach.ShopTrial.Pending.Report

class TrialBenchEvidenceTest {
    private val geometry = BoardGridGeometryCalibration(
        "g", "build", 2f, .02f, .02f,
        List(28) { NormalizedPoint(.20f + it%7*.08f, .30f + it/7*.10f) },
        List(9) { NormalizedPoint(.10f + it*.09f, .90f) }, true)
    private val context = TrialBenchEvidence.Context(geometry, "empty",
        UnitGroundPointProfile("g","build",2f,.1f,.05f,.02f,.02f,true), 1200,600,"build")
    private fun cells(frame: String, occupied: Set<Int>) = (0..8).map { index ->
        val isOccupied = index in occupied
        BoardCellScanResult(BoardScanRegion.BENCH,index,
            if (isOccupied) BoardScanState.OCCUPIED else BoardScanState.EMPTY,
            frame, if (isOccupied) .8f else .95f)
    }
    private fun snapshot(id: String, t: Long, occupied: Set<Int>,
                         ctx: TrialBenchEvidence.Context = context) =
        TrialBenchEvidence.Snapshot.fromScan(ctx,id,t,cells(id,occupied))!!

    @Test fun oneNewBenchCandidateIsDistinctFromUnchangedOrOtherChanges() {
        val before = snapshot("a",1000,setOf(1,4))
        assertEquals(TrialBenchEvidence.Change.ONE_ADDITION,
            TrialBenchEvidence.compare(before,snapshot("b",2000,setOf(1,2,4))))
        assertEquals(TrialBenchEvidence.Change.UNCHANGED,
            TrialBenchEvidence.compare(before,snapshot("b",2000,setOf(1,4))))
        assertEquals(TrialBenchEvidence.Change.OTHER_CHANGE,
            TrialBenchEvidence.compare(before,snapshot("b",2000,setOf(1,2))))
        assertEquals(TrialBenchEvidence.Change.OTHER_CHANGE,
            TrialBenchEvidence.compare(before,snapshot("b",2000,setOf(1,2,4,5))))
    }

    @Test fun rejectsUnknownDuplicateMissingLowConfidenceOrCrossFrameCells() {
        val cells = cells("a",setOf(1))
        for (invalid in listOf(cells.drop(1),cells + cells[0],
            cells.mapIndexed { i,c -> if (i==0) c.copy(state=BoardScanState.UNKNOWN,confidence=0f) else c },
            cells.mapIndexed { i,c -> if (i==0) c.copy(state=BoardScanState.OCCLUDED) else c },
            cells.mapIndexed { i,c -> if (i==0) c.copy(confidence=.89f) else c },
            cells.mapIndexed { i,c -> if (i==1) c.copy(confidence=.64f) else c },
            cells.mapIndexed { i,c -> if (i==0) c.copy(frameId="other") else c })) {
            assertNull(TrialBenchEvidence.Snapshot.fromScan(context,"a",1000,invalid))
        }
    }

    @Test fun rejectsReusedFrameTimeOrChangedProfileAndMissingCalibration() {
        val before = snapshot("a",1000,setOf(1))
        assertEquals(TrialBenchEvidence.Change.INCONCLUSIVE, TrialBenchEvidence.compare(before,null))
        assertEquals(TrialBenchEvidence.Change.INCONCLUSIVE,
            TrialBenchEvidence.compare(before,snapshot("a",2000,setOf(1,2))))
        assertEquals(TrialBenchEvidence.Change.INCONCLUSIVE,
            TrialBenchEvidence.compare(before,snapshot("b",1000,setOf(1,2))))
        assertEquals(TrialBenchEvidence.Change.INCONCLUSIVE,
            TrialBenchEvidence.compare(before,snapshot("b",2000,setOf(1,2),context.copy(emptyReferenceFrame="new"))))
        assertNull(TrialBenchEvidence.Snapshot.fromScan(context.copy(groundProfile=
            context.groundProfile.copy(verifiedOnDevice=false)),"b",2000,cells("b",setOf(1))))
    }

    private val quote = List(5) { ShopNameCoverage.Key("unit$it", 2) }
    private fun pending(hasBench: Boolean = true): ShopTrial.Pending {
        val offer = ShopTrial.Offer("s","cal","贾克斯",2,10,.22f,.3f,2f,"2-1",quote,2)
        return ShopTrial.Pending(ShopTrial.Sample(offer, "a", 1000L,
            bench = if (hasBench) snapshot("a",1000,setOf(1)) else null), 1200L)
    }

    private fun ShopTrial.Pending.read(t: Long, occupied: Set<Int> = setOf(1,2),
        id: String = "f$t", scan: TrialBenchEvidence.Snapshot? = snapshot(id,t,occupied),
        missing: Boolean = true, retry: Boolean = false,
        gold: ShopTrial.GoldEvidence = ShopTrial.GoldEvidence.EXPECTED_COST
    ): ShopTrial.Pending.Report {
        val row = ShopNameCoverage.Result(quote.mapIndexed { i, key ->
            if (missing && i == 0) ShopNameCoverage.Slot(i, ShopNameCoverage.State.NO_LABEL)
            else ShopNameCoverage.Slot(i, ShopNameCoverage.State.EXACT, key)
        })
        return observePost(id,t,gold,"cal",row,retry,scan)
    }

    @Test fun twoDebitsNeedTheSameAddedSlotOnIndependentFrames() {
        val p = pending()
        assertEquals(Report.WAIT,p.read(1300))
        assertEquals(Report.WAIT,p.read(1400,id="f1300"))
        assertEquals(Report.WAIT,p.read(1500,setOf(1,3)))
        assertEquals(Report.SAME_ADDITION,p.read(1600,setOf(1,3)))
    }

    @Test fun interruptedEvidenceCannotBridgeTwoFrames() {
        for (mode in 0..5) {
            val p = pending()
            assertEquals(Report.WAIT,p.read(1300))
            val interrupted = when (mode) {
                0 -> p.read(1400,scan=null)
                1 -> p.read(1400,scan=snapshot("wrong",1400,setOf(1,2)))
                2 -> p.read(1400,scan=snapshot("f1400",1399,setOf(1,2)))
                3 -> p.read(1400,retry=true)
                4 -> p.read(1400,gold=ShopTrial.GoldEvidence.WAIT)
                else -> p.read(1400,setOf(1))
            }
            assertEquals(Report.WAIT,interrupted)
            assertEquals(Report.WAIT,p.read(1500))
            assertEquals(Report.SAME_ADDITION,p.read(1600))
        }
    }

    @Test fun conflictsReportUnknownAndStopObservation() {
        assertEquals(Report.BENCH_CONFLICT,pending().read(1300,setOf(2)))
        assertEquals(Report.GOLD_CONFLICT,pending().read(1300,gold=ShopTrial.GoldEvidence.DIFFERENT_CHANGE))
        assertEquals(Report.CONTEXT_CHANGED,pending().read(1300,gold=ShopTrial.GoldEvidence.CONTEXT_CHANGED))
        val p = pending()
        assertEquals(Report.WAIT,p.read(1300,missing=false))
        assertEquals(Report.LABEL_VISIBLE,p.read(1400,missing=false))
    }

    @Test fun noBaselineOnlyReportsMissingLabel() {
        val p = pending(false)
        assertEquals(Report.WAIT,p.read(1300))
        assertEquals(Report.LABEL_MISSING,p.read(1400))
    }
}
