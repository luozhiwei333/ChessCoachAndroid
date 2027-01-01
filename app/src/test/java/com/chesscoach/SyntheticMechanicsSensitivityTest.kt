package com.chesscoach

import com.chesscoach.OfflinePositioningSearch.Placement
import com.chesscoach.OfflinePositioningSearch.Scenario
import com.chesscoach.SyntheticMechanicsSensitivity.Comparison
import com.chesscoach.SyntheticMechanicsSensitivity.Profile
import com.chesscoach.SyntheticVolleyEvaluator.FirstVolley
import com.chesscoach.SyntheticVolleyEvaluator.Opponent
import com.chesscoach.SyntheticVolleyEvaluator.ReachConvention
import com.chesscoach.SyntheticVolleyEvaluator.Rules
import com.chesscoach.SyntheticVolleyEvaluator.Stats
import com.chesscoach.SyntheticVolleyEvaluator.TargetPolicy
import org.junit.Assert.*
import org.junit.Test

class SyntheticMechanicsSensitivityTest {
    private fun p(id: String, r: Int, c: Int, locked: Boolean = false) =
        Placement(id, BoardPosition(r,c), locked)
    private val tank = p("a",0,0,true)
    private fun lineup(r: Int,c: Int) = listOf(tank,p("b",r,c))
    private val own = mapOf("a" to Stats(10,6,8,1), "b" to Stats(10,4,8,1))
    // Fixed opposing board, not a set of uncertain layouts.
    private val foe = Opponent(Scenario(listOf(p("x",1,3),p("y",1,4)),2),
        mapOf("x" to Stats(20,2,14,1), "y" to Stats(18,4,5,1)))
    private val near = Profile("nearest",Rules())
    private val low = Profile("low-hp",Rules(targeting=TargetPolicy.LOWEST_CURRENT_HP_THEN_NEAREST))
    private val required = setOf(near.name, low.name)
    private fun model(profiles: List<Profile> = listOf(near,low)) =
        SyntheticMechanicsSensitivity.build(own,foe,14,required,profiles)!!

    @Test fun targetingAssumptionsReversePreferenceOnSameBoardAndStats() {
        val model = model()
        val left = lineup(0,4)
        val right = lineup(3,0)
        val a = model.summarize(left)!!
        val b = model.summarize(right)!!
        assertEquals(2,a.byProfile.getValue(near.name).mutual)
        assertEquals(1,a.byProfile.getValue(low.name).wins)
        assertEquals(1,a.byProfile.getValue(low.name).losses)
        assertEquals(1,b.byProfile.getValue(near.name).losses)
        assertEquals(1,b.byProfile.getValue(near.name).mutual)
        assertEquals(2,b.byProfile.getValue(low.name).mutual)
        assertEquals(Comparison.CONFLICT,model.compare(left,right))
        assertEquals(Comparison.CONFLICT,model.compare(right,left))
    }

    @Test fun completeUniqueDeclaredRuleSetRequired() {
        assertNull(SyntheticMechanicsSensitivity.build(own,foe,14,required,listOf(near)))
        assertNull(SyntheticMechanicsSensitivity.build(own,foe,14,required,listOf(near,near)))
        assertNull(SyntheticMechanicsSensitivity.build(own,foe,14,required,listOf(near,Profile(low.name,near.rules))))
        assertNull(SyntheticMechanicsSensitivity.build(own,foe,14,setOf(near.name),listOf(near)))
    }

    @Test fun freezesProfilesAndPreservesRuleOrderIndependence() {
        val mutable = mutableListOf(near,low)
        val first = model(mutable)
        mutable.clear()
        val other = model(listOf(low,near))
        assertEquals(first.summarize(lineup(0,4)),other.summarize(lineup(0,4).reversed()))
        assertEquals(Comparison.NO_IMPROVEMENT,first.compare(lineup(0,4),lineup(0,4)))
    }

    @Test fun exact27OracleAndBothSearchBaselinesAuditRobustObjective() {
        val model = model()
        val input = Scenario(lineup(2,0),2)
        val oracle = OfflinePositioningBeamSearch.exactSmall(input,model)!!
        val greedy = OfflinePositioningSearch.search(input,model)!!
        val beam = OfflinePositioningBeamSearch.beam(input,model)!!
        assertFalse(oracle.truncated)
        assertEquals(27,oracle.evaluations)
        assertEquals(0,oracle.unknown)
        assertEquals(0.0,oracle.baseline,0.0)
        assertEquals(1.125,oracle.best,0.0)
        assertEquals(oracle.best,beam.best,0.0)
        assertEquals(oracle.best,greedy.score,0.0)
        assertTrue(tank in oracle.units && tank in beam.units && tank in greedy.units)
        assertEquals(Comparison.NONWORSENING_IMPROVEMENT,model.compare(input.units,oracle.units))
        assertTrue(model.summarize(oracle.units)!!.byProfile.values.all { it.wins == 2 && it.losses == 0 })
        println("mechanics fixture baseline=${oracle.baseline} greedy=${greedy.score}/${greedy.evaluations} " +
                "beam=${beam.best}/${beam.evaluations} oracle=${oracle.best}/${oracle.evaluations}")
    }

    @Test fun rangeBoundaryHypothesisCanInvalidateAllScoring() {
        val own = mapOf("a" to Stats(10,10,1,1))
        val units = listOf(p("a",0,3))
        val enemy = Opponent(Scenario(listOf(p("x",0,3)),1),mapOf("x" to Stats(10,10,1,1)))
        val strict = Profile("exclusive",Rules(reach=ReachConvention.EXCLUSIVE))
        assertEquals(2,SyntheticVolleyEvaluator(own,listOf(enemy),1,near.rules).evaluate(units)!!.mutual)
        assertEquals(2,SyntheticVolleyEvaluator(own,listOf(enemy),1,strict.rules).evaluate(units)!!.unresolved)
        val uncertain = SyntheticMechanicsSensitivity.build(own,enemy,1,setOf(near.name,strict.name),listOf(near,strict))!!
        assertNull(uncertain.score(units))
        assertEquals(Comparison.UNKNOWN,uncertain.compare(units,units))
        assertNull(OfflinePositioningBeamSearch.exactSmall(Scenario(units,1),uncertain))
    }

    @Test fun delayedFirstVolleyIsNotDroppedWhenHorizonCensorsIt() {
        val own = mapOf("a" to Stats(10,5,14,2))
        val units = listOf(p("a",3,3))
        val enemy = Opponent(Scenario(listOf(p("x",0,3)),1),mapOf("x" to Stats(10,10,1,1)))
        val delay = Profile("delay",Rules(firstVolley=FirstVolley.END_OF_FIRST_INTERVAL))
        assertEquals(2,SyntheticVolleyEvaluator(own,listOf(enemy),3,near.rules).evaluate(units)!!.wins)
        assertEquals(2,SyntheticVolleyEvaluator(own,listOf(enemy),3,delay.rules).evaluate(units)!!.unresolved)
        val uncertain = SyntheticMechanicsSensitivity.build(own,enemy,3,setOf(near.name,delay.name),listOf(near,delay))!!
        assertNull(uncertain.score(units))
        assertEquals(Comparison.UNKNOWN,uncertain.compare(units,units))
    }
}
