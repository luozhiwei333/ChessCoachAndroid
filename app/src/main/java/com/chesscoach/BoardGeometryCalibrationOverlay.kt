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
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.chesscoach.automation.agent.NormalizedPoint
import java.util.UUID

/** User-confirmed 37-anchor geometry acquisition over three independent MediaProjection frames. */
class BoardGeometryCalibrationOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onDismissed: () -> Unit = {},
    private val onCalibrationSaved: () -> Unit = {}
) {
    private var root: FrameLayout? = null
    private var snapshots: List<CalibrationFrameSnapshot> = emptyList()
    private val pointsByFrame = mutableListOf<MutableList<NormalizedPoint>>()
    private var frameIndex = 0
    private var preview: GeometryPreview? = null
    private var progress: TextView? = null
    private var previousButton: Button? = null
    private var nextButton: Button? = null
    private var saveButton: Button? = null
    private var latticeVisibilityCheckBox: CheckBox? = null
    private var latticeVisibilityConfirmed = false
    private var closed = false

    fun show(): Boolean {
        if (root?.isAttachedToWindow == true) return true
        val acquired = LatestCapturePreview.obtainRecentCalibrationFrames(15_000L, 3)
        if (!validCaptureSet(acquired)) {
            acquired.forEach { it.previewBitmap.recycle() }
            Toast.makeText(
                context,
                "缺少足够新鲜的游戏画面。请回到真实对局并保持识别开启，等待至少三帧采集后重试。",
                Toast.LENGTH_LONG
            ).show()
            return false
        }
        val installedBuild = try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(
                ChessCoachAccessibilityService.TARGET_GAME_PACKAGE, 0
            ).versionName.orEmpty()
        } catch (_: Exception) { "" }
        if (installedBuild.isBlank() || acquired.any { it.gameBuild != installedBuild }) {
            acquired.forEach { it.previewBitmap.recycle() }
            Toast.makeText(context, "游戏版本与采集帧不一致，请重新进入对局采集。", Toast.LENGTH_LONG).show()
            return false
        }

        snapshots = acquired
        pointsByFrame.clear()
        repeat(3) { pointsByFrame.add(mutableListOf()) }
        frameIndex = 0
        latticeVisibilityConfirmed = false
        closed = false

        val container = FrameLayout(context).apply { setBackgroundColor(Color.rgb(4, 8, 15)) }
        preview = GeometryPreview(context, snapshots[0].previewBitmap).apply {
            onPointAdded = { point ->
                val points = pointsByFrame[frameIndex]
                if (points.size < 37) {
                    points.add(point)
                    setMarkers(points.toList())
                    updateProgress()
                }
            }
        }
        container.addView(preview, FrameLayout.LayoutParams(-1, -1))

        val topPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = GradientDrawable().apply {
                setColor(Color.argb(238, 8, 15, 26))
                setStroke(dp(1), Color.argb(135, 100, 150, 215))
            }
        }
        topPanel.addView(TextView(context).apply {
            text = "棋盘格位校准 · ${installedBuild}"
            textSize = 15f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        topPanel.addView(TextView(context).apply {
            text = "每帧按顺序点击：棋盘四行、每行从左到右共28格；再点击备战席从左到右9格。只标记清晰可辨的格位中心，避开战斗特效、转场和遮挡。三帧分别标注，不会用同一帧伪造稳定性。"
            textSize = 11f
            setTextColor(Color.rgb(215, 225, 240))
            setPadding(0, dp(3), 0, dp(5))
        })
        progress = TextView(context).apply {
            textSize = 12f
            setTextColor(Color.rgb(116, 225, 175))
            setPadding(0, 0, 0, dp(5))
        }
        topPanel.addView(progress)
        latticeVisibilityCheckBox = CheckBox(context).apply {
            text = "我确认：三张原始截图中，棋盘28格与备战席9格的格位边界均清晰可辨"
            textSize = 11f
            setTextColor(Color.rgb(255, 220, 145))
            buttonTintList = android.content.res.ColorStateList.valueOf(Color.rgb(255, 190, 90))
            setOnCheckedChangeListener { _, checked ->
                latticeVisibilityConfirmed = checked
                updateProgress()
            }
        }
        topPanel.addView(latticeVisibilityCheckBox)

        val firstRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        firstRow.addView(actionButton("撤销点位") {
            val points = pointsByFrame[frameIndex]
            if (points.isNotEmpty()) points.removeAt(points.lastIndex)
            preview?.setMarkers(points.toList())
            updateProgress()
        }, weightedButtonParams())
        firstRow.addView(actionButton("重置本帧") {
            pointsByFrame[frameIndex].clear()
            preview?.setMarkers(emptyList())
            updateProgress()
        }, weightedButtonParams())
        previousButton = actionButton("上一帧") { switchFrame(-1) }
        firstRow.addView(previousButton, weightedButtonParams())
        nextButton = actionButton("下一帧") { switchFrame(1) }
        firstRow.addView(nextButton, weightedButtonParams())
        topPanel.addView(firstRow)

        val secondRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        saveButton = actionButton("验证并安全保存", primary = true) { verifyAndSave() }
        secondRow.addView(saveButton, LinearLayout.LayoutParams(0, dp(38), 2f).apply {
            marginEnd = dp(5)
        })
        secondRow.addView(actionButton("取消") { dismiss() }, LinearLayout.LayoutParams(0, dp(38), 1f))
        topPanel.addView(secondRow)
        container.addView(topPanel, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))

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
            updateProgress()
            true
        } catch (error: Exception) {
            root = null
            releaseSnapshots()
            Toast.makeText(context, "无法显示棋盘校准层：${error.message ?: "系统拒绝"}", Toast.LENGTH_LONG).show()
            false
        }
    }

    private fun validCaptureSet(frames: List<CalibrationFrameSnapshot>): Boolean {
        if (frames.size != 3) return false
        val now = SystemClock.elapsedRealtime()
        val first = frames.first()
        if (first.sourceWidth <= first.sourceHeight || first.sourceWidth <= 0 || first.sourceHeight <= 0) {
            return false
        }
        if (frames.any {
                it.frameId.isBlank() || it.captureSessionId.isBlank() ||
                    !it.frameFingerprint.matches(Regex("^[a-fA-F0-9]{64}$")) ||
                    it.previewBitmap.isRecycled ||
                    it.sourceWidth != first.sourceWidth ||
                    it.sourceHeight != first.sourceHeight ||
                    it.gameBuild.isBlank() ||
                    it.gameBuild != first.gameBuild ||
                    it.captureSessionId != first.captureSessionId ||
                    !CaptureFrameFreshness.isFresh(it.capturedAtElapsedRealtimeMs, now, 15_000L)
            }) return false
        if (frames.map { it.frameId }.distinct().size != 3) return false
        if (frames.zipWithNext().any { (a, b) ->
                b.capturedAtElapsedRealtimeMs <= a.capturedAtElapsedRealtimeMs
            }) return false
        return frames.last().capturedAtElapsedRealtimeMs -
            frames.first().capturedAtElapsedRealtimeMs >= 1_200L
    }

    private fun switchFrame(delta: Int) {
        val next = frameIndex + delta
        if (next !in snapshots.indices) return
        if (delta > 0 && pointsByFrame[frameIndex].size != 37) {
            Toast.makeText(context, "请先标完当前帧的37个格位。", Toast.LENGTH_SHORT).show()
            return
        }
        frameIndex = next
        preview?.setImage(snapshots[frameIndex].previewBitmap)
        preview?.setMarkers(pointsByFrame[frameIndex].toList())
        updateProgress()
    }

    private fun updateProgress() {
        val count = pointsByFrame.getOrNull(frameIndex)?.size ?: 0
        val target = when {
            count < 28 -> "棋盘第${count / 7 + 1}行第${count % 7 + 1}格"
            count < 37 -> "备战席第${count - 27}格"
            else -> "本帧完成"
        }
        progress?.text = "第${frameIndex + 1}/3帧 · 已标记 $count/37 · 下一点：$target"
        previousButton?.isEnabled = frameIndex > 0
        nextButton?.isEnabled = frameIndex < 2 && count == 37
        saveButton?.isEnabled = pointsByFrame.all { it.size == 37 } && latticeVisibilityConfirmed
    }

    private fun verifyAndSave() {
        if (pointsByFrame.any { it.size != 37 }) {
            Toast.makeText(context, "三帧都必须完整标记28个棋盘格和9个备战席。", Toast.LENGTH_LONG).show()
            return
        }
        if (!latticeVisibilityConfirmed) {
            Toast.makeText(context, "请先确认三张原始截图中的37个格位边界都清晰可辨。", Toast.LENGTH_LONG).show()
            return
        }
        val first = pointsByFrame.first()
        val frame = snapshots.first()
        val draft = BoardGridGeometryCalibration(
            calibrationId = "board-grid-${UUID.randomUUID()}",
            gameBuild = frame.gameBuild,
            frameAspectRatio = frame.sourceWidth.toFloat() / frame.sourceHeight,
            detectionToleranceX = 0.04f,
            detectionToleranceY = 0.04f,
            boardCellCenters = first.take(28),
            benchSlotCenters = first.drop(28),
            verifiedOnDevice = false
        )
        val samples = snapshots.mapIndexed { index, snapshot ->
            val points = pointsByFrame[index].toList()
            BoardGridGeometryVerifier.FrameSample(
                frameId = snapshot.frameId,
                frameFingerprint = snapshot.frameFingerprint,
                capturedAtElapsedRealtimeMs = snapshot.capturedAtElapsedRealtimeMs,
                width = snapshot.sourceWidth,
                height = snapshot.sourceHeight,
                gameBuild = snapshot.gameBuild,
                // Explicit operator confirmation applies to every frame in this capture set.
                gridOverlayVisible = latticeVisibilityConfirmed,
                detectedBoardCellCenters = points.take(28),
                detectedBenchSlotCenters = points.drop(28)
            )
        }
        val verification = BoardGridGeometryVerifier.verify(
            draft, samples, minimumFrames = 3, minimumStableDurationMs = 1_200L
        )
        val verified = verification.verifiedCalibration
        if (verified == null) {
            val reason = when (verification.reason) {
                "geometry_not_stable_across_frames" ->
                    "三帧对应格位偏差过大或顺序不一致。请重置偏差帧后按相同顺序重新标注。"
                "invalid_detected_geometry" ->
                    "存在重复或无效点位，请检查每帧的37个格位中心。"
                "insufficient_frame_time_span" ->
                    "采样间隔不足，请重新进入对局并等待新的独立画面。"
                else -> "几何校验未通过：${verification.reason}"
            }
            Toast.makeText(context, reason, Toast.LENGTH_LONG).show()
            return
        }
        if (!BoardGridGeometrySecureStore.save(
                context, verified, frame.sourceWidth, frame.sourceHeight, frame.gameBuild
            )
        ) {
            Toast.makeText(context, "设备安全存储失败，校准未启用。请检查系统Keystore后重试。", Toast.LENGTH_LONG).show()
            return
        }
        onCalibrationSaved()
        Toast.makeText(context, "37格几何校准已验证并安全保存。", Toast.LENGTH_LONG).show()
        dismiss()
    }

    fun dismiss() {
        if (closed) return
        closed = true
        try { root?.let { if (it.isAttachedToWindow) windowManager.removeView(it) } } catch (_: Exception) {}
        root = null
        preview = null
        progress = null
        previousButton = null
        nextButton = null
        saveButton = null
        latticeVisibilityCheckBox = null
        releaseSnapshots()
        onDismissed()
    }

    private fun releaseSnapshots() {
        snapshots.forEach { it.previewBitmap.takeIf { bitmap -> !bitmap.isRecycled }?.recycle() }
        snapshots = emptyList()
        pointsByFrame.clear()
    }

    private fun actionButton(label: String, primary: Boolean = false, action: () -> Unit) =
        Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 11f
            minHeight = dp(38)
            minimumHeight = dp(38)
            setPadding(dp(3), 0, dp(3), 0)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(if (primary) Color.rgb(42, 112, 202) else Color.rgb(55, 69, 88))
                cornerRadius = dp(8).toFloat()
            }
            setOnClickListener { action() }
        }

    private fun weightedButtonParams() = LinearLayout.LayoutParams(0, dp(38), 1f).apply {
        marginEnd = dp(4)
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    private class GeometryPreview(context: Context, bitmap: Bitmap) : View(context) {
        private var image: Bitmap = bitmap
        private val markers = mutableListOf<NormalizedPoint>()
        private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(63, 220, 160)
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
        }
        private val markerFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(185, 9, 35, 32)
            style = Paint.Style.FILL
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 18f
            textAlign = Paint.Align.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        var onPointAdded: ((NormalizedPoint) -> Unit)? = null

        fun setImage(value: Bitmap) {
            image = value
            invalidate()
        }

        fun setMarkers(value: List<NormalizedPoint>) {
            markers.clear()
            markers.addAll(value)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val rect = ShopCalibrationCoordinates.fit(width, height, image.width, image.height) ?: return
            val target = RectF(rect.left, rect.top, rect.right, rect.bottom)
            canvas.drawBitmap(image, null, target, imagePaint)
            markers.forEachIndexed { index, point ->
                val x = rect.left + point.x * rect.width
                val y = rect.top + point.y * rect.height
                val label = if (index < 28) (index + 1).toString() else "B${index - 27}"
                canvas.drawCircle(x, y, 15f, markerFill)
                canvas.drawCircle(x, y, 15f, markerPaint)
                canvas.drawText(label, x, y + 6f, labelPaint)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.action != MotionEvent.ACTION_UP || markers.size >= 37) return true
            val rect = ShopCalibrationCoordinates.fit(width, height, image.width, image.height)
                ?: return true
            ShopCalibrationCoordinates.mapTouch(event.x, event.y, rect)?.let { onPointAdded?.invoke(it) }
            return true
        }
    }
}
