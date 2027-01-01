package com.chesscoach

import com.chesscoach.OfflinePositioningSearch.Placement
import com.chesscoach.OfflinePositioningSearch.Scenario
import com.chesscoach.SyntheticVolleyEvaluator.Opponent
import com.chesscoach.SyntheticVolleyEvaluator.Stats
import org.junit.Assert.*
import org.junit.Test

class SyntheticUncertainFormationTest {
    private fun cell(r: Int, c: Int) = BoardPosition(r, c)
    private fun p(id: String, r: Int, c: Int, locked: Boolean = false) = Placement(id, cell(r,c), locked)
    private val domains = mapOf(
        "fixed" to setOf(cell(0,0)),
        "hidden-a" to setOf(cell(0,0), cell(0,1), cell(0,2)),
        "hidden-b" to setOf(cell(0,1), cell(0,3)))
    private val own = mapOf("a_tank" to Stats(20,2,14,1), "b_carry" to Stats(10,10,6,1))
    private val enemy = mapOf("foe" to Stats(20,10,14,1))
    private val uncertain = mapOf("foe" to (1..3).map { cell(0,it) }.toSet())
    private val tank = p("a_tank",0,0,true)
    private fun lineup(row: Int, col: Int) = listOf(tank,p("b_carry",row,col))

    @Test fun enumeratesCompleteLegalSameRosterAssignmentsAndRejectsCollision() {
        val result = SyntheticFormationCompletions.enumerate(domains)!!
        assertEquals(3,result.size)
        val actual = result.map { board ->
            assertTrue(OfflinePositioningSearch.valid(board))
            assertEquals(domains.keys,board.units.map { it.instanceId }.toSet())
            assertEquals(p("fixed",0,0,true),board.units[0])
            assertEquals(3,board.units.map { it.cell }.distinct().size)
            board.units[1].cell.column to board.units[2].cell.column
        }.toSet()
        assertEquals(setOf(1 to 3,2 to 1,2 to 3),actual)
        val reversed = domains.entries.reversed().associate { (id,cells) -> id to cells.reversed().toSet() }
        assertEquals(result,SyntheticFormationCompletions.enumerate(reversed))
    }

    @Test fun impossibleAndCappedEnumerationAbstainRatherThanUseSubset() {
        assertNull(SyntheticFormationCompletions.enumerate(domains,maxHypotheses=2))
        assertEquals(3,SyntheticFormationCompletions.enumerate(domains,maxHypotheses=3)!!.size)
        assertNull(SyntheticFormationCompletions.enumerate(domains,maxNodes=1))
        assertNull(SyntheticFormationCompletions.enumerate(mapOf("a" to setOf(cell(0,0)),
            "b" to setOf(cell(0,0)))))
        assertNull(SyntheticFormationCompletions.enumerate(mapOf("a" to emptySet())))
        assertNull(SyntheticFormationCompletions.enumerate(mapOf("a" to setOf(cell(4,0)))))
        assertNull(SyntheticUncertainFormation.build(own,enemy,domains,8))
        assertNull(SyntheticUncertainFormation.build(own,enemy,uncertain,8,maxHypotheses=2))
    }

    @Test fun freezesDomainsAndStatsAndRejectsWrongFriendlyRoster() {
        val mutable = uncertain.getValue("foe").toMutableSet()
        val stats = enemy.toMutableMap()
        val model = SyntheticUncertainFormation.build(own,stats,mapOf("foe" to mutable),8)!!
        val before = model.summarize(lineup(1,0))
        mutable.clear()
        stats.clear()
        assertEquals(3,model.hypothesisCount)
        assertEquals(before,model.summarize(lineup(1,0).reversed()))
        assertNull(model.summarize(listOf(tank)))
    }

    @Test fun oneUnresolvedCompletionInvalidatesCandidate() {
        val known = SyntheticUncertainFormation.build(own,enemy,mapOf("foe" to setOf(cell(0,2))),2)!!
        val ambiguous = SyntheticUncertainFormation.build(own,enemy,
            mapOf("foe" to setOf(cell(0,1),cell(0,2))),2)!!
        assertNotNull(known.score(lineup(2,0)))
        assertNull(ambiguous.score(lineup(2,0)))
    }

    @Test fun worstTieOrderCannotBeAveragedIntoAFalseNoLossClaim() {
        val old = SyntheticRobustVolley(own,uncertain.getValue("foe").map { c ->
            Opponent(Scenario(listOf(Placement("foe",c)),1),enemy)
        },8)
        val model = SyntheticUncertainFormation.build(own,enemy,uncertain,8)!!
        val previous = old.summarize(lineup(1,0))!!
        val current = model.summarize(lineup(1,0))!!
        assertEquals(0.0,previous.worst,0.0)
        assertEquals(3,current.wins)
        assertEquals(3,current.losses)
        assertEquals(-1,current.worst)
        assertEquals(0.0,current.mean,0.0)
        assertEquals(-1.0,current.rank,0.0)
    }

    @Test fun threeFriendlyUnitsSearchComparedToIndependentExactEnumeration() {
        val own3 = own + ("c_support" to Stats(10,1,14,1))
        val input = Scenario(lineup(2,0) + p("c_support",2,1),3)
        val model = SyntheticUncertainFormation.build(own3,enemy,uncertain,8)!!
        val single = SyntheticUncertainFormation.build(own3,enemy,
            mapOf("foe" to setOf(cell(0,1))),8)!!
        val knownOnly = listOf(tank,p("b_carry",0,3),p("c_support",1,6))
        assertEquals(1,single.summarize(knownOnly)!!.worst)
        assertEquals(0,model.summarize(knownOnly)!!.worst)
        assertEquals(-1,model.summarize(input.units)!!.worst)
        val free = (0..3).flatMap { r -> (0..6).map { c -> cell(r,c) } }.filter { it != tank.cell }
        // Independent exact enumeration of two movable units and one locked.
        // All 27 * 26 scored, not a truncated or unknown oracle.
        var calls = 0
        var oracle = Double.NEGATIVE_INFINITY
        for (a in free) for (b in free) {
            if (a == b) continue
            val units = listOf(tank,Placement("b_carry",a),Placement("c_support",b))
            val score = model.score(units)
            assertNotNull(score)
            oracle = maxOf(oracle,score!!)
            calls++
        }
        assertEquals(702,calls)
        assertEquals(1.125,oracle,0.0)
        val greedy = OfflinePositioningSearch.search(input,model,maxEvaluations=600,maxSteps=3)!!
        val beam = OfflinePositioningBeamSearch.beam(input,model,width=4,depth=3,maxEvaluations=600)!!
        assertTrue(greedy.score <= oracle)
        assertEquals(oracle,beam.best,0.0)
        assertTrue(beam.best > beam.baseline)
        assertEquals(0,greedy.unknownCandidates)
        assertEquals(0,beam.unknown)
        assertTrue(greedy.evaluations <= 600 && beam.evaluations <= 600)
        for (units in listOf(greedy.units,beam.units)) {
            assertTrue(tank in units)
            assertTrue(OfflinePositioningSearch.valid(Scenario(units,3)))
        }
        println("uncertain fixture baseline=${beam.baseline}; greedy=${greedy.score}/${greedy.evaluations}; " +
            "beam=${beam.best}/${beam.evaluations}; oracle=$oracle/$calls")
    }
}
