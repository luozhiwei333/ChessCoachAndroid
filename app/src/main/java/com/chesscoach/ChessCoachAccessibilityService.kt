package com.chesscoach

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Bitmap
import android.graphics.Color
import android.view.Display
import android.os.Build
import java.util.concurrent.Executor
import android.os.Handler
import android.os.Looper
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import java.util.concurrent.atomic.AtomicBoolean

/**
 * User-enabled gesture bridge for the official JCC CN Android client.
 *
 * This service deliberately does not decide what to do. A separate verified
 * game-state/action planner must submit one bounded gesture at a time.
 * A successful callback means Android completed the gesture, not that the
 * game accepted the intended purchase/equip/drag.
 */
class ChessCoachAccessibilityService : AccessibilityService() {

    companion object {
        const val TARGET_GAME_PACKAGE = "com.tencent.jkchess"
        private const val MIN_GESTURE_DURATION_MS = 40L
        private const val MAX_GESTURE_DURATION_MS = 2_000L

        @Volatile
        private var instance: ChessCoachAccessibilityService? = null

        private val automationEnabled = AtomicBoolean(false)

        /** Experimental still-image path; caller owns and must recycle a successful bitmap. */
        fun captureGameScreenshot(callback: (Result<Bitmap>) -> Unit) {
            val service = instance
            if (service == null) {
                callback(Result.failure(IllegalStateException("accessibility_service_disconnected")))
                return
            }
            service.captureTargetGameScreenshot(callback)
        }

        fun isConnected(): Boolean = instance != null

        /** Distinguishes a disabled system toggle from a service that is enabled but not bound. */
        fun isEnabledInSystem(context: Context): Boolean {
            val enabled = Settings.Secure.getInt(
                context.contentResolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                0
            ) == 1
            if (!enabled) return false
            val expected = ComponentName(context, ChessCoachAccessibilityService::class.java)
                .flattenToString()
            val services = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            return services.split(':').any { it.equals(expected, ignoreCase = true) }
        }

        fun refreshProbePolling() { instance?.beginProbePolling() }

        fun stopProbePolling() {
            val service = instance ?: return
            service.mainHandler.removeCallbacks(service.probePoll)
        }

        /** True only when the official JCC CN package is the active application window. */
        fun isTargetGameForeground(): Boolean =
            instance?.getForegroundPackage() == TARGET_GAME_PACKAGE

        /**
         * Privacy-safe foreground diagnosis. Never returns or logs the actual package name.
         */
        fun foregroundStatusCode(): String {
            val service = instance ?: return "accessibility_service_disconnected"
            val foregroundPackage = service.getForegroundPackage()
                ?: return "foreground_window_unavailable"
            return if (foregroundPackage == TARGET_GAME_PACKAGE) {
                "target_game_foreground"
            } else {
                "other_app_foreground"
            }
        }

        /** Explicit user opt-in is required for any gesture to be dispatched. */
        fun setAutomationEnabled(enabled: Boolean) {
            automationEnabled.set(enabled)
        }

        fun isAutomationEnabled(): Boolean = automationEnabled.get()

        /** Best-effort visibility check of the interactive windows on the default display.
         * No window/package metadata is persisted. Missing or ambiguous bounds fail closed.
         */
        fun isTargetPointClear(x: Float, y: Float): Boolean {
            val service = instance ?: return false
            return try {
                val metrics = DisplayMetrics()
                @Suppress("DEPRECATION")
                (service.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
                val point = NormalizedScreenCoordinates.map(x, y, metrics.widthPixels, metrics.heightPixels)
                    ?: return false
                val observed = service.windows.map { window ->
                    val bounds = android.graphics.Rect()
                    window.getBoundsInScreen(bounds)
                    val target = window.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                        try { window.root?.packageName?.toString() == TARGET_GAME_PACKAGE }
                        catch (_: Exception) { false }
                    TrialWindowSafety.Window(window.id, window.layer, target,
                        bounds.left, bounds.top, bounds.right, bounds.bottom)
                }
                instance === service && TrialWindowSafety.isClear(point, observed)
            } catch (_: Exception) { false }
        }

        fun tap(
            x: Float,
            y: Float,
            durationMs: Long = 90L,
            canDispatch: () -> Boolean,
            callback: (GestureDispatchResult) -> Unit
        ) {
            val service = instance
            if (service == null) {
                callback(GestureDispatchResult.rejected("Accessibility service is not connected"))
                return
            }
            service.dispatchNormalized(x, y, x, y, durationMs, callback, canDispatch)
        }

        fun swipe(
            startX: Float,
            startY: Float,
            endX: Float,
            endY: Float,
            durationMs: Long = 320L,
            callback: (GestureDispatchResult) -> Unit
        ) {
            val service = instance
            if (service == null) {
                callback(GestureDispatchResult.rejected("Accessibility service is not connected"))
                return
            }
            service.dispatchNormalized(startX, startY, endX, endY, durationMs, callback)
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val gestureInFlight = AtomicBoolean(false)
    private val screenshotInFlight = AtomicBoolean(false)
    private val screenshotTestTriggered = AtomicBoolean(false)

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        if (GameUiTreeDiagnostics.isEnabled()) beginProbePolling()
    }


    /**
     * Experimental screenshot API. It is intentionally not wired into CaptureService's
     * production frame pipeline yet; MediaProjection remains the active capture source.
     */
    private fun captureTargetGameScreenshot(callback: (Result<Bitmap>) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            callback(Result.failure(UnsupportedOperationException("accessibility_screenshot_requires_api_30")))
            return
        }
        if (!screenshotInFlight.compareAndSet(false, true)) {
            callback(Result.failure(IllegalStateException("accessibility_screenshot_busy")))
            return
        }
        if (getForegroundPackage() != TARGET_GAME_PACKAGE) {
            screenshotInFlight.set(false)
            callback(Result.failure(IllegalStateException("target_game_not_foreground")))
            return
        }

        val executor = Executor { command -> mainHandler.post(command) }
        val screenshotCallback = object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(screenshot: ScreenshotResult) {
                var output: Bitmap? = null
                var failure: Throwable? = null
                val buffer = screenshot.hardwareBuffer
                try {
                    val hardwareBitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                        ?: throw IllegalStateException("accessibility_screenshot_bitmap_unavailable")
                    output = hardwareBitmap.copy(Bitmap.Config.ARGB_8888, false)
                        ?: throw IllegalStateException("accessibility_screenshot_copy_failed")
                    if (hardwareBitmap !== output) hardwareBitmap.recycle()
                } catch (error: Throwable) {
                    failure = error
                } finally {
                    try { buffer.close() } catch (_: Exception) { }
                    screenshotInFlight.set(false)
                }
                if (failure != null) callback(Result.failure(failure!!))
                else callback(Result.success(output!!))
            }

            override fun onFailure(errorCode: Int) {
                screenshotInFlight.set(false)
                callback(Result.failure(IllegalStateException("accessibility_screenshot_error_$errorCode")))
            }
        }

        try {
            val targetWindow = if (Build.VERSION.SDK_INT >= 34) {
                windows.firstOrNull { window ->
                    window.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                        try { window.root?.packageName?.toString() == TARGET_GAME_PACKAGE }
                        catch (_: Exception) { false }
                }
            } else null
            when (AccessibilityScreenshotStrategy.choose(Build.VERSION.SDK_INT, targetWindow != null)) {
                AccessibilityScreenshotPath.UNSUPPORTED -> {
                    screenshotInFlight.set(false)
                    callback(Result.failure(UnsupportedOperationException("accessibility_screenshot_requires_api_30")))
                }
                AccessibilityScreenshotPath.TARGET_WINDOW ->
                    takeScreenshotOfWindow(targetWindow!!.id, executor, screenshotCallback)
                AccessibilityScreenshotPath.DISPLAY ->
                    takeScreenshot(Display.DEFAULT_DISPLAY, executor, screenshotCallback)
            }
        } catch (error: Throwable) {
            screenshotInFlight.set(false)
            callback(Result.failure(error))
        }
    }

    private fun beginProbePolling() {
        mainHandler.removeCallbacks(probePoll)
        mainHandler.postDelayed(probePoll, 100L)
    }

    private val probePoll = object : Runnable {
        override fun run() {
            if (!GameUiTreeDiagnostics.isEnabled()) return
            GameUiTreeDiagnostics.recordForegroundPollAttempt()
            val root = try {
                val active = rootInActiveWindow
                if (active?.packageName?.toString() == TARGET_GAME_PACKAGE) active
                else windows
                    .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                    .sortedByDescending { it.layer }
                    .firstNotNullOfOrNull { window ->
                        try {
                            window.root?.takeIf { it.packageName?.toString() == TARGET_GAME_PACKAGE }
                        } catch (_: Exception) { null }
                    }
            } catch (_: Exception) { null }
            if (root == null) {
                GameUiTreeDiagnostics.recordFailure("foreground_poll", "target_root_unavailable")
            } else {
                GameUiTreeDiagnostics.capture(root, "foreground_poll")
            }
            if (GameUiTreeDiagnostics.isEnabled()) mainHandler.postDelayed(this, 800L)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val root = try { rootInActiveWindow } catch (_: Exception) { null }
        val targetGameForeground =
            root?.packageName?.toString() == TARGET_GAME_PACKAGE ||
                getForegroundPackage() == TARGET_GAME_PACKAGE
        if (targetGameForeground) runArmedScreenshotTestOnce()

        if (!GameUiTreeDiagnostics.isEnabled()) return
        GameUiTreeDiagnostics.recordAccessibilityEvent()
        if (root == null) {
            GameUiTreeDiagnostics.recordFailure("accessibility_event", "active_root_unavailable")
            return
        }
        if (root.packageName?.toString() != TARGET_GAME_PACKAGE) {
            GameUiTreeDiagnostics.recordFailure("accessibility_event", "active_root_not_target_package")
            return
        }
        GameUiTreeDiagnostics.capture(root, "accessibility_event")
    }

    /** One-shot, user-armed validation. It stores metrics only, never the screenshot itself. */
    private fun runArmedScreenshotTestOnce() {
        val prefs = getSharedPreferences("coach_settings", MODE_PRIVATE)
        if (!prefs.getBoolean("accessibility_screenshot_test_armed", false)) return
        if (!screenshotTestTriggered.compareAndSet(false, true)) return
        prefs.edit().putBoolean("accessibility_screenshot_test_armed", false).apply()
        captureTargetGameScreenshot { result ->
            result.fold(
                onSuccess = { bitmap ->
                    try {
                        val stepX = (bitmap.width / 64).coerceAtLeast(1)
                        val stepY = (bitmap.height / 64).coerceAtLeast(1)
                        var total = 0
                        var dark = 0
                        var luminanceSum = 0L
                        var y = 0
                        while (y < bitmap.height) {
                            var x = 0
                            while (x < bitmap.width) {
                                val pixel = bitmap.getPixel(x, y)
                                val luminance = (Color.red(pixel) * 299 + Color.green(pixel) * 587 +
                                    Color.blue(pixel) * 114) / 1000
                                luminanceSum += luminance
                                if (luminance < 12) dark++
                                total++
                                x += stepX
                            }
                            y += stepY
                        }
                        val average = if (total == 0) 0 else (luminanceSum / total).toInt()
                        val darkPercent = if (total == 0) 100 else dark * 100 / total
                        prefs.edit()
                            .putString("accessibility_screenshot_test_result", "成功")
                            .putInt("accessibility_screenshot_test_width", bitmap.width)
                            .putInt("accessibility_screenshot_test_height", bitmap.height)
                            .putInt("accessibility_screenshot_test_dark_percent", darkPercent)
                            .putInt("accessibility_screenshot_test_average_luminance", average)
                            .apply()
                    } finally {
                        bitmap.recycle()
                    }
                },
                onFailure = { error ->
                    val reason = error.message.orEmpty()
                        .lowercase()
                        .replace(Regex("[^a-z0-9_]+"), "_")
                        .take(80)
                        .ifEmpty { "screenshot_failed" }
                    prefs.edit()
                        .putString("accessibility_screenshot_test_result", "失败：$reason")
                        .apply()
                }
            )
            screenshotTestTriggered.set(false)
        }
    }

    override fun onInterrupt() {
        automationEnabled.set(false)
        gestureInFlight.set(false)
    }

    override fun onDestroy() {
        automationEnabled.set(false)
        gestureInFlight.set(false)
        mainHandler.removeCallbacks(probePoll)
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun dispatchNormalized(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long,
        callback: (GestureDispatchResult) -> Unit,
        canDispatch: () -> Boolean = { true }
    ) {
        mainHandler.post {
            if (!automationEnabled.get()) {
                callback(GestureDispatchResult.rejected("Automation is disabled"))
                return@post
            }
            if (!gestureInFlight.compareAndSet(false, true)) {
                callback(GestureDispatchResult.rejected("Another gesture is still in progress"))
                return@post
            }

            var finished = false
            fun finish(result: GestureDispatchResult) {
                if (!finished) {
                    finished = true
                    gestureInFlight.set(false)
                    callback(result)
                }
            }

            val foregroundPackage = getForegroundPackage()
            if (foregroundPackage != TARGET_GAME_PACKAGE) {
                finish(GestureDispatchResult.rejected("Target game is not the foreground app"))
                return@post
            }

            if (durationMs !in MIN_GESTURE_DURATION_MS..MAX_GESTURE_DURATION_MS) {
                finish(GestureDispatchResult.rejected("Gesture duration is outside the safe range"))
                return@post
            }

            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)

            val start = NormalizedScreenCoordinates.map(startX, startY, metrics.widthPixels, metrics.heightPixels)
            val end = NormalizedScreenCoordinates.map(endX, endY, metrics.widthPixels, metrics.heightPixels)
            if (start == null || end == null) {
                finish(GestureDispatchResult.rejected("Gesture coordinates are invalid or outside the screen"))
                return@post
            }

            val path = Path().apply {
                moveTo(start.x.toFloat(), start.y.toFloat())
                lineTo(end.x.toFloat(), end.y.toFloat())
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs))
                .build()

            if (instance !== this || !automationEnabled.get() ||
                !runCatching { canDispatch() }.getOrDefault(false)
            ) {
                finish(GestureDispatchResult.rejected("Gesture request expired before dispatch"))
                return@post
            }
            val accepted = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        finish(GestureDispatchResult.completed())
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        finish(GestureDispatchResult.rejected("Android cancelled the gesture"))
                    }
                },
                mainHandler
            )

            if (!accepted) {
                finish(GestureDispatchResult.rejected("Android rejected the gesture request"))
            }
        }
    }

    private fun getForegroundPackage(): String? {
        return try {
            rootInActiveWindow?.packageName?.toString()
                ?: windows
                    .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                    .maxByOrNull { it.layer }
                    ?.root
                    ?.packageName
                    ?.toString()
        } catch (_: Exception) {
            null
        }
    }
}

/** Result describes Android gesture dispatch only; game-state verification is a separate step. */
data class GestureDispatchResult(
    val acceptedByAndroid: Boolean,
    val completedByAndroid: Boolean,
    val reason: String?
) {
    companion object {
        fun completed() = GestureDispatchResult(true, true, null)
        fun rejected(reason: String) = GestureDispatchResult(false, false, reason)
    }
}
