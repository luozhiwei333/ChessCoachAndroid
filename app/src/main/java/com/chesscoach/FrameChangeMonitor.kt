package com.chesscoach

import android.media.Image
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight ROI difference-hash monitor adapted from the MIT-licensed
 * jcc-replay-analyst/src/frame_monitor.py by Xu Yunpeng (HuanNan).
 *
 * Samples tiny 9x8 grids directly from MediaProjection RGBA frames. This avoids
 * allocating a full Bitmap for every frame. Both upper and lower shop candidate
 * bands are monitored because mobile layouts are not consistent across devices.
 */
internal data class FrameMonitorRegion(
    val name: String,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val threshold: Int
)

internal val FRAME_MONITOR_REGIONS = listOf(
    FrameMonitorRegion("hud_top", 0.00f, 0.00f, 1.00f, 0.07f, 5),
    // The full-screen shop/bench grids undersample these small phone counters.
    FrameMonitorRegion("hud_gold", .922f, .860f, .040f, .050f, 6),
    FrameMonitorRegion("hud_xp", .062f, .765f, .040f, .030f, 6),
    FrameMonitorRegion("hud_level", .111f, .931f, .020f, .042f, 6),
    FrameMonitorRegion("trait_left", 0.00f, 0.05f, 0.08f, 0.75f, 5),
    FrameMonitorRegion("bench_row", 0.18f, 0.75f, 0.60f, 0.08f, 6),
    // Candidate bands only: neither is treated as the confirmed shop ROI.
    FrameMonitorRegion("shop_upper_candidate", 0.05f, 0.08f, 0.90f, 0.20f, 8),
    FrameMonitorRegion("shop_lower_candidate", 0.05f, 0.78f, 0.90f, 0.20f, 8),
    FrameMonitorRegion("center_popup", 0.22f, 0.22f, 0.56f, 0.50f, 10),
    FrameMonitorRegion("right_panel", 0.90f, 0.05f, 0.10f, 0.80f, 6),
    FrameMonitorRegion("carry_zone", 0.08f, 0.10f, 0.65f, 0.65f, 22)
)

internal fun shopCandidateRegionForBand(band: String): String? = when (band) {
    "top" -> "shop_upper_candidate"
    "bottom" -> "shop_lower_candidate"
    else -> null
}


internal fun shopBandHasVisualChange(band: String, changedRegions: Set<String>): Boolean {
    val expected = shopCandidateRegionForBand(band) ?: return false
    return expected in changedRegions
}

/** Never consume a stable screen change before a new OCR job can be started. */
internal fun isOcrDue(
    previousMs: Long, nowMs: Long, busy: Boolean, sampleChanges: () -> Boolean
): Boolean {
    if (busy) return false
    val elapsed = nowMs - previousMs
    if (previousMs != 0L && elapsed < 1_200L) return false
    val changed = sampleChanges() // Update the baseline even on forced samples.
    return changed || previousMs == 0L || elapsed >= 5_000L
}

class FrameChangeMonitor {
    private val previous = mutableMapOf<String, Long>()
    private var lastChangedRegions: Set<String> = emptySet()

    @Synchronized
    fun changedRegionNames(): Set<String> = lastChangedRegions

    @Synchronized
    fun shouldAnalyze(image: Image): Boolean {
        if (image.width <= image.height || image.planes.isEmpty()) return false
        val plane = image.planes[0]
        val buffer = plane.buffer
        val base = buffer.position()
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val firstFrame = previous.isEmpty()
        var decisionEvent = false
        val changedRegions = linkedSetOf<String>()

        for (region in FRAME_MONITOR_REGIONS) {
            val left = (region.x * image.width).toInt().coerceIn(0, image.width - 1)
            val top = (region.y * image.height).toInt().coerceIn(0, image.height - 1)
            val right = max(left + 1, min(image.width, ((region.x + region.w) * image.width).toInt()))
            val bottom = max(top + 1, min(image.height, ((region.y + region.h) * image.height).toInt()))
            val current = differenceHash(
                buffer, base, rowStride, pixelStride,
                left, top, right, bottom
            )
            val old = previous.put(region.name, current)
            if (old != null && hammingDistance(old, current) >= region.threshold) {
                changedRegions.add(region.name)
                if (region.name != "carry_zone") decisionEvent = true
            }
        }
        lastChangedRegions = changedRegions
        return firstFrame || decisionEvent
    }

    @Synchronized
    fun reset() {
        previous.clear()
        lastChangedRegions = emptySet()
    }

    private fun differenceHash(
        buffer: java.nio.ByteBuffer,
        base: Int,
        rowStride: Int,
        pixelStride: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ): Long {
        val samples = IntArray(9 * 8)
        for (y in 0 until 8) {
            val py = (top + ((y + 0.5f) * (bottom - top) / 8f).toInt()).coerceIn(top, bottom - 1)
            for (x in 0 until 9) {
                val px = (left + ((x + 0.5f) * (right - left) / 9f).toInt()).coerceIn(left, right - 1)
                val offset = base + py * rowStride + px * pixelStride
                if (offset < 0 || offset + 2 >= buffer.limit()) continue
                val r = buffer.get(offset).toInt() and 0xFF
                val g = buffer.get(offset + 1).toInt() and 0xFF
                val b = buffer.get(offset + 2).toInt() and 0xFF
                samples[y * 9 + x] = (299 * r + 587 * g + 114 * b) / 1000
            }
        }
        var hash = 0L
        for (y in 0 until 8) {
            val row = y * 9
            for (x in 0 until 8) {
                hash = (hash shl 1) or (if (samples[row + x] > samples[row + x + 1]) 1L else 0L)
            }
        }
        return hash
    }

    private fun hammingDistance(a: Long, b: Long): Int =
        java.lang.Long.bitCount(a xor b)
}
