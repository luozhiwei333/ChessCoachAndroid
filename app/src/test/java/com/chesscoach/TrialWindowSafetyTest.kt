package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class TrialWindowSafetyTest {
    private val point = ScreenPoint(100, 100)
    private val game = TrialWindowSafety.Window(1, 10, true, 0, 0, 500, 300)
    private val overlay = TrialWindowSafety.Window(2, 11, false, 80, 80, 180, 180)

    private fun clear(left: Int, width: Int = 100, aspect: Float = 2f) =
        TrialWindowSafety.clearOfPanel(.8f, .25f, aspect, 1000, 500, left, 100, width, 50, 10)

    @Test fun projectedAndActualGesturePixelsMustBothClearMargin() {
        // Projection is x=800, but Android receives round(.8 * 999)=799.
        assertFalse(clear(689)) // actual pixel touches the right margin
        assertTrue(clear(688))
        assertFalse(clear(810)) // projection touches the left margin
        assertTrue(clear(811))
    }

    @Test fun unknownPanelBoundsOrChangedDisplayBlockTrial() {
        assertFalse(clear(10, width = 0))
        assertFalse(clear(10, aspect = Float.NaN))
        assertFalse(clear(10, aspect = 2.1f))
        assertFalse(TrialWindowSafety.clearOfPanel(.8f,.25f,2f,1000,500,10,10,100,0,10))
        assertTrue(clear(10))
    }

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
