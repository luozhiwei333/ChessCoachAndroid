package com.chesscoach

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.chesscoach.automation.agent.NormalizedPoint
import java.util.UUID
import kotlin.math.min

/**
 * Full-screen calibration surface attached as an application overlay.
 * It leaves the game Activity underneath in the foreground and uses only
 * the fresh, game-foreground frame retained by LatestCapturePreview.
 */
class ShopCalibrationOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onDismissed: () -> Unit = {},
    private val onCalibrationSaved: () -> Unit = {}
) {
    private var root: FrameLayout? = null
    private var bitmap: Bitmap? = null
    private val points = mutableListOf<NormalizedPoint>()
    private var progress: TextView? = null
    private var closed = false

    fun show(): Boolean {
        if (root?.isAttachedToWindow == true) return true
        val sample = LatestCapturePreview.obtainCopy(5_000L) ?: run {
            Toast.makeText(context, "没有新鲜的游戏画面。请回到金铲铲对局、展开商店并开启识别后再试。", Toast.LENGTH_LONG).show()
            return false
        }
        val gameBuild = try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(ChessCoachAccessibilityService.TARGET_GAME_PACKAGE, 0).versionName.orEmpty()
        } catch (_: Exception) { "" }
        if (gameBuild.isBlank()) {
            sample.recycle()
            Toast.makeText(context, "无法读取金铲铲客户端版本，暂不能保存校准。", Toast.LENGTH_LONG).show()
            return false
        }
        bitmap = sample
        points.clear()
        closed = false

        val container = FrameLayout(context).apply { setBackgroundColor(Color.argb(238, 4, 9, 17)) }
        val canvas = CalibrationCanvas(context, sample).apply {
            onPoint = { point ->
                if (points.size < 5) {
                    points.add(point)
                    setPoints(points.toList())
                    progress?.text = "已选择 ${points.size} / 5"
                }
            }
        }
        container.addView(canvas, FrameLayout.LayoutParams(-1, -1))

        val top = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = panelBackground()
        }
        top.addView(TextView(context).apply {
            text = "商店位置校准 · 游戏内悬浮模式"
            textSize = 17f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        top.addView(TextView(context).apply {
            text = "依次点击五张商店卡牌各自的中间区域，从左到右。按平时购买棋子的点击位置即可，不必专门对齐英雄名称。"
            textSize = 12f
            setTextColor(Color.rgb(215, 225, 240))
            setPadding(0, dp(5), 0, 0)
        })
        container.addView(top, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        val bottom = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = panelBackground()
        }
        progress = TextView(context).apply {
            text = "已选择 0 / 5"
            textSize = 14f
            setTextColor(Color.rgb(116, 225, 175))
        }
        bottom.addView(progress, LinearLayout.LayoutParams(0, dp(48), 1f))
        bottom.addView(actionButton("重置") {
            points.clear()
            canvas.setPoints(emptyList())
            progress?.text = "已选择 0 / 5"
        }, LinearLayout.LayoutParams(dp(82), dp(46)))
        bottom.addView(actionButton("保存五格位置", true) {
            if (points.size != 5) {
                Toast.makeText(context, "请先从左到右点选五张卡牌的中间区域。", Toast.LENGTH_SHORT).show()
                return@actionButton
            }
            val profile = ShopRegionCalibrationFactory.fromTapPoints(
                points.toList(), gameBuild, sample.width, sample.height,
                "shop-${UUID.randomUUID()}"
            )
            if (profile == null) {
                Toast.makeText(context, "位置仍有异常：请确认五点来自同一排商店卡牌，且从左到右排列。", Toast.LENGTH_LONG).show()
                return@actionButton
            }
            val visualQuality = ShopSlotVisualQuality.inspect(sample.width, sample.height, profile) { x, y ->
                sample.getPixel(x, y)
            }
            if (!visualQuality.allSlotsRendered) {
                Toast.makeText(
                    context,
                    "截图中第${visualQuality.slots.filter { it.appearsUnrendered }.joinToString("、") { (it.index + 1).toString() }}格疑似黑屏。请取消校准，等待商店完整显示后重新打开。",
                    Toast.LENGTH_LONG
                ).show()
                return@actionButton
            }
            if (!ShopRegionCalibrationSecureStore.save(context, profile)) {
                Toast.makeText(context, "设备安全校验保存失败，请重试校准。", Toast.LENGTH_LONG).show()
                return@actionButton
            }
            onCalibrationSaved()
            Toast.makeText(context, "商店校准已保存。", Toast.LENGTH_SHORT).show()
            dismiss()
        }, LinearLayout.LayoutParams(dp(142), dp(46)).apply { marginStart = dp(7) })
        bottom.addView(actionButton("取消") { dismiss() }, LinearLayout.LayoutParams(dp(72), dp(46)).apply { marginStart = dp(7) })
        container.addView(bottom, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        root = container
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (android.os.Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else {
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_SECURE,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        return try {
            windowManager.addView(container, params)
            true
        } catch (error: Exception) {
            root = null
            sample.recycle()
            bitmap = null
            Toast.makeText(context, "无法显示校准悬浮层：${error.message ?: "系统拒绝"}", Toast.LENGTH_LONG).show()
            false
        }
    }

    fun dismiss() {
        if (closed) return
        closed = true
        try { root?.let { if (it.isAttachedToWindow) windowManager.removeView(it) } } catch (_: Exception) {}
        root = null
        bitmap?.takeIf { !it.isRecycled }?.recycle()
        bitmap = null
        progress = null
        onDismissed()
    }

    private fun actionButton(label: String, primary: Boolean = false, action: () -> Unit) =
        Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            minHeight = dp(42)
            minimumHeight = dp(42)
            setPadding(dp(5), 0, dp(5), 0)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(if (primary) Color.rgb(42, 112, 202) else Color.rgb(55, 69, 88))
                cornerRadius = dp(9).toFloat()
            }
            setOnClickListener { action() }
        }

    private fun panelBackground() = GradientDrawable().apply {
        setColor(Color.argb(238, 10, 18, 30))
        setStroke(dp(1), Color.argb(130, 100, 145, 205))
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    private class CalibrationCanvas(context: Context, private val image: Bitmap) : View(context) {
        private val markers = mutableListOf<NormalizedPoint>()
        private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(63, 220, 160)
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        var onPoint: ((NormalizedPoint) -> Unit)? = null

        fun setPoints(value: List<NormalizedPoint>) {
            markers.clear()
            markers.addAll(value)
            invalidate()
        }

        private fun imageRect(): RectF {
            val fitted = ShopCalibrationCoordinates.fit(width, height, image.width, image.height)
                ?: return RectF(0f, 0f, 0f, 0f)
            return RectF(fitted.left, fitted.top, fitted.right, fitted.bottom)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val rect = imageRect()
            canvas.drawBitmap(image, null, rect, imagePaint)
            markers.forEachIndexed { index, point ->
                val x = rect.left + point.x * rect.width()
                val y = rect.top + point.y * rect.height()
                canvas.drawCircle(x, y, 18f, markerPaint)
                canvas.drawText((index + 1).toString(), x, y - 24f, labelPaint)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.action != MotionEvent.ACTION_UP || markers.size >= 5) return true
            val rect = ShopCalibrationCoordinates.fit(width, height, image.width, image.height)
                ?: return true
            ShopCalibrationCoordinates.mapTouch(event.x, event.y, rect)?.let { onPoint?.invoke(it) }
            return true
        }
    }
}
