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
import android.widget.TextView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {
    private val captureRequest = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 48, 32, 32)
        }

        layout.addView(TextView(this).apply {
            text = "金铲铲 AI 教练（第八版诊断测试）\\n\\n当前已接入本地屏幕采集和 OCR。识别策略仍在适配游戏 HUD，暂不保证运营建议准确。\\n\\n遇到识别异常时，可点击下方按钮复制本机诊断报告。报告可能包含游戏画面中的文字，请检查后再发送。"
            textSize = 16f
        })

        layout.addView(Button(this).apply {
            text = "开启悬浮窗权限"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        })

        layout.addView(Button(this).apply {
            text = "申请屏幕共享并启动教练"
            setOnClickListener {
                val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                startActivityForResult(manager.createScreenCaptureIntent(), captureRequest)
            }
        })

        layout.addView(Button(this).apply {
            text = "复制诊断报告"
            setOnClickListener {
                val logFile = File(filesDir, "coach.log")
                if (!logFile.exists()) {
                    Toast.makeText(this@MainActivity, "暂时没有诊断日志，请先启动教练", Toast.LENGTH_LONG).show()
                } else {
                    try {
                        val report = logFile.readText().takeLast(24000)
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("金铲铲教练诊断报告", report))
                        Toast.makeText(this@MainActivity, "诊断报告已复制，可返回聊天粘贴发送", Toast.LENGTH_LONG).show()
                    } catch (e: Exception) {
                        Toast.makeText(this@MainActivity, "复制失败：${e.message}", Toast.LENGTH_LONG).show()
                    }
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
            startForegroundService(
                Intent(this, CaptureService::class.java)
                    .putExtra("resultCode", resultCode)
                    .putExtra("data", data)
            )
            Toast.makeText(this, "教练已启动，请返回游戏", Toast.LENGTH_SHORT).show()
        }
    }
}
