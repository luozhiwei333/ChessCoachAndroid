package com.chesscoach

import com.chesscoach.automation.agent.AgentDiagnosticEvent
import org.junit.Assert.*
import org.junit.Test

class MobileHudEvidenceTest {
    private val stage = OcrLine("5-6", 579, 4, 614, 28, .98f)
    private val anchor = OcrLine("购买经验", 86, 641, 173, 664, .96f)
    private val fraction = OcrLine("23/68", 102, 552, 160, 572, .97f)
    private val level = OcrLine("9", 184, 673, 203, 698, .94f)
    private val gold = OcrLine("·34", 1458, 619, 1531, 656, .99f)
    private val hp = OcrLine("63", 1462, 98, 1496, 119, .99f)
    private val lines = listOf(stage, anchor, fraction, level, gold, hp)
    private val pixels = MobileHudEvidence("frame-a", 1600, 720, 34, 9, 23, 68, 63)

    private fun parse(
        rows: List<OcrLine> = lines, evidence: MobileHudEvidence? = pixels, scale: Int = 1
    ) = HudObservationParser.parseFrame(rows.map {
        it.copy(left = it.left * scale, top = it.top * scale,
            right = it.right * scale, bottom = it.bottom * scale)
    }, 1600 * scale, 720 * scale, 501L, "frame-a", evidence)

    private fun assertUnknown(hud: HudObservation) {
        assertNull(hud.gold.value)
        assertNull(hud.level.value)
        assertNull(hud.experience.value)
        assertNull(hud.health.value)
    }

    @Test fun independentReadingsAgreeOnNativeAndRetryBitmaps() {
        for (scale in 1..2) {
            val hud = parse(scale = scale)
            assertTrue(hud.isLikelyGameScreen)
            assertEquals(34, hud.gold.value)
            assertEquals(9, hud.level.value)
            assertEquals(23, hud.experience.value)
            assertEquals(.96f, hud.gold.confidence, 0f)
            assertEquals(.94f, hud.level.confidence, 0f)
            assertEquals(501L, hud.experience.capturedAtMs)
            assertNull(hud.health.value)
        }
    }

    @Test fun neitherPixelsNorOcrAloneCanSupplyUnlabelledValues() {
        assertUnknown(parse(rows = listOf(stage, anchor)))
        assertUnknown(parse(evidence = null))
        assertUnknown(parse(rows = lines - anchor))
        assertUnknown(parse(rows = lines - stage))
        assertUnknown(parse(rows = lines - anchor + anchor.copy(top = 10, bottom = 40)))
        assertUnknown(parse(rows = lines - anchor + anchor.copy(confidence = .70f)))
    }

    @Test fun noCrossFrameOrMixedScaleCorroboration() {
        assertUnknown(parse(evidence = pixels.copy(frameId = "old")))
        assertUnknown(parse(evidence = pixels.copy(frameId = "")))
        assertUnknown(parse(evidence = pixels.copy(height = 721)))
        assertUnknown(parse(scale = 3))
    }

    @Test fun costsRewardsAndUnrelatedDigitsStayOutOfTheHud() {
        assertUnknown(parse(rows = listOf(stage, anchor, gold.copy(top = 456, bottom = 479),
            level.copy(left = 123, right = 150, top = 614, bottom = 638),
            fraction.copy(left = 330, right = 390), anchor.copy(text = "购买经验 4"),
            gold.copy(text = "获得34金币"), hp.copy(text = "造成63生命值伤害"))))
        assertNull(parse(lines - gold + gold.copy(text = "34.9")).gold.value)
        assertNull(parse(lines - gold + gold.copy(left = -1)).gold.value)
        assertNull(parse(lines - level + level.copy(right = 184)).level.value)
    }

    @Test fun conflictsAffectOnlyTheDisputedCounter() {
        assertNull(parse(lines + gold.copy(text = "35")).gold.value)
        assertNull(parse(lines + gold.copy(text = "金币 35")).gold.value)
        assertNull(parse(lines + level.copy(text = "等级 8") + level.copy(text = "等级 9")).level.value)
        assertNull(parse(lines + fraction.copy(text = "23/60")).experience.value)
        val result = parse(evidence = pixels.copy(gold = 35, target = 60))
        assertNull(result.gold.value)
        assertNull(result.experience.value)
        assertEquals(9, result.level.value)
        assertNull(parse(evidence = pixels.copy(target = null)).experience.value)
        assertNull(parse(evidence = pixels.copy(target = 23)).experience.value)
    }

    @Test fun noConfidenceUpgradeForFallbackOrInvalidNumbers() {
        for (bad in listOf(.70f, .89f, Float.NaN, Float.POSITIVE_INFINITY, 1.01f)) {
            assertNull(parse(lines - gold + gold.copy(confidence = bad)).gold.value)
        }
        val result = parse(lines - fraction + fraction.copy(text = "0 ／ 68"),
            pixels.copy(experience = 0))
        assertEquals(0, result.experience.value)
        assertEquals(0, parse(lines - gold + gold.copy(text = "0"), pixels.copy(gold = 0)).gold.value)
    }

    @Test fun rejectPartialAndAmbiguousStageCodes() {
        assertFalse(parse(lines + stage.copy(text = "5-5")).isLikelyGameScreen)
        assertFalse(parse(lines - stage + stage.copy(text = "15-60")).isLikelyGameScreen)
        assertFalse(parse(lines - stage + stage.copy(text = "金币 5.6%")).isLikelyGameScreen)
        assertFalse(parse(listOf(stage, anchor.copy(confidence = Float.NaN))).isLikelyGameScreen)
    }

    @Test fun safeEventHasOnlyAvailabilityFlags() {
        val reason = pixels.availability(parse())
        assertEquals("hud_pixels_g1l1x1h1_ocr_s1g1l1x1h0", reason)
        val event = AgentDiagnosticEvent(1L, AgentDiagnosticEvent.Category.OBSERVATION,
            AgentDiagnosticEvent.Outcome.UNKNOWN, reason)
        assertFalse(event.toJsonLine().contains("frame-a"))
        assertFalse(event.toJsonLine().contains("23/68"))
        assertFalse(event.toJsonLine().contains("购买经验"))
    }

    @Test fun readerRejectsMalformedUnsupportedOrEmptyInputs() {
        assertFalse(MobileHudReader.read(1600, 720, IntArray(4)).supported)
        assertFalse(MobileHudReader.read(720, 1600, IntArray(720 * 1600)).supported)
        assertFalse(MobileHudReader.read(1280, 720, IntArray(1280 * 720)).supported)
        assertFalse(MobileHudReader.read(Int.MAX_VALUE, Int.MAX_VALUE, IntArray(1)).supported)
        val blank = IntArray(1280 * 576)
        assertNull(MobileHudEvidence.scan("", 1280, 576, blank))
        for (color in listOf(0xff000000.toInt(), 0xffffffff.toInt(), 0xff3288ce.toInt(), 0xffffbf21.toInt())) {
            blank.fill(color)
            val evidence = MobileHudEvidence.scan("frame-a", 1280, 576, blank)!!
            assertNull(evidence.gold)
            assertNull(evidence.level)
            assertNull(evidence.experience)
            assertNull(evidence.ringHealth)
        }
    }
}
