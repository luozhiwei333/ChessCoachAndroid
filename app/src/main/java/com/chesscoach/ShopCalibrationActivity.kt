package com.chesscoach

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.chesscoach.automation.agent.NormalizedPoint
import java.util.UUID
import kotlin.math.min

/** Holds only a small, recent frame captured while the official game was foreground. */
object LatestCapturePreview {
    private const val MAX_WIDTH = 640
    private const val MAX_AGE_MS = 15_000L
    private var latest: Bitmap? = null
    private var lastUpdateElapsedMs = 0L

    @Synchronized
    fun updateIfDue(source: Bitmap, nowElapsedMs: Long) {
        if (nowElapsedMs - lastUpdateElapsedMs < 1_200L) return
        val scale = min(1f, MAX_WIDTH.toFloat() / source.width)
        val width = (source.width * scale).toInt().coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, width, height, true)
        val next = if (scaled === source) source.copy(Bitmap.Config.ARGB_8888, false) else scaled
        latest?.takeIf { it !== next }?.recycle()
        latest = next
        lastUpdateElapsedMs = nowElapsedMs
    }

    @Synchronized
    fun hasPreview(maxAgeMs: Long = MAX_AGE_MS): Boolean {
        if (maxAgeMs <= 0L) return false
        val now = SystemClock.elapsedRealtime()
        return latest?.isRecycled == false &&
            CaptureFrameFreshness.isFresh(lastUpdateElapsedMs, now, minOf(MAX_AGE_MS, maxAgeMs))
    }

    @Synchronized
    fun obtainCopy(maxAgeMs: Long = MAX_AGE_MS): Bitmap? {
        if (maxAgeMs <= 0L) return null
        val now = SystemClock.elapsedRealtime()
        if (!CaptureFrameFreshness.isFresh(lastUpdateElapsedMs, now, minOf(MAX_AGE_MS, maxAgeMs))) return null
        return latest?.takeIf { !it.isRecycled }?.copy(Bitmap.Config.ARGB_8888, false)
    }
}

class ShopCalibrationActivity : Activity() {
    private val selected = mutableListOf<NormalizedPoint>()
    private lateinit var preview: ShopCalibrationPreviewView
    private lateinit var progress: TextView
    private var previewBitmap: Bitmap? = null
    private var gameBuild: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        previewBitmap = LatestCapturePreview.obtainCopy(5_000L)
        val bitmap = previewBitmap
        if (bitmap == null) {
            Toast.makeText(this, "游戏画面样本已过期。回到真实对局，展开商店并开启识别，再返回这里。", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        gameBuild = try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(ChessCoachAccessibilityService.TARGET_GAME_PACKAGE, 0).versionName.orEmpty()
        } catch (_: Exception) { "" }
        if (gameBuild.isBlank()) {
            Toast.makeText(this, "无法读取金铲铲客户端版本，暂不能保存校准。", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        preview = ShopCalibrationPreviewView(this).apply {
            setImage(bitmap)
            onPointAdded = { point ->
                if (selected.size < 5) {
                    selected.add(point)
                    setMarkers(selected.toList())
                    progress.text = "已选择 ${selected.size} / 5"
                }
            }
        }
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))

        val topPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(Color.argb(205, 10, 18, 30))
        }
        topPanel.addView(TextView(this).apply {
            text = "商店位置校准 · ${gameBuild}"
            textSize = 17f
            setTextColor(Color.WHITE)
        })
        topPanel.addView(TextView(this).apply {
            text = "确认截图中商店已展开，依次点击五张卡牌平时购买时会点的中间区域，从左到右；不要刻意对齐英雄名称。"
            textSize = 12f
            setTextColor(Color.rgb(210, 220, 235))
        })
        root.addView(topPanel, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        val bottomPanel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setBackgroundColor(Color.argb(220, 10, 18, 30))
        }
        progress = TextView(this).apply {
            text = "已选择 0 / 5"
            textSize = 14f
            setTextColor(Color.rgb(116, 215, 166))
            setPadding(0, 0, dp(8), 0)
        }
        bottomPanel.addView(progress, LinearLayout.LayoutParams(0, dp(48), 1f))
        bottomPanel.addView(Button(this).apply {
            text = "重置"
            setOnClickListener {
                selected.clear()
                preview.setMarkers(emptyList())
                progress.text = "已选择 0 / 5"
            }
        }, LinearLayout.LayoutParams(dp(92), dp(48)))
        bottomPanel.addView(Button(this).apply {
            text = "保存五格位置"
            setOnClickListener {
                if (selected.size != 5) {
                    Toast.makeText(this@ShopCalibrationActivity, "请先准确点选五个名称位置。", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val calibration = ShopRegionCalibrationFactory.fromTapPoints(
                    selected, gameBuild, bitmap.width, bitmap.height, "shop-${UUID.randomUUID()}"
                )
                if (calibration == null) {
                    Toast.makeText(this@ShopCalibrationActivity, "五个点的间距或水平位置异常，请重置后重新选择。", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val quality = ShopSlotVisualQuality.inspect(bitmap.width, bitmap.height, calibration) { x, y ->
                    bitmap.getPixel(x, y)
                }
                if (!quality.allSlotsRendered) {
                    Toast.makeText(this@ShopCalibrationActivity, "截图中部分商店格仍是黑屏，请等待商店完整显示后重新校准。", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                if (!ShopRegionCalibrationSecureStore.save(this@ShopCalibrationActivity, calibration)) {
                    Toast.makeText(this@ShopCalibrationActivity, "设备安全校验保存失败，请重试校准。", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                Toast.makeText(this@ShopCalibrationActivity, "商店校准已安全保存，仅适用于当前游戏版本和屏幕比例。", Toast.LENGTH_LONG).show()
                setResult(RESULT_OK)
                finish()
            }
        }, LinearLayout.LayoutParams(dp(150), dp(48)))
        root.addView(bottomPanel, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(root)
    }

    override fun onDestroy() {
        previewBitmap?.recycle()
        previewBitmap = null
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}

private class ShopCalibrationPreviewView(context: android.content.Context) : View(context) {
    private var bitmap: Bitmap? = null
    private var markers: List<NormalizedPoint> = emptyList()
    var onPointAdded: ((NormalizedPoint) -> Unit)? = null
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
        style = Paint.Style.FILL
    }

    fun setImage(value: Bitmap) { bitmap = value; invalidate() }
    fun setMarkers(value: List<NormalizedPoint>) { markers = value; invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val image = bitmap ?: return
        val scale = min(width.toFloat() / image.width, height.toFloat() / image.height)
        if (!scale.isFinite() || scale <= 0f) return
        val drawWidth = image.width * scale
        val drawHeight = image.height * scale
        val left = (width - drawWidth) / 2f
        val top = (height - drawHeight) / 2f
        canvas.drawBitmap(image, null, RectF(left, top, left + drawWidth, top + drawHeight), imagePaint)
        markers.forEachIndexed { index, point ->
            val x = left + point.x * drawWidth
            val y = top + point.y * drawHeight
            canvas.drawCircle(x, y, 18f, markerPaint)
            canvas.drawText((index + 1).toString(), x, y - 24f, labelPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_UP) return true
        val image = bitmap ?: return true
        if (markers.size >= 5) return true
        val scale = min(width.toFloat() / image.width, height.toFloat() / image.height)
        if (!scale.isFinite() || scale <= 0f) return true
        val drawWidth = image.width * scale
        val drawHeight = image.height * scale
        val left = (width - drawWidth) / 2f
        val top = (height - drawHeight) / 2f
        val x = (event.x - left) / drawWidth
        val y = (event.y - top) / drawHeight
        if (x in 0f..1f && y in 0f..1f) onPointAdded?.invoke(NormalizedPoint(x, y))
        return true
    }
}


/** Monotonic-clock freshness policy for captured calibration frames. */
internal object CaptureFrameFreshness {
    fun isFresh(capturedAtElapsedMs: Long, nowElapsedMs: Long, maxAgeMs: Long): Boolean {
        if (capturedAtElapsedMs <= 0L || nowElapsedMs < 0L || maxAgeMs <= 0L) return false
        val age = nowElapsedMs - capturedAtElapsedMs
        return age in 0L..maxAgeMs
    }
}
