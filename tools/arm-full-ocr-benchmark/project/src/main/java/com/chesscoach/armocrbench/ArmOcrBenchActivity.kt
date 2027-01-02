package com.chesscoach.armocrbench

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.*
import com.paddle.ocr.engine.ArmFullOcrBenchmark
import java.util.concurrent.atomic.AtomicBoolean

/** An explicit, local image picker and foreground anonymous benchmark. */
class ArmOcrBenchActivity : Activity() {
    companion object { private val busy=AtomicBoolean(false) }
    private val stop=AtomicBoolean(false)
    private lateinit var start:Button
    private lateinit var cancel:Button
    private lateinit var report:TextView
    @Volatile private var last="尚未运行"

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val column=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(32,48,32,24) }
        column.addView(TextView(this).apply {
            text="独立全屏 OCR 性能诊断\n请选择一张清晰的20:9横屏截图（1280×576或更高）。只在本机读取选择的图片，不采集游戏、不联网、不保存或报告文字及截图。测试期间保持前台。"
            textSize=18f
        })
        start=Button(this).apply {
            text="选择本地图片并开始"
            setOnClickListener {
                if(!busy.get()) startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE);type="image/*"
                    putExtra(Intent.EXTRA_LOCAL_ONLY,true)
                },101)
            }
        }
        cancel=Button(this).apply {
            text="停止（当前计算结束后）";setOnClickListener { stop.set(true) }
        }
        report=TextView(this).apply { setTextIsSelectable(true) }
        column.addView(start);column.addView(cancel);column.addView(report)
        column.addView(Button(this).apply {
            text="复制匿名结果"
            setOnClickListener {
                if(!busy.get() && last.startsWith("ARM_FULL_OCR_BENCH_V1"))
                    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("OCR 性能报告",last))
            }
        })
        setContentView(ScrollView(this).apply { addView(column) })
    }

    @Deprecated("Explicit Activity result used for a local document selection")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode!=101 || resultCode!=RESULT_OK) return
        val uri=data?.data ?:return
        if(!busy.compareAndSet(false,true))return
        val ctx=applicationContext
        stop.set(false)
        last="正在本地测试，请保持前台。"
        Thread {
            try {
                val image=ArmFullOcrBenchmark.bitmap(ctx,uri) { !stop.get() }
                try {
                    val measured=ArmFullOcrBenchmark.run(ctx,image) { !stop.get() }
                    last=measured.lines.joinToString("\n")
                } finally { image.recycle() }
            } catch (_:Throwable) {
                last=if(stop.get()) "已停止，未生成完整报告。" else "测量未完成：图片格式、模型加载或识别校验失败。"
            } finally { busy.set(false) }
        }.start()
        refresh.run()
    }

    private val refresh=object:Runnable {
        override fun run() {
            val running=busy.get()
            start.isEnabled=!running
            cancel.isEnabled=running
            report.text=last
            if(running) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                report.postDelayed(this,400)
            } else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    override fun onStart() { super.onStart();report.removeCallbacks(refresh);refresh.run() }
    override fun onStop() {
        stop.set(true);report.removeCallbacks(refresh);window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onStop()
    }
}
