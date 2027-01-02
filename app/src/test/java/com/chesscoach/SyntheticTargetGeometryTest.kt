package com.chesscoach

import com.chesscoach.OfflinePositioningSearch.Placement
import com.chesscoach.OfflinePositioningSearch.Scenario
import com.chesscoach.SyntheticMechanicsSensitivity.Profile
import com.chesscoach.SyntheticVolleyEvaluator.DamagePattern
import com.chesscoach.SyntheticVolleyEvaluator.End
import com.chesscoach.SyntheticVolleyEvaluator.Opponent
import com.chesscoach.SyntheticVolleyEvaluator.Rules
import com.chesscoach.SyntheticVolleyEvaluator.Stats
import com.chesscoach.SyntheticVolleyEvaluator.TargetPolicy
import org.junit.Assert.*
import org.junit.Test

/** Deliberately invented alternatives: not actual S19 unit stats, skills or target selection. */
class SyntheticTargetGeometryTest {
    private fun p(id:String,r:Int,c:Int,locked:Boolean=false)=Placement(id,BoardPosition(r,c),locked)
    private val tank=p("tank",0,3,true)
    private val adjacent=listOf(tank,p("carry",1,3))
    private val spread=listOf(tank,p("carry",3,3))
    private val enemyBoard=Scenario(listOf(p("enemy",0,3)),1)
    private val near=Rules()
    private val far=Rules(targeting=TargetPolicy.FARTHEST_IN_REACH)
    private val splash=Rules(damagePattern=DamagePattern.TARGET_ADJACENT_HALF)

    @Test fun farthestInReachCanReverseProtectionDespiteSameStats() {
        val own=mapOf("tank" to Stats(10,1,14,1),"carry" to Stats(4,6,14,1))
        val enemy=Opponent(enemyBoard,mapOf("enemy" to Stats(12,4,14,1)))
        assertEquals(listOf(End.WIN,End.WIN),SyntheticVolleyEvaluator(own,listOf(enemy),10,near).outcomes(spread))
        assertEquals(listOf(End.LOSS,End.LOSS),SyntheticVolleyEvaluator(own,listOf(enemy),10,far).outcomes(spread))
        // Farthest does not select an unreachable unit.
        val short=Opponent(enemyBoard,mapOf("enemy" to Stats(12,4,1,1)))
        assertEquals(listOf(End.WIN,End.WIN),SyntheticVolleyEvaluator(own,listOf(short),10,far).outcomes(spread))
    }

    @Test fun hypotheticalSplashPunishesClusteringAndPreservesSingleTargetDefault() {
        val own=mapOf("tank" to Stats(12,2,14,1),"carry" to Stats(6,5,14,1))
        val enemy=Opponent(enemyBoard,mapOf("enemy" to Stats(12,6,14,1)))
        assertEquals(listOf(End.WIN,End.WIN),SyntheticVolleyEvaluator(own,listOf(enemy),10,near).outcomes(adjacent))
        assertEquals(listOf(End.MUTUAL,End.MUTUAL),SyntheticVolleyEvaluator(own,listOf(enemy),10,splash).outcomes(adjacent))
        assertEquals(listOf(End.WIN,End.WIN),SyntheticVolleyEvaluator(own,listOf(enemy),10,splash).outcomes(spread))
        // Side exchange must preserve the invented adjacency outcome.
        val attacker=listOf(p("enemy",0,3))
        val reverseOwn=mapOf("enemy" to Stats(12,6,14,1))
        assertEquals(listOf(End.MUTUAL,End.MUTUAL),
            SyntheticVolleyEvaluator(reverseOwn,listOf(Opponent(Scenario(adjacent,2),own)),10,splash).outcomes(attacker))
        assertEquals(listOf(End.LOSS,End.LOSS),
            SyntheticVolleyEvaluator(reverseOwn,listOf(Opponent(Scenario(spread,2),own)),10,splash).outcomes(attacker))
    }

    @Test fun expandedProfileFrontierMatchesAllPairedOracleComparisons() {
        val own=mapOf("tank" to Stats(12,2,14,1),"carry" to Stats(6,5,14,1))
        val enemy=mapOf("enemy" to Stats(12,6,14,1))
        val domains=mapOf("enemy" to setOf(BoardPosition(0,3),BoardPosition(0,4)))
        val profiles=listOf(Profile("near",near),Profile("far",far),Profile("splash",splash))
        val names=profiles.map { it.name }.toSet()
        val joint=SyntheticJointFormation.build(own,enemy,domains,12,names,profiles)!!
        val all=(0..3).flatMap { r->(0..6).mapNotNull { c->
            if(BoardPosition(r,c)==tank.cell) null else listOf(tank,p("carry",r,c))
        } }
        assertEquals(27,all.size)
        val actual=joint.frontier(all.first(),all.drop(1))!!
        val exhaustive=all.filter { a->
            val policy=joint.against(a)!!
            all.none { b->policy.compare(b)!!.dominates }
        }
        assertEquals(exhaustive.map { it.sortedBy { unit -> unit.instanceId } },actual)
        assertEquals(actual.toSet(),joint.frontier(all.first(),all.reversed().map { it.reversed() })!!.toSet())
        assertNull(SyntheticJointFormation.build(own,enemy,domains,12,names,profiles.take(2)))
        println("target geometry synthetic profiles=3 enemies=2 tie_orders=2 layouts=27 frontier=${actual.size}")
    }
}
