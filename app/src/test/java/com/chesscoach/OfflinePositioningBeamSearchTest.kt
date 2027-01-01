package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class OfflinePositioningBeamSearchTest {
    private val search=OfflinePositioningSearch
    private val beam=OfflinePositioningBeamSearch
    private fun p(id:String,r:Int,c:Int,locked:Boolean=false)=
        OfflinePositioningSearch.Placement(id,BoardPosition(r,c),locked)

    @Test fun escapesSyntheticTwoMoveBarrierAndMatchesSmallExactOracle() {
        val input=OfflinePositioningSearch.Scenario(listOf(p("a",0,0),p("b",0,1)),2)
        val evaluator=OfflinePositioningSearch.Evaluator {
            val a=it.single { u->u.instanceId=="a" }.cell==BoardPosition(3,5)
            val b=it.single { u->u.instanceId=="b" }.cell==BoardPosition(3,6)
            when { a&&b -> 10.0; a||b -> -1.0; it==input.units -> 0.0; else -> -20.0 }
        }
        val greedy=search.search(input,evaluator)!!
        val found=beam.beam(input,evaluator,width=2,depth=2)!!
        val oracle=beam.exactSmall(input,evaluator)!!
        assertFalse(greedy.improved)
        assertEquals(10.0,found.best,0.0)
        assertEquals(oracle.best,found.best,0.0)
        assertFalse(oracle.truncated)
        assertEquals(756,oracle.evaluations)
        assertTrue(found.evaluations<oracle.evaluations)
        assertEquals(found,beam.beam(input,evaluator,width=2,depth=2))
    }

    @Test fun deduplicatesAndKeepsLockedCellsWhileRespectingBudget() {
        val input=OfflinePositioningSearch.Scenario(listOf(p("a",0,0,true),p("b",1,1)),2)
        val seen=mutableSetOf<List<BoardPosition>>()
        val scorer=OfflinePositioningSearch.Evaluator { units ->
            assertEquals(input.units[0],units.first())
            assertEquals(2,units.map { it.cell }.distinct().size)
            assertTrue(seen.add(units.map { it.cell }))
            units[1].cell.row.toDouble()
        }
        val result=beam.beam(input,scorer,width=4,depth=3,maxEvaluations=5)!!
        assertEquals(5,result.evaluations)
        assertTrue(result.truncated)
    }

    @Test fun unknownOracleScoresAndInvalidSizeAreNotProofOfOptimality() {
        val input=OfflinePositioningSearch.Scenario(listOf(p("a",0,0)),1)
        val r=beam.exactSmall(input,OfflinePositioningSearch.Evaluator {
            if(it==input.units)1.0 else null
        })!!
        assertTrue(r.truncated)
        assertEquals(27,r.unknown)
        assertEquals(28,r.evaluations)
        val large=OfflinePositioningSearch.Scenario(listOf(p("a",0,0),p("b",0,1),p("c",0,2)),3)
        assertNull(beam.exactSmall(large,OfflinePositioningSearch.Evaluator {0.0}))
    }
}
