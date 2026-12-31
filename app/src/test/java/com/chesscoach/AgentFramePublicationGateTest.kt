package com.chesscoach

import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentFramePublicationGateTest {
    @Test
    fun lateOcrResultIsRejectedAfterPause() {
        val published = mutableListOf<String>()
        var automationDisableCount = 0
        val gate = AgentFramePublicationGate<String>(
            onStateChanged = {},
            onDisableAutomation = { automationDisableCount++ },
            onClear = { published.clear() },
            onPublish = { published.add(it) }
        )

        gate.setEnabled(true)
        gate.setEnabled(false)
        val rejection = gate.publish("late-ocr-frame", { "target_game_foreground" }) { "agent_frame_encoder_rejected" }

        assertEquals("recognition_paused", rejection)
        assertTrue(published.isEmpty())
        assertEquals(1, automationDisableCount)
    }

    @Test
    fun foregroundLossRejectsAndClearsFrame() {
        val published = mutableListOf<String>()
        val gate = AgentFramePublicationGate<String>(
            onStateChanged = {},
            onDisableAutomation = {},
            onClear = { published.clear() },
            onPublish = { published.add(it) }
        )
        gate.setEnabled(true)

        val rejection = gate.publish("frame", { "other_app_foreground" }) { "agent_frame_encoder_rejected" }

        assertEquals("other_app_foreground", rejection)
        assertTrue(published.isEmpty())
    }

    @Test
    fun captureSessionMismatchRejectsAndClearsFrame() {
        val published = mutableListOf<String>()
        val gate = AgentFramePublicationGate<String>(
            onStateChanged = {},
            onDisableAutomation = {},
            onClear = { published.clear() },
            onPublish = { published.add(it) }
        )
        gate.setEnabled(true)

        val rejection = gate.publish("old-session-frame", { "capture_session_not_current" }) {
            "agent_frame_encoder_rejected"
        }

        assertEquals("capture_session_not_current", rejection)
        assertTrue(published.isEmpty())
    }

    @Test
    fun unverifiedCaptureForegroundCannotPublishAfterReturningToGame() {
        val published = mutableListOf<String>()
        val gate = AgentFramePublicationGate<String>(
            onStateChanged = {},
            onDisableAutomation = {},
            onClear = { published.clear() },
            onPublish = { published.add(it) }
        )
        gate.setEnabled(true)

        // This frame was captured while foreground verification was unavailable.
        // Even if the app is back in-game at publication time, its original frame
        // provenance cannot be upgraded retroactively.
        val rejection = gate.publish("unverified-capture-frame", { "capture_foreground_not_verified" }) {
            "agent_frame_encoder_rejected"
        }

        assertEquals("capture_foreground_not_verified", rejection)
        assertTrue(published.isEmpty())
    }

    @Test
    fun nullFrameUsesEncoderRejectionWhenHudLooksLikeGame() {
        val published = mutableListOf<String>()
        val gate = AgentFramePublicationGate<String>(
            onStateChanged = {},
            onDisableAutomation = {},
            onClear = { published.clear() },
            onPublish = { published.add(it) }
        )
        gate.setEnabled(true)

        val rejection = gate.publish(null, { "target_game_foreground" }) {
            "agent_frame_encoder_rejected"
        }

        assertEquals("agent_frame_encoder_rejected", rejection)
        assertTrue(published.isEmpty())
    }

    @Test
    fun nullFrameUsesHudRejectionWhenScreenDoesNotLookLikeGame() {
        val published = mutableListOf<String>()
        val gate = AgentFramePublicationGate<String>(
            onStateChanged = {},
            onDisableAutomation = {},
            onClear = { published.clear() },
            onPublish = { published.add(it) }
        )
        gate.setEnabled(true)

        val rejection = gate.publish(null, { "target_game_foreground" }) {
            "hud_not_likely_game_screen"
        }

        assertEquals("hud_not_likely_game_screen", rejection)
        assertTrue(published.isEmpty())
    }

    @Test
    fun pauseWaitsForInFlightPublicationThenClearsIt() {
        val published = Collections.synchronizedList(mutableListOf<String>())
        val publishEntered = CountDownLatch(1)
        val allowPublishToFinish = CountDownLatch(1)
        val pauseStarted = CountDownLatch(1)
        val pauseFinished = CountDownLatch(1)
        val gate = AgentFramePublicationGate<String>(
            onStateChanged = {},
            onDisableAutomation = {},
            onClear = { published.clear() },
            onPublish = {
                published.add(it)
                publishEntered.countDown()
                check(allowPublishToFinish.await(5, TimeUnit.SECONDS))
            }
        )
        gate.setEnabled(true)

        val publisher = Thread {
            gate.publish("in-flight-frame", { "target_game_foreground" }) { "agent_frame_encoder_rejected" }
        }
        publisher.start()
        assertTrue("publication did not enter callback", publishEntered.await(2, TimeUnit.SECONDS))

        val pauser = Thread {
            pauseStarted.countDown()
            gate.setEnabled(false)
            pauseFinished.countDown()
        }
        pauser.start()
        try {
            assertTrue("pause thread did not start", pauseStarted.await(2, TimeUnit.SECONDS))
            assertFalse(
                "pause must serialize behind the in-flight publication",
                pauseFinished.await(100, TimeUnit.MILLISECONDS)
            )
        } finally {
            allowPublishToFinish.countDown()
        }

        publisher.join(2_000)
        pauser.join(2_000)
        assertFalse("publisher thread did not finish", publisher.isAlive)
        assertFalse("pause thread did not finish", pauser.isAlive)
        assertTrue("pause did not complete", pauseFinished.await(1, TimeUnit.SECONDS))
        assertTrue("pause must clear the just-published frame", published.isEmpty())
        assertEquals("recognition_paused", gate.publish("late-frame", { "target_game_foreground" }) { "agent_frame_encoder_rejected" })
    }
}
