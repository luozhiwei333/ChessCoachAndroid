package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Test

class TrialQuoteMetricsTest {
    @Test fun noActivityOrStaleHintsDoNotProduceReports() {
        val m = TrialQuoteMetrics()
        m.hint(100,99)
        m.hint(100,1601)
        assertEquals(null, m.diagnostic())
        m.extraStart()
        assertEquals("shop_live_e1_q0_h0_ms0", m.diagnostic())
    }

    @Test fun countsFirstHintPerCaptureAndAveragesRemainingTime() {
        val m = TrialQuoteMetrics()
        m.quote(100)
        m.quote(100)
        m.hint(100,600)
        m.hint(100,1000)
        m.quote(2300)
        m.quote(2000)
        m.quote(3600)
        m.hint(3600,5100)
        m.hint(2300,2400)
        assertEquals("shop_live_e0_q3_h2_ms500", m.diagnostic())
        assertEquals(m.diagnostic(), m.diagnostic())
    }
}
