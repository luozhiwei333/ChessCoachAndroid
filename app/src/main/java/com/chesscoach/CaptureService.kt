package com.chesscoach

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

class CaptureService : Service() {

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var overlay: TextView? = null
    private var windowManager: WindowManager? = null

    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private val mainHandler = Handler(android.os.Looper.getMainLooper())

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
            val manager = getSystemService(
                MEDIA_PROJECTION_SERVICE
            ) as MediaProjectionManager

            projection = manager.getMediaProjection(resultCode, data)

            projection?.registerCallback(
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        showOverlay("屏幕共享已停止")
                        releaseCapture()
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
                    val image = reader.acquireLatestImage()
                    if (image != null) {
                        frameCount++
                        image.close()

                        if (frameCount == 1 || frameCount % 60 == 0) {
                            showOverlay(
                                "教练运行中\n屏幕采集正常\n已读取画面：$frameCount 帧"
                            )
                        }
                    }
                },
                captureHandler
            )

            virtualDisplay = projection?.createVirtualDisplay(
                "ChessCoachScreen",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader?.surface,
                null,
                captureHandler
            )

            showOverlay("教练运行中\n正在读取游戏画面…")

        } catch (e: Exception) {
            showOverlay(
                "采集启动失败：${e.message ?: "未知错误"}"
            )
        }

        return START_NOT_STICKY
    }

    private fun showOverlay(message: String) {
        mainHandler.post {
            if (!Settings.canDrawOverlays(this)) return@post

            windowManager = getSystemService(
                WINDOW_SERVICE
            ) as WindowManager

            if (overlay == null) {
                overlay = TextView(this).apply {
                    textSize = 14f
                    setTextColor(android.graphics.Color.WHITE)
                    setBackgroundColor(0xDD222222.toInt())
                    setPadding(20, 14, 20, 14)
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

    private fun releaseCapture() {
        virtualDisplay?.release()
        virtualDisplay = null

        imageReader?.setOnImageAvailableListener(null, null)
        imageReader?.close()
        imageReader = null

        projection = null
    }

    override fun onDestroy() {
        releaseCapture()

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
