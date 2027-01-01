package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class OfflinePositioningSearchTest {
    private val search=OfflinePositioningSearch
    private fun at(id:String,r:Int,c:Int,locked:Boolean=false)=
        OfflinePositioningSearch.Placement(id,BoardPosition(r,c),locked)

    @Test fun hexTopologyHasSymmetricDistancesAndSixInteriorNeighbors() {
        val points=(0..3).flatMap { r -> (0..6).map { c -> BoardPosition(r,c) } }
        assertEquals(6,search.neighbors(BoardPosition(1,3)).size)
        assertEquals(2,search.neighbors(BoardPosition(0,0)).size)
        for (a in points) for (b in points) {
            assertEquals(search.distance(a,b),search.distance(b,a))
            assertEquals(a==b,search.distance(a,b)==0)
        }
    }

    @Test fun swapsFrontAndBackInSyntheticRoleObjectiveWithoutMovingLockedUnit() {
        val input=OfflinePositioningSearch.Scenario(listOf(at("tank",3,2),at("carry",0,2),at("locked",1,4,true)),3)
        // Synthetic objective only: rewards tank front and carry back; no S19 claim.
        val evaluator=OfflinePositioningSearch.Evaluator { units ->
            val tank=units.single { it.instanceId=="tank" }
            val carry=units.single { it.instanceId=="carry" }
            (3-tank.cell.row+carry.cell.row).toDouble()
        }
        val result=search.search(input,evaluator)!!
        assertEquals(0.0,result.baseline,0.0)
        assertEquals(6.0,result.score,0.0)
        assertTrue(result.improved)
        assertEquals(input.units.single { it.locked },result.units.single { it.locked })
        assertEquals(3,result.units.map { it.cell }.distinct().size)
        assertEquals(input.units.map { it.instanceId }.toSet(),result.units.map { it.instanceId }.toSet())
        assertEquals(result,search.search(input,evaluator))
    }

    @Test fun rejectsUnknownBaselineInvalidCellsDuplicateUnitsOrCapacity() {
        val a=at("a",0,0);val b=at("b",0,0)
        val score=OfflinePositioningSearch.Evaluator { 1.0 }
        for (input in listOf(
            OfflinePositioningSearch.Scenario(listOf(a,b),2),
            OfflinePositioningSearch.Scenario(listOf(a,at("a",1,0)),2),
            OfflinePositioningSearch.Scenario(listOf(at("x",4,0)),1),
            OfflinePositioningSearch.Scenario(listOf(a),0),
            OfflinePositioningSearch.Scenario(emptyList(),1)
        )) assertNull(search.search(input,score))
        assertNull(search.search(OfflinePositioningSearch.Scenario(listOf(a),1),OfflinePositioningSearch.Evaluator { null }))
        assertNull(search.search(OfflinePositioningSearch.Scenario(listOf(a),1),OfflinePositioningSearch.Evaluator { Double.NaN }))
    }

    @Test fun unknownCandidatesAreNotAssignedScoresAndBudgetIsStrict() {
        val input=OfflinePositioningSearch.Scenario(listOf(at("a",3,3)),1)
        val result=search.search(input,OfflinePositioningSearch.Evaluator {
            if(it.single().cell==input.units.single().cell) 0.0 else null
        },maxEvaluations=2)!!
        assertEquals(2,result.evaluations)
        assertEquals(1,result.unknownCandidates)
        assertTrue(result.limitReached)
        assertFalse(result.improved)
        assertEquals(input.units,result.units)
    }

    @Test fun tiedObjectiveDoesNotMoveUnits() {
        val input=OfflinePositioningSearch.Scenario(listOf(at("a",2,1),at("b",1,0)),2)
        val result=search.search(input,OfflinePositioningSearch.Evaluator { 1.0 })!!
        assertFalse(result.improved)
        assertFalse(result.limitReached)
        assertEquals(input.units,result.units)
    }
}
