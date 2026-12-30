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
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** User-confirmed empty appearance acquisition over three fresh capture-session frames. */
class BoardEmptyAppearanceCalibrationOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onDismissed: () -> Unit = {},
    private val onCalibrationSaved: () -> Unit = {}
) {
    private var root: FrameLayout? = null
    private var snapshots: List<CalibrationFrameSnapshot> = emptyList()
    private var geometry: BoardGridGeometryCalibration? = null
    private var cellRois: List<BoardCellPixelRoi> = emptyList()
    private val reviewedFrames = mutableSetOf<Int>()
    private var frameIndex = 0
    private var preview: EmptyAppearancePreview? = null
    private var progress: TextView? = null
    private var previousButton: Button? = null
    private var nextButton: Button? = null
    private var saveButton: Button? = null
    private var allCellsConfirmedEmpty = false
    private var closed = false

    fun show(): Boolean {
        if (root?.isAttachedToWindow == true) return true
        val acquired = LatestCapturePreview.obtainRecentCalibrationFrames(15_000L, 3)
        if (!validCaptureSet(acquired)) {
            acquired.forEach { it.previewBitmap.recycle() }
            Toast.makeText(context, "缺少足够新鲜的三帧游戏画面。请保持识别开启并等待采集后重试。", Toast.LENGTH_LONG).show()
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
            Toast.makeText(context, "游戏版本与采集帧不一致，请重新采集。", Toast.LENGTH_LONG).show()
            return false
        }
        val first = acquired.first()
        val trustedGeometry = BoardGridGeometrySecureStore.load(
            context, first.sourceWidth, first.sourceHeight, first.gameBuild
        )
        if (trustedGeometry == null ||
            !trustedGeometry.isValidFor(first.sourceWidth, first.sourceHeight, first.gameBuild)
        ) {
            acquired.forEach { it.previewBitmap.recycle() }
            Toast.makeText(context, "尚无当前设备和游戏版本的可信37格几何校准，请先完成棋盘格位校准。", Toast.LENGTH_LONG).show()
            return false
        }
        val rois = BoardCellPixelRoiFactory.fromGeometry(trustedGeometry)
        if (rois == null) {
            acquired.forEach { it.previewBitmap.recycle() }
            Toast.makeText(context, "无法从当前几何档案生成互不重叠的安全采样区域，未开始校准。", Toast.LENGTH_LONG).show()
            return false
        }
        snapshots = acquired
        geometry = trustedGeometry
        cellRois = rois
        reviewedFrames.clear()
        reviewedFrames.add(0)
        frameIndex = 0
        allCellsConfirmedEmpty = false
        closed = false

        val container = FrameLayout(context).apply { setBackgroundColor(Color.rgb(4, 8, 15)) }
        preview = EmptyAppearancePreview(context, snapshots[0].previewBitmap, cellRois).also {
            container.addView(it, FrameLayout.LayoutParams(-1, -1))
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
            text = "空棋盘外观校准 · " + first.gameBuild
            textSize = 15f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        panel.addView(TextView(context).apply {
            text = "请逐张检查三张独立原始截图。只有每张截图中的棋盘28格和备战席9格全部为空、没有棋子或遮挡时才继续。绿色框是保守采样区域，不代表识别结果。"
            textSize = 11f
            setTextColor(Color.rgb(215, 225, 240))
            setPadding(0, dp(3), 0, dp(5))
        })
        progress = TextView(context).apply {
            textSize = 12f
            setTextColor(Color.rgb(116, 225, 175))
            setPadding(0, 0, 0, dp(4))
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
        panel.addView(CheckBox(context).apply {
            text = "我确认：以上三张截图中，棋盘28格和备战席9格均为空"
            textSize = 11f
            setTextColor(Color.rgb(255, 220, 145))
            buttonTintList = android.content.res.ColorStateList.valueOf(Color.rgb(255, 190, 90))
            setOnCheckedChangeListener { _, checked ->
                allCellsConfirmedEmpty = checked
                updateProgress()
            }
        })
        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        saveButton = actionButton("验证并安全保存", primary = true) { verifyAndSave() }
        actions.addView(saveButton, LinearLayout.LayoutParams(0, dp(38), 2f).apply { marginEnd = dp(5) })
        actions.addView(actionButton("取消") { dismiss() }, LinearLayout.LayoutParams(0, dp(38), 1f))
        panel.addView(actions)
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
            Toast.makeText(context, "无法显示空棋盘校准层：" + (error.message ?: "系统拒绝"), Toast.LENGTH_LONG).show()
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

    private fun switchFrame(delta: Int) {
        val next = frameIndex + delta
        if (next !in snapshots.indices) return
        frameIndex = next
        reviewedFrames.add(frameIndex)
        preview?.setImage(snapshots[frameIndex].previewBitmap)
        updateProgress()
    }

    private fun updateProgress() {
        progress?.text = "第" + (frameIndex + 1) + "/3帧 · 已逐张检查 " + reviewedFrames.size + "/3"
        previousButton?.isEnabled = frameIndex > 0
        nextButton?.isEnabled = frameIndex < snapshots.lastIndex
        saveButton?.isEnabled = reviewedFrames.size == 3 && allCellsConfirmedEmpty
    }

    private fun verifyAndSave() {
        if (reviewedFrames.size != 3 || !allCellsConfirmedEmpty) {
            Toast.makeText(context, "请先逐张检查三帧，并明确确认37格全部为空。", Toast.LENGTH_LONG).show()
            return
        }
        if (!validCaptureSet(snapshots)) {
            Toast.makeText(context, "采集帧已过期或会话已变化，请重新采集。", Toast.LENGTH_LONG).show()
            return
        }
        val activeGeometry = geometry ?: return
        val firstBitmap = snapshots.first().previewBitmap
        val width = firstBitmap.width
        val height = firstBitmap.height
        if (snapshots.any { it.previewBitmap.width != width || it.previewBitmap.height != height }) {
            Toast.makeText(context, "三帧预览尺寸不一致，已拒绝保存。", Toast.LENGTH_LONG).show()
            return
        }
        val samples = ArrayList<BoardCellEmptyFrameSample>(snapshots.size)
        for (snapshot in snapshots) {
            val bitmap = snapshot.previewBitmap
            val pixels = IntArray(bitmap.width * bitmap.height)
            try {
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            } catch (_: Exception) {
                Toast.makeText(context, "读取采集帧失败，未保存校准。", Toast.LENGTH_LONG).show()
                return
            }
            samples += BoardCellEmptyFrameSample(
                frameId = snapshot.frameId,
                frameFingerprint = snapshot.frameFingerprint,
                capturedAtElapsedRealtimeMs = snapshot.capturedAtElapsedRealtimeMs,
                width = width,
                height = height,
                gameBuild = snapshot.gameBuild,
                argb = pixels
            )
        }
        val profile = BoardCellEmptyAppearanceProfile.fromStableExplicitlyLabeledEmptyFrames(
            samples = samples,
            width = width,
            height = height,
            gameBuild = snapshots.first().gameBuild,
            geometry = activeGeometry,
            cellRois = cellRois,
            operatorConfirmedAllCellsEmpty = true,
            minimumStableDurationMs = 1_200L,
            stabilityMeanDifference = 0.035f,
            maximumMeanDifference = 0.10f
        )
        if (profile == null) {
            Toast.makeText(context, "37格外观在三帧间不够稳定，或采样区域无效。请关闭棋子/特效后重新采集。", Toast.LENGTH_LONG).show()
            return
        }
        if (!BoardCellEmptyAppearanceSecureStore.save(
                context, profile, width, height, snapshots.first().gameBuild, activeGeometry
            )
        ) {
            Toast.makeText(context, "设备安全存储失败，空棋盘校准未启用。", Toast.LENGTH_LONG).show()
            return
        }
        onCalibrationSaved()
        Toast.makeText(context, "37格空棋盘外观已验证并安全保存；当前仍仅用于诊断。", Toast.LENGTH_LONG).show()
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
        cellRois = emptyList()
        reviewedFrames.clear()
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

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    private class EmptyAppearancePreview(
        context: Context,
        bitmap: Bitmap,
        private val rois: List<BoardCellPixelRoi>
    ) : View(context) {
        private var image: Bitmap = bitmap
        private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val roiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(63, 220, 160)
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 12f
            textAlign = Paint.Align.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }

        fun setImage(value: Bitmap) {
            image = value
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val rect = ShopCalibrationCoordinates.fit(width, height, image.width, image.height) ?: return
            canvas.drawBitmap(image, null, RectF(rect.left, rect.top, rect.right, rect.bottom), imagePaint)
            rois.forEachIndexed { index, roi ->
                val left = rect.left + roi.left * rect.width
                val top = rect.top + roi.top * rect.height
                val right = rect.left + roi.right * rect.width
                val bottom = rect.top + roi.bottom * rect.height
                canvas.drawRect(left, top, right, bottom, roiPaint)
                val label = if (index < 28) (index + 1).toString() else "B" + (index - 27)
                canvas.drawText(label, (left + right) / 2f, (top + bottom) / 2f, labelPaint)
            }
        }
    }
}
