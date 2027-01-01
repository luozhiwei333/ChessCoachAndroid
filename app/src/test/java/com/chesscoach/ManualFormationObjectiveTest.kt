package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class ManualFormationObjectiveTest {
    @Test fun manualGeometricPreferencesRankLayoutsAndRejectPartialBoard() {
        val front=(0..6).map { BoardPosition(0,it) }.toSet()
        val back=(0..6).map { BoardPosition(3,it) }.toSet()
        val scorer=ManualFormationObjective(setOf("front","carry","support"),listOf(
            ManualFormationObjective.CellPreference("front",front,3.0),
            ManualFormationObjective.CellPreference("carry",back,3.0)
        ),listOf(ManualFormationObjective.DistancePreference("carry","support",1,1,2.0)))
        fun p(id:String,row:Int,col:Int)=OfflinePositioningSearch.Placement(id,BoardPosition(row,col))
        val bad=listOf(p("front",3,0),p("carry",0,0),p("support",3,6))
        val good=listOf(p("front",0,0),p("carry",3,4),p("support",3,5))
        assertEquals(6.0,scorer.score(good)!!,0.0)
        assertTrue(scorer.score(bad)!!<scorer.score(good)!!)
        assertNull(scorer.score(good.dropLast(1)))
        assertNull(scorer.score(listOf(p("front",0,0),p("carry",0,0),p("support",3,5))))
        val result=OfflinePositioningSearch.search(OfflinePositioningSearch.Scenario(bad,3),scorer)!!
        assertTrue(result.improved)
        assertEquals(3,result.units.map { it.cell }.distinct().size)
    }

    @Test(expected=IllegalArgumentException::class)
    fun refusesUnspecifiedUnitOrInvalidWeight() {
        ManualFormationObjective(setOf("a"),listOf(
            ManualFormationObjective.CellPreference("b",setOf(BoardPosition(0,0)),Double.NaN)
        ),emptyList())
    }
}
