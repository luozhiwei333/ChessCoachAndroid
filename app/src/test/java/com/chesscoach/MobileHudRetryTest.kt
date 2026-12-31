package com.chesscoach

import com.chesscoach.MobileHudCrop.Field
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MobileHudRetryTest {
    private val frame = MobileHudEvidence("live", 1280, 576, 34, 9, 23, 68, 63)
    private val stage = OcrLine("5-6", 461, 3, 495, 23, .99f)
    private val purchase = OcrLine("购买经验", 68, 513, 141, 534, .95f)
    private val gold = OcrLine("34", 1187, 496, 1226, 525, .96f)
    private val answers = mapOf(
        Field.PURCHASE to "购买经验", Field.GOLD to "34", Field.XP to "23/68", Field.LEVEL to "9"
    )

    private fun read(
        lines: List<OcrLine> = listOf(stage), scale: Int = 1, id: String = "live",
        now: () -> Long = { 200L }, active: () -> Boolean = { true },
        recognize: (MobileHudCrop) -> Pair<String, Float>? = { answers.getValue(it.field) to .97f }
    ) = runBlocking {
        MobileHudRetry.readMissing(lines, 1280 * scale, 576 * scale, id, frame, 100L, now, active) {
            recognize(it)
        }
    }

    @Test fun validCropsStillRequirePixelAgreementAndStage() {
        val added = read()
        assertEquals(4, added.size)
        val hud = HudObservationParser.parseFrame(listOf(stage) + added, 1280, 576, 100, "live", frame)
        assertEquals(34, hud.gold.value)
        assertEquals(9, hud.level.value)
        assertEquals(23, hud.experience.value)
        assertNull(hud.health.value)
        val absent = HudObservationParser.parseFrame(added, 1280, 576, 100, "live", frame)
        assertFalse(absent.isLikelyGameScreen)
        assertNull(absent.gold.value)
    }

    @Test fun nativeCoordinatesAreReprojectedOnceIntoTheRetryBitmap() {
        val native = read()
        val doubled = read(scale = 2)
        assertEquals(native.map { it.copy(left = it.left * 2, top = it.top * 2,
            right = it.right * 2, bottom = it.bottom * 2) }, doubled)
    }

    @Test fun onlyMissingLinesAreRetriedAndAConflictCannotBeOverwritten() {
        val source = listOf(stage, purchase, gold.copy(text = "37"))
        val called = mutableListOf<Field>()
        val added = read(source) {
            called.add(it.field)
            answers.getValue(it.field) to .99f
        }
        assertEquals(listOf(Field.LEVEL, Field.XP), called)
        val hud = HudObservationParser.parseFrame(source + added, 1280, 576, 100, "live", frame)
        assertNull(hud.gold.value)
        assertEquals(9, hud.level.value)
        assertEquals(23, hud.experience.value)
        assertTrue(read(source + added) { error("redundant retry") }.isEmpty())
    }

    @Test fun staleMismatchedOrStoppedFramesDoNotReachInference() {
        assertTrue(read(id = "old") { error("wrong frame") }.isEmpty())
        assertTrue(read(scale = 3) { error("wrong scale") }.isEmpty())
        assertTrue(read(now = { 99L }) { error("future frame") }.isEmpty())
        assertTrue(read(now = { 1251L }) { error("too late") }.isEmpty())
        assertTrue(read(active = { false }) { error("inactive") }.isEmpty())
        var active = true
        assertTrue(read(active = { active }) {
            active = false
            "购买经验" to .99f
        }.isEmpty())
    }

    @Test fun timeoutLimitsExtraWorkAndDropsAnExpiredResult() {
        var clock = 200L
        val called = mutableListOf<Field>()
        val lines = read(now = { clock }) {
            called.add(it.field)
            clock += 100L
            answers.getValue(it.field) to .97f
        }
        assertEquals(listOf(Field.PURCHASE, Field.GOLD), called)
        assertEquals(2, lines.size)
        clock = 200L
        val expired = read(now = { clock }) {
            clock = 1601L
            answers.getValue(it.field) to .97f
        }
        assertTrue(expired.isEmpty())
    }

    @Test fun failedAnchorStopsEarlyAndUnexpectedTextIsNotForwarded() {
        var calls = 0
        assertTrue(read { calls++; "购买经验" to .70f }.isEmpty())
        assertEquals(1, calls)
        assertTrue(read { "购买经验" to Float.NaN }.isEmpty())
        assertTrue(read { "获得金币" to .97f }.isEmpty())
        assertTrue(read(listOf(stage, purchase)) { "金币 99" to .97f }.isEmpty())
    }
}
