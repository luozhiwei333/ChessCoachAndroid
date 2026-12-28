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
import java.io.File

class MainActivity : Activity() {
    private val captureRequest = 1001
    private var assistantVisible = false
    private var recognitionEnabled = false
    private lateinit var recognitionButton: Button
    private lateinit var overlayButton: Button
    private lateinit var lockButton: Button
    private lateinit var statusText: TextView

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
        assistantVisible = prefs.getBoolean("overlay_visible", false)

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
            text = "CHESS COACH  /  11"
            textSize = 11f
            letterSpacing = 0.12f
            setTextColor(accent)
            typeface = Typeface.DEFAULT_BOLD
        })
        hero.addView(TextView(this).apply {
            text = "金铲铲 AI 教练"
            textSize = 27f
            setTextColor(ink)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(5))
        })
        hero.addView(TextView(this).apply {
            text = "实时读局 · 运营决策 · 对局复盘"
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
        val captureButton = actionButton("授权屏幕采集并启动教练", true)
        captureButton.setOnClickListener {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            startActivityForResult(manager.createScreenCaptureIntent(), captureRequest)
        }
        workflow.addView(captureButton, itemParams())
        recognitionButton = actionButton(if (recognitionEnabled) "暂停对局识别" else "开始对局识别", !recognitionEnabled)
        recognitionButton.setOnClickListener {
            recognitionEnabled = !recognitionEnabled
            prefs.edit().putBoolean("recognition_enabled", recognitionEnabled).apply()
            startService(Intent(this, CaptureService::class.java)
                .setAction("com.chesscoach.TOGGLE_RECOGNITION")
                .putExtra("enabled", recognitionEnabled))
            refreshControlLabels()
        }
        workflow.addView(recognitionButton, itemParams())
        overlayButton = actionButton("显示游戏内助手", false)
        overlayButton.setOnClickListener {
            assistantVisible = !assistantVisible
            prefs.edit().putBoolean("overlay_visible", assistantVisible).apply()
            startService(Intent(this, CaptureService::class.java)
                .setAction("com.chesscoach.TOGGLE_OVERLAY")
                .putExtra("visible", assistantVisible))
            refreshControlLabels()
        }
        workflow.addView(overlayButton, itemParams())
        root.addView(workflow, sectionParams())

        val appearance = card()
        addHeading(appearance, "悬浮助手外观", "调节遮挡程度与文字大小，按游戏画面自行调整。")
        addSlider(appearance, "透明度", 80, prefs.getInt("overlay_alpha", 86) - 20, 20) { value ->
            prefs.edit().putInt("overlay_alpha", value).apply()
            updateOverlay()
        }
        addSlider(appearance, "字体大小", 12, prefs.getInt("overlay_size", 13) - 10, 0) { value ->
            prefs.edit().putInt("overlay_size", value + 10).apply()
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
        addHeading(strategy, "教练工作原则", "只读屏幕，不代替你点击游戏。")
        addBullet(strategy, "每回合给出明确买牌、留牌、卖牌与上场建议。")
        addBullet(strategy, "结合金币、血量、等级、经验判断升级与 D 牌时机。")
        addBullet(strategy, "规划装备合成、分配、阵容转型与具体站位。")
        addBullet(strategy, "默认只分析自己的棋盘；必要时才请你侦察指定对手。")
        addBullet(strategy, "数据不足或置信度不够时，明确说明缺失信息，不编造指令。")
        root.addView(strategy, sectionParams())

        val diagnostics = card()
        addHeading(diagnostics, "诊断与反馈", "遇到识别异常时，可复制本机日志发回给我分析。")
        val copyButton = actionButton("复制诊断报告", false)
        copyButton.setOnClickListener { copyDiagnostics() }
        diagnostics.addView(copyButton, itemParams())
        val clearButton = actionButton("清空旧诊断日志", false)
        clearButton.setOnClickListener {
            try {
                File(filesDir, "coach.log").writeText("")
                Toast.makeText(this, "旧日志已清空", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "清空失败：" + e.message, Toast.LENGTH_LONG).show()
            }
        }
        diagnostics.addView(clearButton, itemParams())
        root.addView(diagnostics, sectionParams())

        root.addView(TextView(this).apply {
            text = "第十一版持续开发中 · 当前构建不代表全部识别与决策功能已完成"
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
        background = rounded(panel, 18)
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
        minHeight = dp(48)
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

    private fun refreshControlLabels() {
        if (!::recognitionButton.isInitialized) return
        recognitionButton.text = if (recognitionEnabled) "暂停对局识别" else "开始对局识别"
        recognitionButton.background = rounded(
            if (recognitionEnabled) Color.rgb(43, 55, 73) else Color.rgb(48, 112, 205), 12
        )
        overlayButton.text = if (assistantVisible) "隐藏游戏内助手" else "显示游戏内助手"
        lockButton.text = if (prefs.getBoolean("overlay_locked", false)) {
            "位置已锁定 · 点击解锁"
        } else {
            "位置可拖动 · 点击锁定"
        }
        statusText.text = if (recognitionEnabled) "识别开关：已开启" else "识别开关：已暂停"
        statusText.setTextColor(if (recognitionEnabled) Color.rgb(116, 215, 166) else muted)
    }

    private fun updateOverlay() {
        startService(Intent(this, CaptureService::class.java).setAction("com.chesscoach.UPDATE_OVERLAY"))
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
        if (requestCode == captureRequest && resultCode == RESULT_OK && data != null) {
            startForegroundService(Intent(this, CaptureService::class.java)
                .putExtra("resultCode", resultCode)
                .putExtra("data", data))
            Toast.makeText(this, "屏幕采集已启动，请返回游戏", Toast.LENGTH_SHORT).show()
        }
    }
}
