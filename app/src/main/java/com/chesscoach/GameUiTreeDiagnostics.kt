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
    @Volatile private var enabled = false
    @Volatile private var includeText = false
    @Volatile private var snapshot: JSONObject? = null

    fun start(includeVisibleText: Boolean) {
        includeText = includeVisibleText
        snapshot = null
        enabled = true
    }
    fun stop() { enabled = false; includeText = false }
    fun isEnabled(): Boolean = enabled

    fun capture(root: AccessibilityNodeInfo) {
        if (!enabled) return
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
            if (includeText) {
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
        snapshot = JSONObject()
            .put("capturedAtEpochMs", System.currentTimeMillis())
            .put("nodeCount", count)
            .put("truncated", queue.isNotEmpty())
            .put("visibleTextOptIn", includeText)
            .put("nodes", nodes)
    }

    fun buildReport(context: Context): String {
        val game = try {
            val info = context.packageManager.getPackageInfo(TARGET_PACKAGE, 0)
            JSONObject().put("installed", true).put("versionName", info.versionName ?: "unknown")
                .put("versionCode", if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong())
        } catch (_: Exception) { JSONObject().put("installed", false) }
        val app = context.packageManager.getPackageInfo(context.packageName, 0)
        val appCode = if (Build.VERSION.SDK_INT >= 28) app.longVersionCode else app.versionCode.toLong()
        return JSONObject()
            .put("reportType", "jcc_android_accessibility_probe")
            .put("schemaVersion", 1)
            .put("generatedAtEpochMs", System.currentTimeMillis())
            .put("device", JSONObject().put("manufacturer", Build.MANUFACTURER.take(40))
                .put("model", Build.MODEL.take(60)).put("androidSdk", Build.VERSION.SDK_INT)
                .put("release", Build.VERSION.RELEASE.take(20)))
            .put("coachApp", JSONObject().put("versionName", app.versionName ?: "unknown").put("versionCode", appCode))
            .put("game", game)
            .put("accessibilityServiceConnected", ChessCoachAccessibilityService.isConnected())
            .put("targetGameForeground", ChessCoachAccessibilityService.isTargetGameForeground())
            .put("probeEnabledAtExport", enabled)
            .put("snapshot", snapshot ?: JSONObject.NULL)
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
