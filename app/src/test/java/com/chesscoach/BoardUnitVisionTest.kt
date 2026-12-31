package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardUnitVisionTest {
    @Test
    fun detectsMintGreenBarAtMobileCaptureSizeWithoutGuessingBench() {
        val width = 1280
        val height = 576
        val pixels = frameWithBar(width, height, 420, 210, 70, 5)
        val found = BoardUnitVision.detect(width, height, pixels)
        assertEquals(1, found.size)
        assertEquals(BoardUnitVision.Area.UNKNOWN, found[0].area)
        assertEquals(null, found[0].starLevel)
        assertTrue(found[0].left in 0.32f..0.34f)
        assertTrue(found[0].right > found[0].left)
        assertTrue(found[0].bottom > found[0].top)
        assertTrue(found[0].right - found[0].left in 0.04f..0.08f)
        assertTrue(found[0].bottom - found[0].top in 0.005f..0.02f)
        assertTrue(found[0].confidence in 0f..1f)
    }


    @Test
    fun includesLowerMobileUnitBarsWithoutAssumingTheyAreBench() {
        val width = 1280
        val height = 576
        val pixels = frameWithBar(width, height, 420, 470, 70, 5)
        val found = BoardUnitVision.detect(width, height, pixels)
        assertEquals(1, found.size)
        assertEquals(BoardUnitVision.Area.UNKNOWN, found.single().area)
        assertTrue(found.single().top > 0.80f)
    }

    @Test
    fun derivesPortraitCropProportionallyOnWideMobileFrames() {
        val unit = BoardUnitVision.UnitCandidate(
            420f / 1280f, 210f / 576f, 490f / 1280f, 215f / 576f,
            null, BoardUnitVision.Area.UNKNOWN, 0.7f
        )
        val crop = BoardUnitVision.portraitCropBounds(unit, 1280, 576)!!
        assertTrue(crop.left in 0.32f..0.33f)
        assertTrue(crop.right in 0.38f..0.39f)
        assertTrue(crop.top in 0.34f..0.37f)
        assertTrue(crop.bottom in 0.53f..0.57f)
    }

    @Test
    fun rejectsInvalidPortraitCropGeometry() {
        val invalid = BoardUnitVision.UnitCandidate(
            0.5f, 0.5f, 0.5f, 0.51f, null, BoardUnitVision.Area.UNKNOWN, 0.5f
        )
        assertEquals(null, BoardUnitVision.portraitCropBounds(invalid, 1280, 576))
    }

    @Test
    fun detectsBenchAreaOnlyForCalibratedPcAspectRatio() {
        val width = 1920
        val height = 1080
        val pixels = frameWithBar(width, height, 700, 700, 85, 6)
        val found = BoardUnitVision.detect(width, height, pixels)
        assertEquals(1, found.size)
        assertEquals(BoardUnitVision.Area.BENCH, found[0].area)
    }

    @Test
    fun ignoresGreenSegmentsWithoutDarkHealthBarFrame() {
        val width = 1280
        val height = 576
        val pixels = IntArray(width * height) { 0xff000000.toInt() }
        for (y in 210 until 215) for (x in 420 until 490) {
            pixels[y * width + x] = 0xff32c878.toInt()
        }
        for (y in 207 until 210) for (x in 420 until 490) {
            pixels[y * width + x] = 0xff777777.toInt()
        }
        assertTrue(BoardUnitVision.detect(width, height, pixels).isEmpty())
    }

    @Test
    fun portsSilverAndGoldStarMarkerClassificationOnlyOnCalibratedPcLayout() {
        val width = 1920
        val height = 1080
        val silver = frameWithBar(width, height, 700, 500, 85, 6)
        // Silver-blue marker pixels: hue ~200°, low saturation, high value.
        for (y in 496 until 505) for (x in 665 until 674) {
            silver[y * width + x] = 0xffa3becb.toInt()
        }
        val silverResult = BoardUnitVision.detect(width, height, silver).single()
        assertEquals(2, silverResult.starLevel)

        val gold = frameWithBar(width, height, 700, 500, 85, 6)
        // Gold marker pixels: hue ~35°, high saturation and value.
        for (y in 496 until 505) for (x in 665 until 674) {
            gold[y * width + x] = 0xffe69639.toInt()
        }
        val goldResult = BoardUnitVision.detect(width, height, gold).single()
        assertEquals(3, goldResult.starLevel)
    }

    @Test
    fun neverAppliesPcStarMarkerClassifierToWideMobileLayout() {
        val width = 1280
        val height = 576
        val pixels = frameWithBar(width, height, 420, 210, 70, 5)
        for (y in 206 until 215) for (x in 392 until 401) {
            pixels[y * width + x] = 0xffa3becb.toInt()
        }
        val found = BoardUnitVision.detect(width, height, pixels).single()
        assertEquals(null, found.starLevel)
        assertEquals(BoardUnitVision.Area.UNKNOWN, found.area)
    }


    @Test
    fun locatesDarkFramedHighTextureEquipmentBoxBelowHealthBar() {
        val width = 1920
        val height = 1080
        val pixels = IntArray(width * height) { 0xff555555.toInt() }
        val barX = 700
        val barY = 400
        for (y in barY until barY + 6) for (x in barX until barX + 85) {
            pixels[y * width + x] = 0xff32c878.toInt()
        }
        for (y in barY - 3 until barY) for (x in barX until barX + 85) {
            pixels[y * width + x] = 0xff000000.toInt()
        }
        for (y in barY + 6 until barY + 10) for (x in barX until barX + 85) {
            pixels[y * width + x] = 0xff000000.toInt()
        }
        val itemX = 710
        val itemY = barY + 10
        for (y in itemY until itemY + 30) for (x in itemX until itemX + 30) {
            val border = x < itemX + 2 || x >= itemX + 28 || y < itemY + 2 || y >= itemY + 28
            pixels[y * width + x] = if (border) 0xff000000.toInt()
                else if (x < itemX + 16) 0xffe02020.toInt() else 0xff808080.toInt()
        }
        val found = BoardUnitVision.detect(width, height, pixels).single()
        assertEquals(1, found.equipmentBoxes.size)
        val box = found.equipmentBoxes.single()
        assertTrue(box.left in 0.36f..0.38f)
        assertTrue(box.top in 0.37f..0.39f)
        assertTrue(box.right > box.left)
        assertTrue(box.bottom > box.top)
    }

    @Test
    fun ignoresEmptyLowTextureDarkFramedSquare() {
        val width = 1920
        val height = 1080
        val pixels = IntArray(width * height) { 0xff555555.toInt() }
        val barX = 700
        val barY = 400
        for (y in barY until barY + 6) for (x in barX until barX + 85) {
            pixels[y * width + x] = 0xff32c878.toInt()
        }
        for (y in barY - 3 until barY) for (x in barX until barX + 85) {
            pixels[y * width + x] = 0xff000000.toInt()
        }
        for (y in barY + 6 until barY + 10) for (x in barX until barX + 85) {
            pixels[y * width + x] = 0xff000000.toInt()
        }
        val itemX = 710
        val itemY = barY + 10
        for (y in itemY until itemY + 30) for (x in itemX until itemX + 30) {
            val border = x < itemX + 2 || x >= itemX + 28 || y < itemY + 2 || y >= itemY + 28
            pixels[y * width + x] = if (border) 0xff000000.toInt() else 0xff777777.toInt()
        }
        val found = BoardUnitVision.detect(width, height, pixels).single()
        assertTrue(found.equipmentBoxes.isEmpty())
    }

    private fun compressedBar(
        height: Int = 720, width: Int = height * 20 / 9,
        divider: Boolean = true, leftEdge: Boolean = true,
        topEdge: Boolean = true, bottomEdge: Boolean = true,
        dividerLevel: Int = 98
    ): List<BoardUnitVision.UnitCandidate> {
        val pixels = IntArray(width * height) { 0xffffeeee.toInt() }
        val l = width / 3
        val t = height / 2
        val w = (height * 0.08f).toInt()
        val h = (height * 0.009f).toInt()
        val gray = 0xff626262.toInt()
        val dividerColor = 0xff000000.toInt() or (dividerLevel shl 16) or (dividerLevel shl 8) or dividerLevel
        for (x in l until l + w) {
            if (topEdge) pixels[(t - 1) * width + x] = gray
            if (bottomEdge) pixels[(t + h) * width + x] = gray
        }
        for (y in t until t + h) {
            if (leftEdge) pixels[y * width + l - 1] = gray
            for (x in l until l + w) {
                pixels[y * width + x] = if (divider && x == l + w / 2) dividerColor else 0xff70d980.toInt()
            }
        }
        return BoardUnitVision.detect(width, height, pixels)
    }

    @Test fun recoversSegmentedMobileBarsAgainstBrightBackgrounds() {
        for (height in listOf(288, 576, 720, 1152)) {
            val candidate = compressedBar(height).single()
            assertEquals(BoardUnitVision.Area.UNKNOWN, candidate.area)
            assertEquals(null, candidate.starLevel)
            assertEquals(0.5f, candidate.top, 0.001f)
        }
    }

    @Test fun mobileRecoveryRequiresDividerAndThreeBorders() {
        assertTrue(compressedBar(divider = false).isEmpty())
        assertTrue(compressedBar(leftEdge = false).isEmpty())
        assertTrue(compressedBar(topEdge = false).isEmpty())
        assertTrue(compressedBar(bottomEdge = false).isEmpty())
        assertTrue(compressedBar(width = 1280, height = 720).isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOverflowedSourceDimensions() {
        BoardUnitVision.detect(65536, 65536, IntArray(0))
    }

    private fun frameWithBar(
        width: Int, height: Int, x: Int, y: Int, barWidth: Int, barHeight: Int
    ): IntArray {
        val pixels = IntArray(width * height) { 0xff000000.toInt() }
        for (yy in y until y + barHeight) for (xx in x until x + barWidth) {
            pixels[yy * width + xx] = 0xff32c878.toInt()
        }
        return pixels
    }

    @Test fun rejectsClippedChampionBodyCropsAtEveryFrameEdge() {
        val unit = BoardUnitVision.UnitCandidate(0.40f, 0.40f, 0.55f, 0.42f, null,
            BoardUnitVision.Area.UNKNOWN, 0.8f)
        assertTrue(BoardUnitVision.portraitCropBounds(unit, 1280, 576) != null)
        for (edge in listOf(unit.copy(left = 0.001f, right = 0.151f),
            unit.copy(left = 0.849f, right = 0.999f), unit.copy(top = 0.001f, bottom = 0.021f),
            unit.copy(top = 0.90f, bottom = 0.92f))) {
            assertEquals(null, BoardUnitVision.portraitCropBounds(edge, 1280, 576))
        }
    }

    @Test fun recoversNearBoundaryDividerWithoutDroppingTheStructureChecks() {
        for (height in listOf(576, 720)) {
            assertEquals(1, compressedBar(height = height, dividerLevel = 152).size)
            assertTrue(compressedBar(height = height, dividerLevel = 155).isEmpty())
            assertTrue(compressedBar(height = height, dividerLevel = 152, leftEdge = false).isEmpty())
            assertTrue(compressedBar(height = height, divider = false).isEmpty())
        }
    }
}
