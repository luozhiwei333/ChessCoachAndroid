package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class S18TraitCalculatorTest {
    private val calculator = S18TraitCalculator(
        unitTraits = mapOf(
            "棋子甲" to listOf("法师", "灵魂莲华"),
            "棋子乙" to listOf("法师"),
            "棋子丙" to listOf("护卫")
        ),
        traitBreakpoints = mapOf(
            "法师" to listOf(2, 4, 6),
            "灵魂莲华" to listOf(3, 5),
            "护卫" to listOf(2, 4)
        )
    )

    @Test
    fun countsOnlyUnitsOnBoardAndFindsActiveAndNextBreakpoint() {
        val units = listOf(
            UnitObservation("棋子甲", 1, BoardPosition(0, 0), isOnBoard = true),
            UnitObservation("棋子乙", 2, BoardPosition(1, 1), isOnBoard = true),
            UnitObservation("棋子丙", 1, null, isOnBoard = false)
        )

        val result = calculator.calculate(units)
        val mage = result.traits.first { it.displayName == "法师" }

        assertEquals(2, mage.unitCount)
        assertEquals(2, mage.activeBreakpoint)
        assertEquals(4, mage.nextBreakpoint)
        assertTrue(result.traits.none { it.displayName == "护卫" })
    }

    @Test
    fun appliesOnlyExplicitlyVerifiedEmblemBonuses() {
        val units = listOf(
            UnitObservation("棋子甲", 1, BoardPosition(0, 0), isOnBoard = true)
        )

        val result = calculator.calculate(units, mapOf("法师" to 1))
        val mage = result.traits.first { it.displayName == "法师" }

        assertEquals(2, mage.unitCount)
        assertEquals(2, mage.activeBreakpoint)
    }

    @Test
    fun reportsUnknownUnitsInsteadOfInventingTraits() {
        val units = listOf(
            UnitObservation("未知弈子", 1, BoardPosition(0, 0), isOnBoard = true)
        )

        val result = calculator.calculate(units)

        assertTrue(result.traits.isEmpty())
        assertEquals(listOf("未知弈子"), result.unknownUnitIds)
    }
}
