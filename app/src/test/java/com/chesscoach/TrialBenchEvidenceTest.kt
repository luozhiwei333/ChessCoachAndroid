package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.*
import org.junit.Test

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
}
