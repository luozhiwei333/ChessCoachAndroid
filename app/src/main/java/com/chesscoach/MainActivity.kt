package com.chesscoach

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.chesscoach.automation.agent.AgentDiagnosticJournal
import java.io.File

class MainActivity : Activity() {
    private val captureRequest = 1001
    private val folderRequest = 1002
    private var recognitionEnabled = false
    private lateinit var lockButton: Button
    private lateinit var statusText: TextView
    private lateinit var shopCalibrationStatus: TextView

    private val prefs by lazy { getSharedPreferences("coach_settings", MODE_PRIVATE) }
    private val ink = Color.rgb(235, 240, 248)
    private val muted = Color.rgb(151, 164, 183)
    private val accent = Color.rgb(91, 157, 255)
    private val panel = Color.rgb(25, 34, 49)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(13, 20, 31)
        window.navigationBarColor = Color.rgb(13, 20, 31)
        recognitionEnabled = prefs.getBoolean("recognition_enabled", false)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(13, 20, 31))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(dp(18), dp(18), dp(18), dp(28))
            addView(root)
        }

        val hero = card()
        hero.setPadding(dp(20), dp(22), dp(20), dp(20))
        hero.addView(TextView(this).apply {
            text = "AUTONOMOUS GAMEPLAY ASSISTANT"
            textSize = 11f
            letterSpacing = 0.12f
            setTextColor(accent)
            typeface = Typeface.DEFAULT_BOLD
        })
        hero.addView(TextView(this).apply {
            text = "金铲铲 AI 实战指挥官"
            textSize = 27f
            setTextColor(ink)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(5))
        })
        hero.addView(TextView(this).apply {
            text = "局势识别与自动化决策研发中"
            textSize = 13f
            setTextColor(muted)
        })
        statusText = TextView(this).apply {
            text = if (recognitionEnabled) "识别开关：已开启" else "识别开关：已暂停"
            textSize = 13f
            setTextColor(if (recognitionEnabled) Color.rgb(116, 215, 166) else muted)
            setPadding(0, dp(16), 0, 0)
        }
        hero.addView(statusText)
        root.addView(hero, sectionParams())

        val workflow = card()
        addHeading(workflow, "对局控制", "识别与悬浮助手分开控制；默认不自动识别。")
        val permissionButton = actionButton("检查 / 开启悬浮窗权限", false)
        permissionButton.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)))
        }
        workflow.addView(permissionButton, itemParams())

        workflow.addView(actionButton("启用无障碍服务（系统确认）", false).apply {
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }, itemParams())
        workflow.addView(actionButton("授权游戏资源文件夹（可选）", false).apply {
            setOnClickListener { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), folderRequest) }
        }, itemParams())
        workflow.addView(TextView(this).apply {
            text = "返回软件后会刷新权限状态。无障碍、悬浮窗和屏幕采集仍须由 Android 系统确认。文件夹授权仅限你主动选择的目录。"
            textSize = 12f
            setTextColor(muted)
            setPadding(dp(4), dp(8), dp(4), dp(2))
        }, itemParams())

        val candidates = ChampionCatalogLoader.load(assets)?.entries.orEmpty()
            .sortedWith(compareBy({ it.cost }, { it.name }))
        val chooseTarget = actionButton("选择首格试购目标", false)
        fun refreshTarget() {
            val id = prefs.getString(ShopTrial.TARGET_KEY, null)?.substringBefore('|')
            val selected = candidates.singleOrNull { it.id == id }
            chooseTarget.text = selected?.let { "首格试购目标 · ${it.name}（${it.cost} 金币）" }
                ?: "首格试购已关闭 · 选择目标"
        }
        refreshTarget()
        chooseTarget.setOnClickListener {
            val labels = listOf("关闭试购") + candidates.map { "${it.cost} 金币 · ${it.name}" }
            android.app.AlertDialog.Builder(this)
                .setTitle("仅限第一格，仍需手动二次确认")
                .setItems(labels.toTypedArray()) { _, index ->
                    val chosen = candidates.getOrNull(index - 1)
                    prefs.edit().putString(ShopTrial.TARGET_KEY,
                        chosen?.let { "${it.id}|${java.util.UUID.randomUUID()}" }).apply()
                    refreshTarget()
                }.show()
        }
        workflow.addView(chooseTarget, itemParams())
        val captureButton = actionButton("授权屏幕采集并启动助手", true)
        captureButton.setOnClickListener {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            startActivityForResult(manager.createScreenCaptureIntent(), captureRequest)
        }
        workflow.addView(actionButton("测试无共享屏幕截图（一次）", false).apply {
            setOnClickListener {
                if (!ChessCoachAccessibilityService.isConnected()) {
                    Toast.makeText(this@MainActivity, "请先在系统设置中启用并连接无障碍服务", Toast.LENGTH_LONG).show()
                } else {
                    prefs.edit()
                        .putBoolean("accessibility_screenshot_test_armed", true)
                        .putString("accessibility_screenshot_test_result", "等待进入金铲铲")
                        .apply()
                    Toast.makeText(this@MainActivity, "已准备一次截图测试。现在切换到金铲铲，进入游戏画面；不需要开启屏幕共享。", Toast.LENGTH_LONG).show()
                }
            }
        }, itemParams())
        workflow.addView(captureButton, itemParams())
        val note = TextView(this).apply {
            text = "进入真实对局后，可在悬浮控制面板手动开始或暂停识别。最小化只收起面板，不会暂停采集。"
            textSize = 12f
            setTextColor(muted)
            setPadding(dp(4), dp(10), dp(4), dp(4))
        }
        workflow.addView(note, itemParams())
        root.addView(workflow, sectionParams())

        val calibration = card()
        addHeading(calibration, "商店识别校准", "进入金铲铲真实对局并开启识别后，直接点击游戏内悬浮助手的「商店校准」，无需切出游戏。")
        shopCalibrationStatus = TextView(this).apply {
            textSize = 12f
            setPadding(dp(4), dp(8), dp(4), 0)
        }
        calibration.addView(shopCalibrationStatus)
        refreshShopCalibrationStatus()
        root.addView(calibration, sectionParams())

        val appearance = card()
        addHeading(appearance, "悬浮助手外观", "调节悬浮控制面板的透明度。")
        addSlider(appearance, "透明度", 80, prefs.getInt("overlay_alpha", 86) - 20, 20) { value ->
            prefs.edit().putInt("overlay_alpha", value).apply()
            updateOverlay()
        }
        lockButton = actionButton(
            if (prefs.getBoolean("overlay_locked", false)) "位置已锁定 · 点击解锁" else "位置可拖动 · 点击锁定",
            false
        )
        lockButton.setOnClickListener {
            val locked = !prefs.getBoolean("overlay_locked", false)
            prefs.edit().putBoolean("overlay_locked", locked).apply()
            refreshControlLabels()
        }
        appearance.addView(lockButton, itemParams())
        root.addView(appearance, sectionParams())

        val strategy = card()
        addHeading(strategy, "自动化研发状态", "目标是整局自动决策与操作，不再输出教练式文字建议。")
        addBullet(strategy, "当前版本用于验证屏幕采集、前台识别与视觉数据链路。")
        addBullet(strategy, "云端决策、操作执行和动作后状态复核仍在研发中。")
        addBullet(strategy, "自动操作尚未开放；不会把识别结果伪装成已执行的游戏操作。")
        root.addView(strategy, sectionParams())

        val gameProbe = card()
        addHeading(gameProbe, "游戏数据读取实验", "仅在你主动开启后读取游戏无障碍节点；默认只记录结构，不记录文字。")
        gameProbe.addView(actionButton("开始结构采集（不读取文字）", true).apply {
            setOnClickListener {
                GameUiTreeDiagnostics.start(false)
                Toast.makeText(this@MainActivity, "结构采集已开启，请切到金铲铲对局界面", Toast.LENGTH_LONG).show()
            }
        }, itemParams())
        gameProbe.addView(actionButton("开始文字采集（可能包含昵称）", false).apply {
            setOnClickListener {
                GameUiTreeDiagnostics.start(true)
                Toast.makeText(this@MainActivity, "文字采集已开启，请避开聊天、好友和个人资料界面", Toast.LENGTH_LONG).show()
            }
        }, itemParams())
        gameProbe.addView(actionButton("停止游戏数据采集", false).apply {
            setOnClickListener { GameUiTreeDiagnostics.stop() }
        }, itemParams())
        gameProbe.addView(actionButton("生成并分享设备诊断报告", true).apply {
            setOnClickListener { shareGameProbeReport() }
        }, itemParams())
        root.addView(gameProbe, sectionParams())

        val diagnostics = card()
        addHeading(diagnostics, "诊断与反馈", "优先分享脱敏事件日志；完整日志可能包含屏幕 OCR 文字。")
        val safeCopyButton = actionButton("复制脱敏诊断报告（推荐）", true)
        safeCopyButton.setOnClickListener { copySafeDiagnostics() }
        diagnostics.addView(safeCopyButton, itemParams())
        val copyButton = actionButton("复制完整原始日志（含 OCR 文字）", false)
        copyButton.setOnClickListener { copyDiagnostics() }
        diagnostics.addView(copyButton, itemParams())
        val clearButton = actionButton("清空旧诊断日志", false)
        clearButton.setOnClickListener {
            try {
                File(filesDir, "coach.log").writeText("")
                AgentDiagnosticJournal(filesDir).clear()
                Toast.makeText(this, "旧日志已清空", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "清空失败：" + e.message, Toast.LENGTH_LONG).show()
            }
        }
        diagnostics.addView(clearButton, itemParams())
        root.addView(diagnostics, sectionParams())

        root.addView(TextView(this).apply {
            text = "持续验证中 · 识别置信度不足时，教练会明确提示而不是猜测"
            textSize = 11f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
        })
        setContentView(scroll)
        refreshControlLabels()
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = GradientDrawable().apply {
            setColor(panel)
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), Color.argb(38, 141, 187, 255))
        }
    }

    private fun addHeading(container: LinearLayout, title: String, subtitle: String) {
        container.addView(TextView(this).apply {
            text = title
            textSize = 17f
            setTextColor(ink)
            typeface = Typeface.DEFAULT_BOLD
        })
        container.addView(TextView(this).apply {
            text = subtitle
            textSize = 12f
            setTextColor(muted)
            setPadding(0, dp(5), 0, dp(12))
        })
    }

    private fun actionButton(label: String, primary: Boolean): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        setTextColor(if (primary) Color.WHITE else ink)
        typeface = Typeface.DEFAULT_BOLD
        background = rounded(if (primary) Color.rgb(48, 112, 205) else Color.rgb(43, 55, 73), 12)
        minHeight = dp(50)
        minimumHeight = dp(50)
        setPadding(dp(16), dp(8), dp(16), dp(8))
        stateListAnimator = null
    }

    private fun addBullet(container: LinearLayout, message: String) {
        container.addView(TextView(this).apply {
            text = "•  " + message
            textSize = 13f
            setTextColor(Color.rgb(205, 215, 229))
            setPadding(0, dp(5), 0, dp(5))
        })
    }

    private fun addSlider(
        container: LinearLayout,
        title: String,
        max: Int,
        storedValue: Int,
        minimum: Int,
        onValue: (Int) -> Unit
    ) {
        val safe = storedValue.coerceIn(0, max)
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        line.addView(TextView(this).apply {
            text = title
            textSize = 13f
            setTextColor(ink)
        }, LinearLayout.LayoutParams(0, dp(34), 1f))
        val valueText = TextView(this).apply {
            text = (safe + minimum).toString()
            textSize = 12f
            setTextColor(muted)
        }
        line.addView(valueText)
        container.addView(line)
        container.addView(SeekBar(this).apply {
            this.max = max
            progress = safe
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    valueText.text = (progress + minimum).toString()
                    if (fromUser) onValue(progress + minimum)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        })
    }

    override fun onResume() {
        super.onResume()
        if (::statusText.isInitialized) refreshControlLabels()
    }

    private fun refreshShopCalibrationStatus() {
        if (!::shopCalibrationStatus.isInitialized) return
        val saved = ShopRegionCalibrationSecureStore.load(this)
        shopCalibrationStatus.text = if (saved == null) {
            "商店位置：尚未校准"
        } else {
            "商店位置：已校准 · 游戏版本 ${saved.gameBuild}"
        }
        shopCalibrationStatus.setTextColor(
            if (saved == null) muted else Color.rgb(116, 215, 166)
        )
    }

    private fun refreshControlLabels() {
        if (!::statusText.isInitialized) return
        refreshShopCalibrationStatus()
        recognitionEnabled = prefs.getBoolean("recognition_enabled", false)
        val overlayGranted = Settings.canDrawOverlays(this)
        val accessibilityConnected = ChessCoachAccessibilityService.isConnected()
        val accessibilityEnabled = ChessCoachAccessibilityService.isEnabledInSystem(this)
        val accessibilityStatus = when (accessibilityConnectionStatus(accessibilityEnabled, accessibilityConnected)) {
            "connected" -> "已连接"
            "enabled_but_disconnected" -> "系统授权已开启 · 服务暂未连接"
            else -> "系统开关未开启"
        }
        val screenshotResult = prefs.getString("accessibility_screenshot_test_result", "未测试").orEmpty()
        val screenshotDetail = if (screenshotResult == "成功") {
            val width = prefs.getInt("accessibility_screenshot_test_width", 0)
            val height = prefs.getInt("accessibility_screenshot_test_height", 0)
            val dark = prefs.getInt("accessibility_screenshot_test_dark_percent", 0)
            "截图实验：成功 ${width}×${height} · 暗像素 ${dark}%"
        } else "截图实验：$screenshotResult"
        statusText.text = "悬浮窗：${if (overlayGranted) "已授权" else "待授权"} · 无障碍：${accessibilityStatus}\\n" +
            (if (recognitionEnabled) "识别开关：已开启（可在游戏悬浮窗暂停）" else "识别开关：已暂停（进入游戏后在悬浮窗开启）") +
            "\\n$screenshotDetail"
        statusText.setTextColor(if (recognitionEnabled) Color.rgb(116, 215, 166) else muted)
    }

    private fun updateOverlay() {
        startService(Intent(this, CaptureService::class.java).setAction("com.chesscoach.UPDATE_OVERLAY"))
    }

    private fun shareGameProbeReport() {
        try {
            val report = GameUiTreeDiagnostics.buildReport(this)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_SUBJECT, "金铲铲游戏数据读取诊断报告")
                putExtra(Intent.EXTRA_TEXT, report)
            }
            startActivity(Intent.createChooser(send, "分享诊断报告"))
        } catch (e: Exception) {
            Toast.makeText(this, "生成报告失败：" + e.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun copySafeDiagnostics() {
        try {
            val journal = AgentDiagnosticJournal(filesDir)
            if (!journal.hasEvents()) {
                Toast.makeText(this, "暂时没有脱敏诊断事件，请先启动教练并开启识别", Toast.LENGTH_LONG).show()
                return
            }
            val report = journal.exportJsonLines()
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("金铲铲教练脱敏诊断报告", report))
            Toast.makeText(this, "脱敏诊断报告已复制，可返回聊天粘贴发送", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "复制脱敏报告失败：" + e.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun copyDiagnostics() {
        val logFile = File(filesDir, "coach.log")
        if (!logFile.exists()) {
            Toast.makeText(this, "暂时没有诊断日志，请先启动教练", Toast.LENGTH_LONG).show()
            return
        }
        try {
            val report = logFile.readText().takeLast(24000)
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("金铲铲教练诊断报告", report))
            Toast.makeText(this, "诊断报告已复制，可返回聊天粘贴发送", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "复制失败：" + e.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }

    private fun sectionParams() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(14) }

    private fun itemParams() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(6) }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == folderRequest && resultCode == RESULT_OK && data?.data != null) {
            val uri = data.data!!
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                prefs.edit().putString("game_resource_tree_uri", uri.toString()).apply()
                Toast.makeText(this, "已授权所选文件夹；仅能访问系统允许的内容", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(this, "文件夹授权未能保存：" + e.message, Toast.LENGTH_LONG).show()
            }
        }
        if (requestCode == captureRequest && resultCode == RESULT_OK && data != null) {
            startForegroundService(Intent(this, CaptureService::class.java)
                .putExtra("resultCode", resultCode)
                .putExtra("data", data))
            Toast.makeText(this, "屏幕采集已启动，请返回游戏", Toast.LENGTH_SHORT).show()
        }
    }
}
