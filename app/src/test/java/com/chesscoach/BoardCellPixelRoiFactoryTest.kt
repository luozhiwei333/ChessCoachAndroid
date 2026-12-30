package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardCellPixelRoiFactoryTest {
    private fun geometry(): BoardGridGeometryCalibration {
        val board = (0 until 28).map { index ->
            val row = index / 7
            val column = index % 7
            NormalizedPoint((if (row % 2 == 0) 0.32f else 0.29f) + column * 0.06f,
                listOf(0.465f, 0.588f, 0.710f, 0.832f)[row])
        }
        val bench = (0 until 9).map { NormalizedPoint(0.10f + it * 0.10f, 0.92f) }
        return BoardGridGeometryCalibration("grid-1", "cn-s19-build", 1600f / 720f,
            0.04f, 0.04f, board, bench, true)
    }

    @Test fun createsThirtySevenValidNonOverlappingRoisCenteredOnGeometry() {
        val geometry = geometry()
        val rois = BoardCellPixelRoiFactory.fromGeometry(geometry)
        assertNotNull(rois)
        assertEquals(37, rois!!.size)
        assertTrue(rois.all { it.isValid() })
        val centers = geometry.boardCellCenters + geometry.benchSlotCenters
        rois.forEachIndexed { index, roi ->
            assertTrue(kotlin.math.abs((roi.left + roi.right) / 2f - centers[index].x) <= 0.04f)
            assertTrue(kotlin.math.abs((roi.top + roi.bottom) / 2f - centers[index].y) <= 0.04f)
        }
        for (i in rois.indices) for (j in i + 1 until rois.size) {
            val a = rois[i]; val b = rois[j]
            assertTrue(!(maxOf(a.left, b.left) < minOf(a.right, b.right) &&
                maxOf(a.top, b.top) < minOf(a.bottom, b.bottom)))
        }
    }

    @Test fun rejectsDuplicateOrMalformedGeometry() {
        val base = geometry()
        assertEquals(null, BoardCellPixelRoiFactory.fromGeometry(
            base.copy(benchSlotCenters = base.benchSlotCenters.dropLast(1))
        ))
        assertEquals(null, BoardCellPixelRoiFactory.fromGeometry(
            base.copy(boardCellCenters = base.boardCellCenters.toMutableList().apply {
                this[1] = this[0]
            })
        ))
    }
}
