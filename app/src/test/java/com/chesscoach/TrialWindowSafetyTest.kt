package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class TrialWindowSafetyTest {
    private val point = ScreenPoint(100, 100)
    private val game = TrialWindowSafety.Window(1, 10, true, 0, 0, 500, 300)
    private val overlay = TrialWindowSafety.Window(2, 11, false, 80, 80, 180, 180)

    @Test fun requiresAVisibleTargetWindowAndUniqueWindowIds() {
        assertFalse(TrialWindowSafety.isClear(point, emptyList()))
        assertFalse(TrialWindowSafety.isClear(point, listOf(overlay)))
        assertFalse(TrialWindowSafety.isClear(point, listOf(game, game)))
        assertFalse(TrialWindowSafety.isClear(ScreenPoint(500, 100), listOf(game)))
        assertTrue(TrialWindowSafety.isClear(point, listOf(game)))
    }

    @Test fun blocksBothHigherAndSameLayerUnknownWindowsAtTap() {
        assertFalse(TrialWindowSafety.isClear(point, listOf(game, overlay)))
        assertFalse(TrialWindowSafety.isClear(point, listOf(game, overlay.copy(layer = game.layer))))
        assertTrue(TrialWindowSafety.isClear(point, listOf(game, overlay.copy(layer = 9))))
        assertTrue(TrialWindowSafety.isClear(point, listOf(game, overlay.copy(left = 200, right = 300))))
    }

    @Test fun failsClosedForUnusableUpperWindowBoundsOrCompetingTarget() {
        assertFalse(TrialWindowSafety.isClear(point, listOf(game, overlay.copy(right = 80))))
        assertFalse(TrialWindowSafety.isClear(point, listOf(game,
            overlay.copy(targetApplication = true, layer = game.layer))))
    }
}
