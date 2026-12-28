package com.chesscoach

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {
    private val captureRequest = 1001
    private var assistantVisible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 48, 32, 32)
        }
        layout.addView(TextView(this).apply {
            text = "金铲铲 AI 棋手 · 第十版\n\n协作方式：AI负责分析与制定每回合完整运营计划，你负责实际操作。\n\n每回合目标：\n1. 商店：明确买谁、买几张、哪些不买\n2. 棋子：上场、留备战席、出售\n3. 经济：是否升级、升几级、是否D牌及金币上限\n4. 装备：合成顺序、装备分配、散件处理\n5. 阵容：目标阵容、转型条件、追三星计划\n6. 站位：具体调整与针对目标\n\n侦察原则：默认专注自己的棋盘；只有确实影响决策时，才请你查看指定对手。\n\n当前版本说明：本版先修正非对局画面误触发建议，并完善诊断。商店、棋盘、装备和强化符文的完整识别及真正的逐回合策略尚未完成；数据不足时不会假装给出精确指令。"
            textSize = 16f
        })
        layout.addView(Button(this).apply {
            text = "开启悬浮窗权限"
            setOnClickListener { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        })
        layout.addView(Button(this).apply {
            text = "申请屏幕共享并启动第十版"
            setOnClickListener {
                val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                startActivityForResult(manager.createScreenCaptureIntent(), captureRequest)
            }
        })
        var recognitionEnabled = getSharedPreferences("coach_settings", MODE_PRIVATE)
            .getBoolean("recognition_enabled", false)
        layout.addView(Button(this).apply {
            text = if (recognitionEnabled) "暂停对局识别" else "开始对局识别"
            setOnClickListener {
                recognitionEnabled = !recognitionEnabled
                getSharedPreferences("coach_settings", MODE_PRIVATE).edit()
                    .putBoolean("recognition_enabled", recognitionEnabled).apply()
                startService(Intent(this@MainActivity, CaptureService::class.java)
                    .setAction("com.chesscoach.TOGGLE_RECOGNITION")
                    .putExtra("enabled", recognitionEnabled))
                text = if (recognitionEnabled) "暂停对局识别" else "开始对局识别"
            }
        })
        layout.addView(Button(this).apply {
            text = "显示 / 隐藏游戏助手"
            setOnClickListener {
                assistantVisible = !assistantVisible
                startService(Intent(this@MainActivity, CaptureService::class.java)
                    .setAction("com.chesscoach.TOGGLE_OVERLAY")
                    .putExtra("visible", assistantVisible))
                this.text = if (assistantVisible) "隐藏游戏助手" else "显示游戏助手"
            }
        })
        layout.addView(TextView(this).apply {
            text = "悬浮助手透明度"
            textSize = 14f
        })
        layout.addView(SeekBar(this).apply {
            max = 100
            progress = 86
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    getSharedPreferences("coach_settings", MODE_PRIVATE).edit()
                        .putInt("overlay_alpha", progress.coerceIn(20, 100)).apply()
                    startService(Intent(this@MainActivity, CaptureService::class.java)
                        .setAction("com.chesscoach.UPDATE_OVERLAY"))
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        })
        layout.addView(Button(this).apply {
            text = if (getSharedPreferences("coach_settings", MODE_PRIVATE)
                    .getBoolean("overlay_locked", false)) "悬浮框位置：已锁定" else "悬浮框位置：可拖动"
            setOnClickListener {
                val prefs = getSharedPreferences("coach_settings", MODE_PRIVATE)
                val locked = !prefs.getBoolean("overlay_locked", false)
                prefs.edit().putBoolean("overlay_locked", locked).apply()
                text = if (locked) "悬浮框位置：已锁定" else "悬浮框位置：可拖动"
            }
        })
        layout.addView(TextView(this).apply {
            text = "悬浮助手字体大小"
            textSize = 14f
        })
        layout.addView(SeekBar(this).apply {
            max = 12
            progress = (getSharedPreferences("coach_settings", MODE_PRIVATE)
                .getInt("overlay_size", 13) - 10).coerceIn(0, 12)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    getSharedPreferences("coach_settings", MODE_PRIVATE).edit()
                        .putInt("overlay_size", progress + 10).apply()
                    startService(Intent(this@MainActivity, CaptureService::class.java)
                        .setAction("com.chesscoach.UPDATE_OVERLAY"))
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        })
        layout.addView(Button(this).apply {
            text = "复制诊断报告"
            setOnClickListener {
                val logFile = File(filesDir, "coach.log")
                if (!logFile.exists()) {
                    Toast.makeText(this@MainActivity, "暂时没有诊断日志，请先启动教练", Toast.LENGTH_LONG).show()
                } else try {
                    val report = logFile.readText().takeLast(24000)
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("金铲铲教练诊断报告", report))
                    Toast.makeText(this@MainActivity, "诊断报告已复制，可返回聊天粘贴发送", Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "复制失败：${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        })
        layout.addView(Button(this).apply {
            text = "清空旧诊断日志"
            setOnClickListener {
                try {
                    File(filesDir, "coach.log").writeText("")
                    Toast.makeText(this@MainActivity, "旧日志已清空", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "清空失败：${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        })
        setContentView(layout)
    }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == captureRequest && resultCode == RESULT_OK && data != null) {
            startForegroundService(Intent(this, CaptureService::class.java)
                .putExtra("resultCode", resultCode)
                .putExtra("data", data))
            Toast.makeText(this, "第十版教练已启动，请返回游戏", Toast.LENGTH_SHORT).show()
        }
    }
}