package com.chesscoach

import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject

/** Explicit local-only probe of data exposed by Android accessibility. */
object GameUiTreeDiagnostics {
    private const val TARGET_PACKAGE = "com.tencent.jkchess"
    private const val MAX_NODES = 240
    private val lock = Any()
    @Volatile private var enabled = false
    @Volatile private var includeText = false
    @Volatile private var snapshot: JSONObject? = null
    private var startedAtEpochMs = 0L
    private var stoppedAtEpochMs = 0L
    private var accessibilityEventCount = 0
    private var eventCaptureSuccessCount = 0
    private var foregroundPollAttempts = 0
    private var foregroundPollSuccessCount = 0
    private var maxNodeCount = 0
    private var lastCaptureAtEpochMs = 0L
    private var lastFailureReason = "not_started"
    private var lastSuccessSource = "none"

    fun start(includeVisibleText: Boolean) = synchronized(lock) {
        includeText = includeVisibleText
        snapshot = null
        startedAtEpochMs = System.currentTimeMillis()
        stoppedAtEpochMs = 0L
        accessibilityEventCount = 0
        eventCaptureSuccessCount = 0
        foregroundPollAttempts = 0
        foregroundPollSuccessCount = 0
        maxNodeCount = 0
        lastCaptureAtEpochMs = 0L
        lastFailureReason = "waiting_for_target_game_window"
        lastSuccessSource = "none"
        enabled = true
        ChessCoachAccessibilityService.refreshProbePolling()
    }

    fun stop() = synchronized(lock) {
        enabled = false
        includeText = false
        if (startedAtEpochMs > 0L && stoppedAtEpochMs == 0L) {
            stoppedAtEpochMs = System.currentTimeMillis()
        }
        ChessCoachAccessibilityService.stopProbePolling()
    }

    fun isEnabled(): Boolean = enabled

    fun recordAccessibilityEvent() = synchronized(lock) {
        if (enabled) accessibilityEventCount++
    }

    fun recordForegroundPollAttempt() = synchronized(lock) {
        if (enabled) foregroundPollAttempts++
    }

    fun recordFailure(source: String, reason: String) = synchronized(lock) {
        if (enabled) lastFailureReason = "${source}_${reason}".take(100)
    }

    fun capture(root: AccessibilityNodeInfo, source: String): Boolean {
        if (!enabled) return false
        if (root.packageName?.toString() != TARGET_PACKAGE) {
            recordFailure(source, "root_not_target_package")
            return false
        }

        val textAllowed = includeText
        val nodes = JSONArray()
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var count = 0
        while (queue.isNotEmpty() && count < MAX_NODES) {
            val (node, depth) = queue.removeFirst()
            count++
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val item = JSONObject()
                .put("depth", depth)
                .put("class", node.className?.toString()?.take(80) ?: "")
                .put("clickable", node.isClickable)
                .put("bounds", JSONArray().put(rect.left).put(rect.top).put(rect.right).put(rect.bottom))
            if (textAllowed) {
                val text = node.text?.toString()?.trim().orEmpty()
                val description = node.contentDescription?.toString()?.trim().orEmpty()
                if (text.isNotEmpty() && text.length <= 64 && !looksPersonal(text)) item.put("text", text)
                if (description.isNotEmpty() && description.length <= 64 && !looksPersonal(description)) item.put("description", description)
            }
            nodes.put(item)
            for (n in 0 until minOf(node.childCount, 40)) {
                try { node.getChild(n)?.let { queue.add(it to depth + 1) } } catch (_: Exception) { }
            }
        }
        val now = System.currentTimeMillis()
        val result = JSONObject()
            .put("capturedAtEpochMs", now)
            .put("source", source)
            .put("nodeCount", count)
            .put("truncated", queue.isNotEmpty())
            .put("visibleTextOptIn", textAllowed)
            .put("nodes", nodes)
        synchronized(lock) {
            if (!enabled) return false
            snapshot = result
            lastCaptureAtEpochMs = now
            maxNodeCount = maxOf(maxNodeCount, count)
            lastFailureReason = "none"
            lastSuccessSource = source
            if (source == "accessibility_event") eventCaptureSuccessCount++
            if (source == "foreground_poll") foregroundPollSuccessCount++
        }
        return true
    }

    fun buildReport(context: Context): String {
        val game = try {
            val info = context.packageManager.getPackageInfo(TARGET_PACKAGE, 0)
            JSONObject().put("installed", true).put("versionName", info.versionName ?: "unknown")
                .put("versionCode", if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong())
        } catch (_: Exception) { JSONObject().put("installed", false) }
        val app = context.packageManager.getPackageInfo(context.packageName, 0)
        val appCode = if (Build.VERSION.SDK_INT >= 28) app.longVersionCode else app.versionCode.toLong()
        val now = System.currentTimeMillis()
        val session = synchronized(lock) {
            val effectiveStop = if (stoppedAtEpochMs > 0L) stoppedAtEpochMs else if (startedAtEpochMs > 0L && enabled) now else 0L
            JSONObject()
                .put("startedAtEpochMs", startedAtEpochMs)
                .put("stoppedAtEpochMs", stoppedAtEpochMs)
                .put("durationMs", if (startedAtEpochMs > 0L && effectiveStop >= startedAtEpochMs) effectiveStop - startedAtEpochMs else 0L)
                .put("accessibilityEventCount", accessibilityEventCount)
                .put("eventCaptureSuccessCount", eventCaptureSuccessCount)
                .put("foregroundPollAttempts", foregroundPollAttempts)
                .put("foregroundPollSuccessCount", foregroundPollSuccessCount)
                .put("maxNodeCount", maxNodeCount)
                .put("lastCaptureAtEpochMs", lastCaptureAtEpochMs)
                .put("lastSuccessSource", lastSuccessSource)
                .put("lastFailureReason", lastFailureReason)
                .put("probeEnabledAtExport", enabled)
        }
        val lastSnapshot = synchronized(lock) { snapshot?.let { JSONObject(it.toString()) } ?: JSONObject.NULL }
        return JSONObject()
            .put("reportType", "jcc_android_accessibility_probe")
            .put("schemaVersion", 2)
            .put("generatedAtEpochMs", now)
            .put("device", JSONObject().put("manufacturer", Build.MANUFACTURER.take(40))
                .put("model", Build.MODEL.take(60)).put("androidSdk", Build.VERSION.SDK_INT)
                .put("release", Build.VERSION.RELEASE.take(20)))
            .put("coachApp", JSONObject().put("versionName", app.versionName ?: "unknown").put("versionCode", appCode))
            .put("game", game)
            .put("accessibilityServiceConnected", ChessCoachAccessibilityService.isConnected())
            .put("targetGameForegroundAtExport", ChessCoachAccessibilityService.isTargetGameForeground())
            .put("probeSession", session)
            .put("snapshot", lastSnapshot)
            .put("limitations", JSONArray().put("Only Android accessibility-exposed nodes are visible; canvas content may not be exposed.")
                .put("No private app files, process memory, screenshots, or network uploads are accessed."))
            .toString(2)
    }

    private fun looksPersonal(value: String): Boolean {
        val lower = value.lowercase()
        val markers = listOf("账号", "昵称", "好友", "聊天", "手机号", "微信", "验证码", "邮箱", "绑定", "登录", "uid", "qq")
        return markers.any { lower.contains(it) } || Regex("1[3-9]\\d{9}").containsMatchIn(value)
    }
}
