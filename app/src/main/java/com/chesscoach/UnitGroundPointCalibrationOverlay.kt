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
import kotlin.math.abs

/** User-labeled health-bar to cell correspondences, bound to three fresh capture frames. */
class UnitGroundPointCalibrationOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onDismissed: () -> Unit = {},
    private val onCalibrationSaved: () -> Unit = {}
) {
    private var root: FrameLayout? = null
    private var snapshots: List<CalibrationFrameSnapshot> = emptyList()
    private var geometry: BoardGridGeometryCalibration? = null
    private val samplesByFrame = MutableList(3) { mutableListOf<UnitGroundPointCalibrationSample>() }
    private var frameIndex = 0
    private var pendingHealthBarCenter: NormalizedPoint? = null
    private var preview: GroundPointPreview? = null
    private var progress: TextView? = null
    private var previousButton: Button? = null
    private var nextButton: Button? = null
    private var saveButton: Button? = null
    private var closed = false

    fun show(): Boolean {
        if (root?.isAttachedToWindow == true) return true
        val acquired = LatestCapturePreview.obtainRecentCalibrationFrames(15_000L, 3)
        if (!validCaptureSet(acquired)) {
            acquired.forEach { it.previewBitmap.takeIf { bitmap -> !bitmap.isRecycled }?.recycle() }
            Toast.makeText(context, "缺少足够新鲜的三帧游戏画面。请保持识别开启，等待至少三帧采集后重试。", Toast.LENGTH_LONG).show()
            return false
        }
        val installedBuild = try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(
                ChessCoachAccessibilityService.TARGET_GAME_PACKAGE, 0
            ).versionName.orEmpty()
        } catch (_: Exception) { "" }
        val first = acquired.first()
        if (installedBuild.isBlank() || acquired.any { it.gameBuild != installedBuild }) {
            acquired.forEach { it.previewBitmap.takeIf { bitmap -> !bitmap.isRecycled }?.recycle() }
            Toast.makeText(context, "游戏版本与采集帧不一致，请重新进入对局采集。", Toast.LENGTH_LONG).show()
            return false
        }
        val trustedGeometry = BoardGridGeometrySecureStore.load(
            context, first.sourceWidth, first.sourceHeight, first.gameBuild
        )
        if (trustedGeometry == null ||
            !trustedGeometry.isValidFor(first.sourceWidth, first.sourceHeight, first.gameBuild)
        ) {
            acquired.forEach { it.previewBitmap.takeIf { bitmap -> !bitmap.isRecycled }?.recycle() }
            Toast.makeText(context, "尚无当前设备和游戏版本的可信37格几何校准，请先完成棋盘格位校准。", Toast.LENGTH_LONG).show()
            return false
        }

        snapshots = acquired
        geometry = trustedGeometry
        repeat(3) { samplesByFrame[it].clear() }
        frameIndex = 0
        pendingHealthBarCenter = null
        closed = false

        val container = FrameLayout(context).apply { setBackgroundColor(Color.rgb(4, 8, 15)) }
        preview = GroundPointPreview(context, snapshots[0].previewBitmap, trustedGeometry).apply {
            onPointTapped = ::onPreviewPointTapped
            container.addView(this, FrameLayout.LayoutParams(-1, -1))
        }
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = GradientDrawable().apply {
                setColor(Color.argb(242, 8, 15, 26))
                setStroke(dp(1), Color.argb(145, 100, 150, 215))
            }
        }
        panel.addView(TextView(context).apply {
            text = "棋子落点校准 · " + first.gameBuild
            textSize = 15f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        panel.addView(TextView(context).apply {
            text = "每组配对：先点棋子绿色血条的中心，再点它实际所在的棋盘格/备战席格位中心（蓝色编号点）。每帧至少标记1个棋盘单位和1个备战席单位；请选无遮挡、清晰可辨的单位。三帧分别标注，不会用同一帧伪造稳定性。"
            textSize = 11f
            setTextColor(Color.rgb(215, 225, 240))
            setPadding(0, dp(3), 0, dp(5))
        })
        progress = TextView(context).apply {
            textSize = 12f
            setTextColor(Color.rgb(116, 225, 175))
            setPadding(0, 0, 0, dp(5))
        }
        panel.addView(progress)
        val nav = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        previousButton = actionButton("上一帧") { switchFrame(-1) }
        nextButton = actionButton("下一帧") { switchFrame(1) }
        nav.addView(previousButton, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(5) })
        nav.addView(nextButton, LinearLayout.LayoutParams(0, dp(36), 1f))
        panel.addView(nav)
        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        actions.addView(actionButton("撤销配对") {
            val current = samplesByFrame[frameIndex]
            if (pendingHealthBarCenter != null) pendingHealthBarCenter = null
            else if (current.isNotEmpty()) current.removeAt(current.lastIndex)
            refreshPreview()
            updateProgress()
        }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(5) })
        actions.addView(actionButton("清除本帧") {
            samplesByFrame[frameIndex].clear()
            pendingHealthBarCenter = null
            refreshPreview()
            updateProgress()
        }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(5) })
        saveButton = actionButton("验证并安全保存", primary = true) { verifyAndSave() }
        actions.addView(saveButton, LinearLayout.LayoutParams(0, dp(38), 1.4f))
        panel.addView(actions)
        panel.addView(actionButton("取消") { dismiss() }, LinearLayout.LayoutParams(-1, dp(34)).apply {
            topMargin = dp(4)
        })
        container.addView(panel, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))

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
            Toast.makeText(context, "无法显示棋子落点校准层：" + (error.message ?: "系统拒绝"), Toast.LENGTH_LONG).show()
            false
        }
    }

    private fun validCaptureSet(frames: List<CalibrationFrameSnapshot>): Boolean {
        if (frames.size != 3) return false
        val now = SystemClock.elapsedRealtime()
        val first = frames.first()
        if (first.sourceWidth <= first.sourceHeight || first.sourceWidth <= 0 || first.sourceHeight <= 0) return false
        if (frames.any {
                it.frameId.isBlank() || it.captureSessionId.isBlank() ||
                    !it.frameFingerprint.matches(Regex("^[a-fA-F0-9]{64}$")) ||
                    it.previewBitmap.isRecycled ||
                    it.sourceWidth != first.sourceWidth || it.sourceHeight != first.sourceHeight ||
                    it.gameBuild.isBlank() || it.gameBuild != first.gameBuild ||
                    it.captureSessionId != first.captureSessionId ||
                    !CaptureFrameFreshness.isFresh(it.capturedAtElapsedRealtimeMs, now, 15_000L)
            }) return false
        if (frames.map { it.frameId }.distinct().size != 3) return false
        if (frames.zipWithNext().any { (a, b) ->
                b.capturedAtElapsedRealtimeMs <= a.capturedAtElapsedRealtimeMs
            }) return false
        return frames.last().capturedAtElapsedRealtimeMs - frames.first().capturedAtElapsedRealtimeMs >= 1_200L
    }

    private fun onPreviewPointTapped(point: NormalizedPoint) {
        if (pendingHealthBarCenter == null) {
            pendingHealthBarCenter = point
            refreshPreview()
            updateProgress()
            return
        }
        val selected = nearestCell(point)
        if (selected == null) {
            Toast.makeText(context, "第二次请点蓝色格位编号点的中心；未匹配到唯一格位。", Toast.LENGTH_SHORT).show()
            return
        }
        val current = samplesByFrame[frameIndex]
        if (current.any { it.region == selected.first && it.cellIndex == selected.second }) {
            Toast.makeText(context, "本帧这个格位已经标注，请撤销旧配对或选择其他格位。", Toast.LENGTH_SHORT).show()
            return
        }
        if (current.size >= 20) {
            Toast.makeText(context, "单帧标注数量已达上限，请切换下一帧。", Toast.LENGTH_SHORT).show()
            return
        }
        val snapshot = snapshots[frameIndex]
        current += UnitGroundPointCalibrationSample(
            frameId = snapshot.frameId,
            frameFingerprint = snapshot.frameFingerprint,
            capturedAtElapsedRealtimeMs = snapshot.capturedAtElapsedRealtimeMs,
            width = snapshot.sourceWidth,
            height = snapshot.sourceHeight,
            gameBuild = snapshot.gameBuild,
            region = selected.first,
            cellIndex = selected.second,
            healthBarCenter = pendingHealthBarCenter!!
        )
        pendingHealthBarCenter = null
        refreshPreview()
        updateProgress()
    }

    private fun nearestCell(point: NormalizedPoint): Pair<UnitGroundPointMapper.Region, Int>? {
        val trusted = geometry ?: return null
        data class Option(val region: UnitGroundPointMapper.Region, val index: Int, val score: Float)
        val options = ArrayList<Option>()
        fun collect(region: UnitGroundPointMapper.Region, centers: List<NormalizedPoint>) {
            centers.forEachIndexed { index, center ->
                val dx = abs(point.x - center.x)
                val dy = abs(point.y - center.y)
                if (dx <= trusted.detectionToleranceX && dy <= trusted.detectionToleranceY) {
                    options += Option(
                        region, index,
                        dx / trusted.detectionToleranceX + dy / trusted.detectionToleranceY
                    )
                }
            }
        }
        collect(UnitGroundPointMapper.Region.BOARD, trusted.boardCellCenters)
        collect(UnitGroundPointMapper.Region.BENCH, trusted.benchSlotCenters)
        val sorted = options.sortedBy { it.score }
        if (sorted.isEmpty() || (sorted.size > 1 && sorted[1].score - sorted[0].score < 0.20f)) return null
        return sorted.first().let { it.region to it.index }
    }

    private fun switchFrame(delta: Int) {
        val next = frameIndex + delta
        if (next !in snapshots.indices) return
        frameIndex = next
        pendingHealthBarCenter = null
        refreshPreview()
        updateProgress()
    }

    private fun refreshPreview() {
        preview?.setAnnotations(samplesByFrame[frameIndex].toList(), pendingHealthBarCenter)
    }

    private fun updateProgress() {
        val current = samplesByFrame.getOrNull(frameIndex).orEmpty()
        val board = current.count { it.region == UnitGroundPointMapper.Region.BOARD }
        val bench = current.count { it.region == UnitGroundPointMapper.Region.BENCH }
        val readyFrames = samplesByFrame.count { frame ->
            frame.any { it.region == UnitGroundPointMapper.Region.BOARD } &&
                frame.any { it.region == UnitGroundPointMapper.Region.BENCH }
        }
        progress?.text = "第" + (frameIndex + 1) + "/3帧 · 本帧棋盘 " + board + "、备战席 " + bench + " · 已完成 " + readyFrames + "/3帧"
        previousButton?.isEnabled = frameIndex > 0
        nextButton?.isEnabled = frameIndex < 2
        saveButton?.isEnabled = readyFrames == 3 && pendingHealthBarCenter == null
    }

    private fun verifyAndSave() {
        if (pendingHealthBarCenter != null) {
            Toast.makeText(context, "还有一个未完成配对，请先点对应格位或撤销。", Toast.LENGTH_LONG).show()
            return
        }
        if (samplesByFrame.any { frame ->
                frame.none { it.region == UnitGroundPointMapper.Region.BOARD } ||
                    frame.none { it.region == UnitGroundPointMapper.Region.BENCH }
            }
        ) {
            Toast.makeText(context, "每帧至少需要标注一个棋盘单位和一个备战席单位。", Toast.LENGTH_LONG).show()
            return
        }
        if (!validCaptureSet(snapshots)) {
            Toast.makeText(context, "采集帧已过期或采集会话已变化，请重新采集。", Toast.LENGTH_LONG).show()
            return
        }
        val trustedGeometry = geometry ?: return
        val draft = UnitGroundPointCalibrationDraft(
            calibrationId = trustedGeometry.calibrationId,
            gameBuild = snapshots.first().gameBuild,
            frameAspectRatio = snapshots.first().sourceWidth.toFloat() / snapshots.first().sourceHeight,
            samples = samplesByFrame.flatten()
        )
        val verification = UnitGroundPointCalibrationVerifier.verify(
            draft = draft,
            geometry = trustedGeometry,
            minimumStableDurationMs = 1_200L,
            minimumBoardSamples = 3,
            minimumBenchSamples = 3
        )
        val profile = verification.profile
        if (profile == null) {
            val message = when (verification.reason) {
                "incomplete_region_coverage_per_frame" -> "每帧都必须同时标注棋盘区和备战席单位。"
                "insufficient_frame_time_span" -> "三帧时间跨度不足，请重新采集间隔更长的画面。"
                "ground_point_residual_too_large" -> "血条与所选格位偏差过大，请重新选择清晰单位和对应格位。"
                "invalid_board_ground_offset", "invalid_bench_ground_offset" -> "落点偏移超出安全范围，请检查标注。"
                else -> "落点校验未通过：" + verification.reason
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            return
        }
        val first = snapshots.first()
        if (!UnitGroundPointProfileSecureStore.save(
                context, profile, first.sourceWidth, first.sourceHeight, first.gameBuild, trustedGeometry
            )
        ) {
            Toast.makeText(context, "设备安全存储失败，落点校准未启用。请检查系统Keystore后重试。", Toast.LENGTH_LONG).show()
            return
        }
        onCalibrationSaved()
        Toast.makeText(context, "棋子落点校准已验证并安全保存；当前仍仅用于诊断。", Toast.LENGTH_LONG).show()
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
        releaseSnapshots()
        onDismissed()
    }

    private fun releaseSnapshots() {
        snapshots.forEach { it.previewBitmap.takeIf { bitmap -> !bitmap.isRecycled }?.recycle() }
        snapshots = emptyList()
        geometry = null
        samplesByFrame.forEach { it.clear() }
        pendingHealthBarCenter = null
    }

    private fun actionButton(label: String, primary: Boolean = false, action: () -> Unit) =
        Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 11f
            minHeight = dp(36)
            minimumHeight = dp(36)
            setPadding(dp(3), 0, dp(3), 0)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(if (primary) Color.rgb(42, 112, 202) else Color.rgb(55, 69, 88))
                cornerRadius = dp(8).toFloat()
            }
            setOnClickListener { action() }
        }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    private class GroundPointPreview(
        context: Context,
        bitmap: Bitmap,
        private val geometry: BoardGridGeometryCalibration
    ) : View(context) {
        private var image: Bitmap = bitmap
        private var annotations: List<UnitGroundPointCalibrationSample> = emptyList()
        private var pending: NormalizedPoint? = null
        private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val anchorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 55, 165, 245)
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        private val anchorFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 8, 26, 48)
            style = Paint.Style.FILL
        }
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 154, 70)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        private val pendingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 225, 80)
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(185, 255, 170, 75)
            strokeWidth = 2f
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 15f
            textAlign = Paint.Align.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        var onPointTapped: ((NormalizedPoint) -> Unit)? = null

        fun setAnnotations(
            value: List<UnitGroundPointCalibrationSample>,
            pendingPoint: NormalizedPoint?
        ) {
            annotations = value
            pending = pendingPoint
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val rect = ShopCalibrationCoordinates.fit(width, height, image.width, image.height) ?: return
            canvas.drawBitmap(image, null, RectF(rect.left, rect.top, rect.right, rect.bottom), imagePaint)
            (geometry.boardCellCenters + geometry.benchSlotCenters).forEachIndexed { index, point ->
                val x = rect.left + point.x * rect.width
                val y = rect.top + point.y * rect.height
                canvas.drawCircle(x, y, 12f, anchorFill)
                canvas.drawCircle(x, y, 12f, anchorPaint)
                val label = if (index < 28) (index + 1).toString() else "B" + (index - 27)
                canvas.drawText(label, x, y + 5f, labelPaint)
            }
            annotations.forEach { sample ->
                val anchor = if (sample.region == UnitGroundPointMapper.Region.BOARD) {
                    geometry.boardCellCenters[sample.cellIndex]
                } else geometry.benchSlotCenters[sample.cellIndex]
                val barX = rect.left + sample.healthBarCenter.x * rect.width
                val barY = rect.top + sample.healthBarCenter.y * rect.height
                val cellX = rect.left + anchor.x * rect.width
                val cellY = rect.top + anchor.y * rect.height
                canvas.drawLine(barX, barY, cellX, cellY, linePaint)
                canvas.drawCircle(barX, barY, 8f, barPaint)
            }
            pending?.let { point ->
                canvas.drawCircle(
                    rect.left + point.x * rect.width,
                    rect.top + point.y * rect.height,
                    10f,
                    pendingPaint
                )
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.action != MotionEvent.ACTION_UP) return true
            val rect = ShopCalibrationCoordinates.fit(width, height, image.width, image.height) ?: return true
            if (event.x !in rect.left..rect.right || event.y !in rect.top..rect.bottom) return true
            onPointTapped?.invoke(
                NormalizedPoint(
                    ((event.x - rect.left) / rect.width).coerceIn(0f, 1f),
                    ((event.y - rect.top) / rect.height).coerceIn(0f, 1f)
                )
            )
            return true
        }
    }
}
