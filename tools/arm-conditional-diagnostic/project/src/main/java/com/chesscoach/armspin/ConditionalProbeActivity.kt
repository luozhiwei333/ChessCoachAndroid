package com.chesscoach.armspin

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.view.WindowManager
import android.widget.*
import java.util.concurrent.atomic.AtomicBoolean

class ConditionalProbeActivity : Activity() {
    companion object { private val busy = AtomicBoolean() }
    private val stop = AtomicBoolean()
    private lateinit var startButton: Button
    private lateinit var stopButton: Button
    private lateinit var report: TextView
    private val storage by lazy { getSharedPreferences("conditional", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36,48,36,24)
        }
        report = TextView(this).apply { setTextIsSelectable(true) }
        column.addView(TextView(this).apply {
            text = "检测数值离线对照\n只使用合成数据，对照原图、拆分图与独立候选。不会读取游戏或屏幕，请保持前台。"
            textSize = 18f
        })
        startButton = Button(this).apply {
            text = "开始测试"
            setOnClickListener { launchTest() }
        }
        stopButton = Button(this).apply {
            text = "停止（当前计算结束后）"
            setOnClickListener { stop.set(true) }
        }
        column.addView(startButton)
        column.addView(stopButton)
        column.addView(report)
        column.addView(Button(this).apply {
            text = "复制匿名报告"
            setOnClickListener {
                getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                    ClipData.newPlainText("OCR 条件诊断", report.text))
            }
        })
        setContentView(ScrollView(this).apply { addView(column) })
    }

    private val refresh = object : Runnable {
        override fun run() {
            val running = busy.get()
            startButton.isEnabled = !running
            stopButton.isEnabled = running
            if (running) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val last = storage.getString("report", "尚未运行").orEmpty()
            report.text = if (!running && last.startsWith("RUNNING")) "INTERRUPTED $last" else last
            if (running) report.postDelayed(this, 500)
        }
    }

    override fun onStart() { super.onStart(); refresh.run() }
    override fun onStop() {
        stop.set(true)
        report.removeCallbacks(refresh)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onStop()
    }

    private fun launchTest() {
        if (!busy.compareAndSet(false, true)) return
        stop.set(false)
        val ctx = applicationContext
        val prefs = storage
        val flag = stop
        Thread {
            fun save(s: String) { check(prefs.edit().putString("report", s).commit()) }
            try {
                ConditionalRun.run(ctx, { !flag.get() }, ::save)
            } catch (_: Exception) {
                prefs.edit().putString("report","INTERRUPTED storage").apply()
            } finally { busy.set(false) }
        }.start()
        report.text = "准备中"
        report.removeCallbacks(refresh)
        refresh.run()
    }
}
