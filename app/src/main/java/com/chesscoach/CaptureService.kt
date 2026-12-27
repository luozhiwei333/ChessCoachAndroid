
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

    override fun onCreate() {
        super.onCreate()

        val manager = getSystemService(NotificationManager::class.java)

        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    "capture",
                    "屏幕采集",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }

        val notification = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, "capture")
        } else {
            Notification.Builder(this)
        }

        val builtNotification = notification
            .setContentTitle("金铲铲 AI 教练")
            .setContentText("正在准备屏幕采集")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .build()

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                1,
                builtNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(1, builtNotification)
        }

        captureThread = HandlerThread("ChessCoachCapture").apply {
            start()
        }
        captureHandler = Handler(captureThread!!.looper)
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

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
            showOverlay("屏幕授权无效，请重新授权")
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
                        projection = null
                        releaseCapture(false)
                        showOverlay("屏幕共享已停止，请重新授权")
                    }
                },
                captureHandler
            )

            val metrics = resources.displayMetrics
            val width = metrics.widthPixels
            val height = metrics.heightPixels
            val density = metrics.densityDpi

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
                    } catch (_: Exception) {
                        null
                    }

                    if (image != null) {
                        frameCount++

                        val now = SystemClock.elapsedRealtime()

                        if (
                            now - lastOcrTime >= 2000 &&
                            ocrBusy.compareAndSet(false, true)
                        ) {
                            lastOcrTime = now
                            processImage(image)
                        } else {
                            image.close()
                        }

                        if (frameCount == 1) {
                            showOverlay(
                                "教练运行中\n屏幕采集正常\n正在识别画面…"
                            )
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

            showOverlay("教练运行中\n低内存识别已启动…")

        } catch (e: Exception) {
            releaseCapture(true)
            showOverlay(
                "采集启动失败：${e.message ?: "未知错误"}"
            )
        }

        return START_NOT_STICKY
    }

    private fun processImage(image: Image) {
        var bitmap: Bitmap? = null

        try {
            bitmap = imageToSmallBitmap(image)
        } catch (e: Exception) {
            showOverlay("画面转换失败：${e.message ?: "未知错误"}")
        } finally {
            image.close()
        }

        val sourceBitmap = bitmap

        if (sourceBitmap == null) {
            ocrBusy.set(false)
            return
        }

        try {
            val inputImage = InputImage.fromBitmap(
                sourceBitmap,
                0
            )

            recognizer.process(inputImage)
                .addOnSuccessListener { result ->
                    val recognizedText = result.text
                        .lines()
                        .filter {
                            it.isNotBlank() &&
                            !it.contains("教练运行中") &&
                            !it.contains("屏幕采集正常")
                        }
                        .take(12)
                        .joinToString("\n")

                    val displayText = if (recognizedText.isBlank()) {
                        "暂未识别到文字"
                    } else {
                        recognizedText.take(260)
                    }

                    showOverlay(
                        "画面文字识别\n$displayText\n\n已读取：$frameCount 帧"
                    )
                }
                .addOnFailureListener { error ->
                    showOverlay(
                        "文字识别失败：${error.message ?: "未知错误"}"
                    )
                }
                .addOnCompleteListener {
                    try {
                        sourceBitmap.recycle()
                    } catch (_: Exception) {
                    }
                    ocrBusy.set(false)
                }

        } catch (e: Exception) {
            try {
                sourceBitmap.recycle()
            } catch (_: Exception) {
            }
            ocrBusy.set(false)
            showOverlay("识别启动失败：${e.message ?: "未知错误"}")
        }
    }

    private fun imageToSmallBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val basePosition = buffer.position()
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride

        val width = image.width
        val height = image.height

        val outputWidth = minOf(width, 720)
        val scale = width.toFloat() / outputWidth.toFloat()
        val outputHeight = max(
            1,
            ceil(height / scale).toInt()
        )

        val pixels = IntArray(outputWidth * outputHeight)

        for (y in 0 until outputHeight) {
            val sourceY = minOf(
                height - 1,
                (y * scale).toInt()
            )

            for (x in 0 until outputWidth) {
                val sourceX = minOf(
                    width - 1,
                    (x * scale).toInt()
                )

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
            if (!Settings.canDrawOverlays(this)) return@post

            windowManager = getSystemService(
                WINDOW_SERVICE
            ) as WindowManager

            if (overlay == null) {
                overlay = TextView(this).apply {
                    textSize = 13f
                    setTextColor(android.graphics.Color.WHITE)
                    setBackgroundColor(0xDD222222.toInt())
                    setPadding(16, 12, 16, 12)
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

                try {
                    windowManager?.addView(overlay, params)
                } catch (_: Exception) {
                    overlay = null
                    return@post
                }
            }

            overlay?.text = message
        }
    }

    private fun releaseCapture(stopProjection: Boolean) {
        virtualDisplay?.release()
        virtualDisplay = null

        imageReader?.setOnImageAvailableListener(null, null)
        imageReader?.close()
        imageReader = null

        val oldProjection = projection
        projection = null

        if (stopProjection) {
            try {
                oldProjection?.stop()
            } catch (_: Exception) {
            }
        }
    }

    override fun onDestroy() {
        releaseCapture(true)

        try {
            recognizer.close()
        } catch (_: Exception) {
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
