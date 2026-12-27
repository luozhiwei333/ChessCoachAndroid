
package com.chesscoach

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil
import kotlin.math.max

class CaptureService : Service() {

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var overlay: TextView? = null
    private var windowManager: WindowManager? = null

    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private val mainHandler = Handler(android.os.Looper.getMainLooper())

    private val recognizer by lazy {
        TextRecognition.getClient(
            ChineseTextRecognizerOptions.Builder().build()
        )
    }

    private val ocrBusy = AtomicBoolean(false)
    private var lastOcrTime = 0L
    private var frameCount = 0
    private var recognizerCreated = false

    private val notificationManager by lazy {
        getSystemService(NotificationManager::class.java)
    }

    override fun onCreate() {
        super.onCreate()
        log("服务创建")

        if (Build.VERSION.SDK_INT >= 26) {
            notificationManager.createNotificationChannel(
                NotificationChannel(
                    "capture",
                    "屏幕采集",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }

        val notification = buildNotification("正在准备屏幕采集")

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                1,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(1, notification)
        }

        captureThread = HandlerThread("ChessCoachCapture").apply {
            start()
        }
        captureHandler = Handler(captureThread!!.looper)
    }

    private fun buildNotification(message: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, "capture")
        } else {
            Notification.Builder(this)
        }

        return builder
            .setContentTitle("金铲铲 AI 教练")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(message: String) {
        try {
            notificationManager.notify(1, buildNotification(message))
        } catch (e: Exception) {
            log("通知更新失败：${e.message}")
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        log("收到启动请求")

        val resultCode = intent?.getIntExtra(
            "resultCode",
            Activity.RESULT_CANCELED
        ) ?: Activity.RESULT_CANCELED

        @Suppress("DEPRECATION")
        val data = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra("data", Intent::class.java)
        } else {
            intent?.getParcelableExtra("data")
        }

        if (resultCode != Activity.RESULT_OK || data == null) {
            log("屏幕授权无效")
            showOverlay("屏幕授权无效，请重新授权")
            updateNotification("屏幕授权无效")
            return START_NOT_STICKY
        }

        try {
            releaseCapture(true)

            val manager = getSystemService(
                MEDIA_PROJECTION_SERVICE
            ) as MediaProjectionManager

            val newProjection = manager.getMediaProjection(
                resultCode,
                data
            )
            projection = newProjection

            newProjection.registerCallback(
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        log("系统停止了屏幕共享")
                        projection = null
                        releaseCapture(false)
                        showOverlay("屏幕共享已停止，请重新授权")
                        updateNotification("屏幕共享已停止")
                    }
                },
                captureHandler
            )

            val metrics = resources.displayMetrics
            val originalWidth = metrics.widthPixels
            val originalHeight = metrics.heightPixels
            val density = metrics.densityDpi

            // 直接以较低分辨率采集，避免先生成全尺寸画面
            val scale = minOf(
                1f,
                640f / max(originalWidth, originalHeight).toFloat()
            )
            val width = max(1, (originalWidth * scale).toInt())
            val height = max(1, (originalHeight * scale).toInt())

            log("采集分辨率：${width}x${height}")

            imageReader = ImageReader.newInstance(
                width,
                height,
                PixelFormat.RGBA_8888,
                2
            )

            imageReader?.setOnImageAvailableListener(
                { reader ->
                    val image = try {
                        reader.acquireLatestImage()
                    } catch (e: Exception) {
                        log("读取画面失败：${e.message}")
                        null
                    }

                    if (image != null) {
                        frameCount++
                        val now = SystemClock.elapsedRealtime()

                        // 每5秒最多识别一次，降低CPU负荷
                        if (
                            now - lastOcrTime >= 5000 &&
                            ocrBusy.compareAndSet(false, true)
                        ) {
                            lastOcrTime = now
                            processImage(image)
                        } else {
                            image.close()
                        }

                        if (frameCount == 1) {
                            showOverlay("教练运行中\n屏幕采集正常\n正在检测画面…")
                            updateNotification("屏幕采集运行中")
                        }
                    }
                },
                captureHandler
            )

            virtualDisplay = newProjection.createVirtualDisplay(
                "ChessCoachScreen",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader?.surface,
                null,
                captureHandler
            )

            showOverlay("教练运行中\n屏幕采集已启动")
            updateNotification("屏幕采集运行中")
            log("屏幕采集启动成功")

        } catch (e: Exception) {
            log("启动异常：${e.stackTraceToString()}")
            releaseCapture(true)
            showOverlay("启动失败，请重新授权")
            updateNotification("采集启动失败")
        }

        return START_NOT_STICKY
    }

    private fun processImage(image: Image) {
        var bitmap: Bitmap? = null

        try {
            bitmap = imageToSmallBitmap(image)
        } catch (e: Exception) {
            log("图片转换失败：${e.message}")
        } finally {
            image.close()
        }

        val sourceBitmap = bitmap

        if (sourceBitmap == null) {
            ocrBusy.set(false)
            return
        }

        try {
            recognizerCreated = true

            val inputImage = InputImage.fromBitmap(
                sourceBitmap,
                0
            )

            recognizer.process(inputImage)
                .addOnSuccessListener { visionText ->
                    // 只将 OCR 结果用于本地结构化状态提取，不向用户展示原始识别文本
                    val state = parseGameState(visionText.text)
                    log("OCR完成 frame=$frameCount stage=${state.stage ?: "-"} gold=${state.gold ?: -1} hp=${state.hp ?: -1} level=${state.level ?: -1}")
                    // 诊断信息仅保存在本机日志，记录 OCR 行文本及坐标，供适配游戏 HUD 使用
                    visionText.textBlocks.flatMap { it.lines }.take(80).forEach { line ->
                        val b = line.boundingBox
                        val pos = if (b == null) "?" else "${b.left},${b.top},${b.right},${b.bottom}"
                        log("OCR_LINE [$pos] ${line.text.take(120)}")
                    }
                    val advice = buildBasicAdvice(state)
                    showOverlay(advice)
                }
                .addOnFailureListener { error ->
                    log("识别失败：${error.message}")
                    showOverlay("教练运行中\n画面识别暂不可用")
                }
                .addOnCompleteListener {
                    try {
                        sourceBitmap.recycle()
                    } catch (_: Exception) {
                    }
                    ocrBusy.set(false)
                }

        } catch (e: Exception) {
            log("识别启动异常：${e.message}")
            try {
                sourceBitmap.recycle()
            } catch (_: Exception) {
            }
            ocrBusy.set(false)
        }
    }

    private data class GameState(
        val stage: String? = null,
        val gold: Int? = null,
        val hp: Int? = null,
        val level: Int? = null,
        val rawText: String = ""
    )

    // OCR文本布局会随版本和分辨率变化，因此只采信带明确标签的数字。
    private fun parseGameState(text: String): GameState {
        fun number(patterns: List<String>): Int? {
            for (pattern in patterns) {
                val match = Regex(pattern, RegexOption.IGNORE_CASE).find(text) ?: continue
                val value = match.groupValues.lastOrNull()?.toIntOrNull()
                if (value != null && value in 0..200) return value
            }
            return null
        }
        val stage = Regex("(?:阶段)?\\s*([1-6]\\s*[-－]\\s*[1-7])").find(text)
            ?.groupValues?.get(1)?.replace(" ", "")?.replace('－', '-')
        val gold = number(listOf("(?:金币|金钱)\\s*[:：]?\\s*(\\d{1,3})", "(\\d{1,3})\\s*(?:金币|金钱)"))
        val hp = number(listOf("(?:生命值|血量|小小英雄)\\s*[:：]?\\s*(\\d{1,3})", "(\\d{1,3})\\s*(?:生命值|血量)"))
        val level = number(listOf("(?:等级|人口)\\s*[:：]?\\s*(\\d{1,2})", "(\\d{1,2})\\s*级"))
            ?.takeIf { it in 1..11 }
        return GameState(stage, gold, hp, level, text)
    }

    private fun buildBasicAdvice(state: GameState): String {
        val detected = mutableListOf<String>()
        state.stage?.let { detected.add("阶段 $it") }
        state.gold?.let { detected.add("金币 ${it}") }
        state.hp?.let { detected.add("血量 ${it}") }
        state.level?.let { detected.add("等级 ${it}") }
        if (detected.isEmpty()) {
            return "金铲铲 AI 教练\n正在识别局势…\n暂未可靠读到关键数据，请勿按猜测操作"
        }

        val tips = mutableListOf<String>()
        val gold = state.gold
        val hp = state.hp
        val level = state.level
        if (gold != null) {
            when {
                gold >= 50 -> tips.add("经济已到50金币，优先保留利息，除非需要稳血")
                gold in 30..49 -> tips.add("尽量维持经济，避免无目的刷新商店")
                gold < 10 && hp != null && hp <= 35 -> tips.add("血量偏低且经济不足，先评估即时战力，避免盲目存钱")
            }
        }
        if (hp != null && hp <= 30) tips.add("血量危险：优先考虑提升当前战力，不要机械贪利息")
        if (level != null && level <= 5 && gold != null && gold >= 50) tips.add("前期经济较好：根据阵容质量决定是否继续存钱")
        if (tips.isEmpty()) tips.add("先保持阵容与经济平衡；当前识别信息不足以支持具体升人口或D牌指令")
        return "金铲铲 AI 教练\n${detected.joinToString("  |  ")}\n建议：${tips.first()}"
    }

    private fun imageToSmallBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val basePosition = buffer.position()
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val width = image.width
        val height = image.height

        val outputWidth = minOf(width, 640)
        val scale = width.toFloat() / outputWidth.toFloat()
        val outputHeight = max(
            1,
            ceil(height / scale).toInt()
        )

        val pixels = IntArray(outputWidth * outputHeight)

        for (y in 0 until outputHeight) {
            val sourceY = minOf(height - 1, (y * scale).toInt())

            for (x in 0 until outputWidth) {
                val sourceX = minOf(width - 1, (x * scale).toInt())

                val offset = basePosition +
                    sourceY * rowStride +
                    sourceX * pixelStride

                if (offset < 0 || offset + 3 >= buffer.limit()) {
                    continue
                }

                val red = buffer.get(offset).toInt() and 0xFF
                val green = buffer.get(offset + 1).toInt() and 0xFF
                val blue = buffer.get(offset + 2).toInt() and 0xFF
                val alpha = buffer.get(offset + 3).toInt() and 0xFF

                pixels[y * outputWidth + x] =
                    (alpha shl 24) or
                    (red shl 16) or
                    (green shl 8) or
                    blue
            }
        }

        val bitmap = Bitmap.createBitmap(
            outputWidth,
            outputHeight,
            Bitmap.Config.ARGB_8888
        )

        bitmap.setPixels(
            pixels,
            0,
            outputWidth,
            0,
            0,
            outputWidth,
            outputHeight
        )

        return bitmap
    }

    private fun showOverlay(message: String) {
        mainHandler.post {
            if (!Settings.canDrawOverlays(this)) {
                log("悬浮窗权限不可用")
                return@post
            }

            try {
                windowManager = getSystemService(
                    WINDOW_SERVICE
                ) as WindowManager

                // 如果悬浮窗已脱离窗口，重新创建
                if (overlay == null || overlay?.isAttachedToWindow != true) {
                    overlay?.let {
                        try {
                            windowManager?.removeView(it)
                        } catch (_: Exception) {
                        }
                    }

                    overlay = TextView(this).apply {
                        textSize = 13f
                        setTextColor(android.graphics.Color.WHITE)
                        setBackgroundColor(0xE6222733.toInt())
                        setPadding(18, 14, 18, 14)
                    }

                    val params = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        if (Build.VERSION.SDK_INT >= 26) {
                            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        } else {
                            @Suppress("DEPRECATION")
                            WindowManager.LayoutParams.TYPE_PHONE
                        },
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                        PixelFormat.TRANSLUCENT
                    )

                    params.gravity = Gravity.TOP or Gravity.END
                    params.x = 20
                    params.y = 180

                    windowManager?.addView(overlay, params)
                    log("悬浮窗已创建")
                }

                overlay?.text = message

            } catch (e: Exception) {
                log("悬浮窗更新失败：${e.message}")
                overlay = null
            }
        }
    }

    private fun log(message: String) {
        try {
            val time = SimpleDateFormat(
                "MM-dd HH:mm:ss",
                Locale.getDefault()
            ).format(Date())

            FileWriter(
                File(filesDir, "coach.log"),
                true
            ).use {
                it.append("$time  $message\n")
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseCapture(stopProjection: Boolean) {
        try {
            virtualDisplay?.release()
        } catch (_: Exception) {
        }
        virtualDisplay = null

        try {
            imageReader?.setOnImageAvailableListener(null, null)
            imageReader?.close()
        } catch (_: Exception) {
        }
        imageReader = null

        val oldProjection = projection
        projection = null

        if (stopProjection) {
            try {
                oldProjection?.stop()
            } catch (_: Exception) {
            }
        }

        log("采集资源已释放")
    }

    override fun onDestroy() {
        log("服务销毁")

        releaseCapture(true)

        if (recognizerCreated) {
            try {
                recognizer.close()
            } catch (_: Exception) {
            }
        }

        mainHandler.post {
            overlay?.let {
                try {
                    windowManager?.removeView(it)
                } catch (_: Exception) {
                }
            }
            overlay = null
        }

        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
