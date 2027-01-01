package com.chesscoach.ocrdiagnostic

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manual, isolated diagnostic UI. Synthetic inputs only. No game, screen capture,
 * file picker, network, device/accounts IDs, gestures, or production integrations.
 */
class ProbeActivity : Activity() {
    companion object {
        // Prevent concurrent probe runs even across Activity recreation.
        private val running = AtomicBoolean(false)

    }

    private lateinit var reportView: TextView
    private lateinit var runButton: Button
    private lateinit var copyButton: Button
    private var resultText: String? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val dp = (16 * resources.displayMetrics.density).toInt()
            setPadding(dp, dp, dp, dp)
        }
        layout.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
            val dp = (16 * resources.displayMetrics.density).toInt()
            v.setPadding(dp + bars.left, dp + bars.top, dp + bars.right, dp + bars.bottom)
            insets
        }
        layout.addView(TextView(this).apply {
            text = "OCR 独立离线诊断\n仅测试合成数据，不读取游戏或屏幕，不需要任何权限。"
            textSize = 20f
        })
        runButton = Button(this).apply {
            text = "开始诊断"
            setOnClickListener { runProbe() }
        }
        layout.addView(runButton)
        copyButton = Button(this).apply {
            text = "复制匿名报告"
            isEnabled = false
            setOnClickListener {
                resultText?.let {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("OCR offline diagnostic", it))
                }
            }
        }
        layout.addView(copyButton)
        reportView = TextView(this).apply {
            text = "尚未运行。仅在设备上实际运行完成后才可认定通过。"
            setTextIsSelectable(true)
            textSize = 14f
        }
        layout.addView(ScrollView(this).apply { addView(reportView) },
            LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(layout)
    }

    private fun runProbe() {
        if (!running.compareAndSet(false, true)) {
            reportView.text = "已有离线诊断正在执行，请稍候。"
            return
        }
        runButton.isEnabled = false
        copyButton.isEnabled = false
        resultText = null
        reportView.text = "正在进行离线诊断，请保持此界面。"
        // Hold no Activity-global data except the anonymous result. Never log or
        // display exception messages, paths, raw recognizer outputs, identifiers.
        Thread({
            val report = try {
                ProbeRunner.run(this, "arm64-v8a")
            } catch (error: Throwable) {
                "RESULT=FAIL stage=runner error=${error.javaClass.simpleName}"
            } finally {
                running.set(false)
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    resultText = report
                    reportView.text = report
                    runButton.isEnabled = true
                    copyButton.isEnabled = true
                }
            }
        }, "compact-ocr-offline-probe").start()
    }
}
