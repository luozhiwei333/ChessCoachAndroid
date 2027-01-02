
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
import android.graphics.drawable.GradientDrawable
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
import android.util.DisplayMetrics
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.View
import android.widget.TextView
import android.widget.LinearLayout
import android.widget.Button
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.chesscoach.automation.agent.AgentDiagnosticEvent
import com.chesscoach.automation.agent.AgentDiagnosticJournal
import com.chesscoach.automation.agent.CapturedAgentFrame
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlin.math.max

class CaptureService : Service() {

    private var projection: MediaProjection? = null
    @Volatile private var captureSessionId: String? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureWidth = 0
    private var captureHeight = 0
    private var displayListener: DisplayManager.DisplayListener? = null
    @Volatile private var trial = ShopTrial()
    @Volatile private var pendingTrial: ShopTrial.Pending? = null
    // Main-thread owner prevents a previous callback/timeout from disabling a new trial.
    private var trialDispatchInFlight: ShopTrial.Dispatch? = null

    private class ProbeRequest(val gate: ShopTrial, val generation: Long, val session: String, val at: Long,
                               val series: ShopProbeSeries) {
        val claimed = AtomicBoolean(false)
        @Volatile var clearAfter = Long.MAX_VALUE
        // Only the main thread retains the first reading, scoped to this six-second request.
        var first: ShopProbePair.Sample? = null
    }
    @Volatile private var probeRequest: ProbeRequest? = null

    private fun invalidateTrialContext() {
        probeRequest = null
        trial.invalidate()
        pendingTrial = null
        if (!serviceDestroyed) mainHandler.post(refreshQuoteHint)
    }

    private val trialFeedback = TrialFeedback()
    private val refreshTrialStatus = Runnable { showTrialStatus() }

    private val refreshQuoteHint = Runnable { if (!serviceDestroyed) showTrialStatus() }

    private fun liveQuoteHint(gate: ShopTrial): ShopTrial.Hint? {
        if (autoOnce != null) return null
        val sample = gate.latestSample ?: return null
        val token = selectedToken() ?: return null
        if (serviceDestroyed || !recognitionEnabled || !overlayEnabled || overlayCollapsed ||
            shopDocked || probeRequest != null || boardCalibrationActive || shopCalibrationActive ||
            trialDispatchInFlight != null || pendingTrial != null || captureSessionId != sample.offer.session)
            return null
        val id = token.substringBefore('|')
        val target = championCatalog?.entries?.singleOrNull { it.id == id } ?: return null
        if (!gate.matchesTarget(sample.offer, token, target) ||
            !ChessCoachAccessibilityService.isTargetGameForeground() ||
            !LatestAgentFrameStore.isCurrent(sample.frame, sample.offer.session)) return null
        if (!visibleTarget(sample.offer) || ChessCoachAccessibilityService.isAutomationEnabled()) return null
        val now = SystemClock.elapsedRealtime()
        return gate.hint(sample, now, token, target)?.also { trialQuoteMetrics.hint(sample.captured, now) }
    }

    private fun showTrialStatus() {
        mainHandler.removeCallbacks(refreshQuoteHint)
        val line = overlayText ?: return
        val gate = trial
        val feedback = trialFeedback.read(gate, gate.generation(), SystemClock.elapsedRealtime())
        val hint = if (feedback == null) liveQuoteHint(gate) else null
        if (hint != null) mainHandler.postDelayed(refreshQuoteHint, hint.refreshMs)
        line.textSize = if (feedback != null || hint != null) 12f else
            getSharedPreferences("coach_settings", MODE_PRIVATE).getInt("overlay_size", 13).coerceIn(10, 22).toFloat()
        line.text = feedback ?: hint?.text ?: if (recognitionEnabled) "识别运行中" else "识别已暂停"
    }

    private fun trialNotice(message: String, code: String, checkOnly: Boolean = false) {
        if (serviceDestroyed) return
        val label = if (checkOnly) "检查" else "试购"
        val owner = trial
        val generation = owner.generation()
        val now = SystemClock.elapsedRealtime()
        val update = Runnable {
            if (serviceDestroyed || trial !== owner || owner.generation() != generation) return@Runnable
            // Review instructions must expire with the quote, not the six-second log message.
            if (code == "shop_trial_review" || code == "shop_trial_wait") trialFeedback.clear()
            else trialFeedback.put(owner, generation, now, "$label · $message")
            showTrialStatus()
            mainHandler.removeCallbacks(refreshTrialStatus)
            mainHandler.postDelayed(refreshTrialStatus, TrialFeedback.DURATION)
        }
        if (android.os.Looper.myLooper() == mainHandler.looper) update.run() else mainHandler.post(update)
        recordAgentDiagnostic(AgentDiagnosticEvent.Category.OBSERVATION,
            AgentDiagnosticEvent.Outcome.UNKNOWN, when {
                message.contains("画面已过期") -> "shop_feedback_expired"
                message.contains("五格名称") -> "shop_feedback_names_missing"
                message.contains("未可靠读到金币") -> "shop_feedback_gold_missing"
                message.contains("无障碍服务") -> "shop_feedback_disconnected"
                else -> code
            })
        log((if (checkOnly) "SHOP_TRIAL_CHECK " else "SHOP_TRIAL ") + message)
    }

    private fun shopStatus(gate: ShopTrial): String {
        val status = gate.inspect(SystemClock.elapsedRealtime()) {
            gate === trial && captureSessionId == it.offer.session &&
                LatestAgentFrameStore.isCurrent(it.frame, it.offer.session)
        }
        return when {
            !recognitionEnabled -> "请先开启识别"
            !ChessCoachAccessibilityService.isConnected() -> "无障碍服务未连接"
            !ChessCoachAccessibilityService.isTargetGameForeground() -> "未确认游戏处于前台"
            boardCalibrationActive || shopCalibrationActive -> "请先完成校准"
            else -> status
        }
    }

    // Keep saved drag coordinates on the full panel. The read-only strip has
    // independent window parameters, so showing it cannot overwrite them.
    private var shopDocked = false

    private fun setShopDocked(enabled: Boolean): Boolean {
        val panel = overlay ?: return false
        val params = overlayParams ?: return false
        val wm = windowManager ?: return false
        if (!panel.isAttachedToWindow || overlayCollapsed) return false
        if (enabled == shopDocked) return true
        val dock = panel.findViewWithTag<View>("shop_read_controls") ?: return false
        fun select(compact: Boolean) {
            for (i in 0 until panel.childCount) {
                val child = panel.getChildAt(i)
                child.visibility = if (child === overlayText || (child === dock) == compact)
                    View.VISIBLE else View.GONE
            }
        }
        val target = if (enabled) WindowManager.LayoutParams().apply {
            copyFrom(params)
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            x = 0
            y = dp(6)
        } else params
        return try {
            select(enabled)
            wm.updateViewLayout(panel, target)
            shopDocked = enabled
            true
        } catch (_: Exception) {
            select(shopDocked)
            false
        }
    }

    private fun dockIsClear(): Boolean {
        val panel = overlay ?: return false
        if (!shopDocked || !panel.isAttachedToWindow || !panel.isShown || panel.isLayoutRequested) return false
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (windowManager ?: return false).defaultDisplay.getRealMetrics(metrics)
        val pos = IntArray(2)
        panel.getLocationOnScreen(pos)
        return ShopReadOnlyProbe.clearOfShopAndHud(metrics.widthPixels, metrics.heightPixels,
            pos[0], pos[1], panel.width, panel.height)
    }

    private fun checkShopOnly(continuous: Boolean = false) {
        stopAuto("仅检查，已取消自动试购")
        recordAgentDiagnostic(AgentDiagnosticEvent.Category.CAPTURE, AgentDiagnosticEvent.Outcome.STARTED,
            if (continuous) "shop_series_pressed" else "shop_check_pressed")
        val gate = trial
        val session = captureSessionId
        val message = shopStatus(gate) // also cancels a prior confirmation
        if (!recognitionEnabled || boardCalibrationActive || shopCalibrationActive ||
            session == null || !gate.canCollectQuote() || pendingTrial != null ||
            trialDispatchInFlight != null || !ChessCoachAccessibilityService.isTargetGameForeground() ||
            !ChessCoachAccessibilityService.isConnected()) {
            trialNotice(message, "shop_check_feedback", checkOnly = true)
            return
        }
        // A burst is a single request. Never push the capture deadline back with each press.
        if (probeRequest != null) return
        invalidateTrialContext()
        LatestAgentFrameStore.clear()
        if (!setShopDocked(true)) {
            trialNotice("面板未能移开，已取消检查", "shop_dock_failed", true)
            return
        }
        val startTime = SystemClock.elapsedRealtime()
        val request = ProbeRequest(gate, gate.generation(), session, startTime, ShopProbeSeries.start(startTime,continuous))
        probeRequest = request
        trialNotice("面板已收起，请保持商店打开", "shop_probe_requested", true)
        // Check the actual on-screen rectangle, not just the requested gravity.
        // Leave time for the compositor to replace the previous secure layer.
        fun awaitDock() {
            if (!probeActive(request)) return
            val now = SystemClock.elapsedRealtime()
            if (dockIsClear()) {
                request.clearAfter = now + 120L
                recordAgentDiagnostic(AgentDiagnosticEvent.Category.CAPTURE,
                    AgentDiagnosticEvent.Outcome.SUCCEEDED, "shop_dock_clear")
            } else if (now - request.at < 900L) {
                mainHandler.postDelayed({ awaitDock() }, 80L)
            } else {
                probeRequest = null
                trialNotice("面板仍可能遮挡，已取消检查", "shop_dock_blocked", true)
            }
        }
        mainHandler.postDelayed({ awaitDock() }, 150L)
        expireProbe(request)
    }

    private fun expireProbe(req: ProbeRequest) {
        mainHandler.postDelayed({
            if (probeRequest === req) {
                probeRequest = null
                if (trial === req.gate && trial.generation() == req.generation)
                    trialNotice("未及时收到可用画面", "shop_probe_timeout", true)
            }
        }, req.series.remainingForPair(req.at,SystemClock.elapsedRealtime()))
    }

    private fun probeActive(req: ProbeRequest): Boolean =
        probeRequest === req && trial === req.gate && trial.generation() == req.generation &&
            recognitionEnabled && !serviceDestroyed && overlayEnabled && !overlayCollapsed &&
            !shopCalibrationActive && !boardCalibrationActive && captureSessionId == req.session

    private suspend fun readShopOnly(req: ProbeRequest, frame: CapturedBitmap, captured: Long,
                                     build: String, frameId: String): ShopReadOnlyProbe.Feedback {
        val image = frame.bitmap
        val reader = ShopReadOnlyProbe
        val calibration = ShopRegionCalibrationSecureStore.load(this)
            ?: return ShopReadOnlyProbe.Feedback("请先校准商店", "shop_probe_no_calibration")
        val boxes = reader.crops(calibration, build, image.width, image.height)
        if (boxes.isEmpty()) return ShopReadOnlyProbe.Feedback("局部读取不适配当前画面或校准", "shop_probe_layout")
        val quality = ShopSlotVisualQuality.inspect(image.width,image.height,calibration) { x,y -> image.getPixel(x,y) }
        if (!quality.allSlotsRendered)
            return ShopReadOnlyProbe.Feedback("商店画面不完整，请移开面板", "shop_probe_unrendered")
        val engine = paddleOcrEngine
        val catalog = championCatalog
        if (engine == null || !engine.isReady || catalog == null)
            return ShopReadOnlyProbe.Feedback("识别引擎或目录未就绪", "shop_probe_not_ready")
        val readings = mutableListOf<Pair<String,Float>?>()
        for (box in boxes) {
            if (!probeActive(req) || !ChessCoachAccessibilityService.isConnected() ||
                req.series.remainingForPair(req.at,SystemClock.elapsedRealtime()) <= 0L ||
                !reader.mayStart(req.at,captured,SystemClock.elapsedRealtime())) break
            readings.add(engine.recognizeLineBounds(image,box.left,box.top,box.right,box.bottom))
        }
        if (readings.size < 2) return reader.summarize(catalog, readings)
        fun budget() = probeActive(req) && ChessCoachAccessibilityService.isConnected() &&
            req.series.remainingForPair(req.at,SystemClock.elapsedRealtime()) > 0L &&
            reader.mayStart(req.at,captured,SystemClock.elapsedRealtime())
        val retries = mutableListOf<Pair<String,Float>?>()
        for (box in reader.priceRetries(boxes[1], image.width, image.height, readings[1])) {
            if (!budget()) break
            retries.add(engine.recognizeLineBounds(image,box.left,box.top,box.right,box.bottom))
        }
        val base = reader.summarize(catalog,readings,retries)
        val priceCode = when {
            ShopTrialPriceReader.fromCrop(readings[1]) != null -> "direct"
            retries.isEmpty() -> "skipped"
            else -> retries.joinToString("") { if (ShopTrialPriceReader.fromCrop(it) != null) "y" else "n" }
        }
        // Same bitmap, read-only. An optional HUD failure must not discard the shop result.
        val (goldCode, balance) = try {
            if (budget() && SystemClock.elapsedRealtime() - captured < 900L)
                probeGold(frame,engine,frameId,::budget) else "skipped" to null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) { "error" to null }
        val feedback = base.copy(detail = "probe_price_${priceCode}_gold_${goldCode}")
        if (balance == null || base.row.size != 5 || base.firstPrice == null) return feedback

        // Read every other price from this bitmap; keep missing values null.
        // Try the phone's observed right shift first, then retry only missing slots.
        val digits = MutableList<Int?>(5) { null }
        digits[0] = base.firstPrice
        for (shifted in listOf(true,false)) {
            for (i in 1..4) {
                if (digits[i] != null) continue
                if (!budget() || SystemClock.elapsedRealtime()-captured >= 1050L) break
                val box = ShopProbePair.extraPriceBox(i,image.width,image.height,shifted)
                digits[i] = ShopTrialPriceReader.fromCrop(engine.recognizeLineBounds(
                    image,box.left,box.top,box.right,box.bottom))
            }
        }
        // Only after a complete real shop row and independent HUD/price reads.
        // The open-store badge is separate from the closed-store layout. Never
        // use a previous round or the catalogue to fill an unreadable badge.
        val roundBox = reader.roundBox(calibration,build,image.width,image.height)
        val roundReading = if (roundBox != null && budget()) {
            engine.recognizeLineBounds(image,roundBox.left,roundBox.top,roundBox.right,roundBox.bottom)
        } else null
        val round = reader.readRound(roundReading)
        val roundCode = if (round != null) "read" else if (roundBox == null || !budget()) "skipped" else "unknown"
        return feedback.copy(detail = feedback.detail + "_round_" + roundCode,
            sample = ShopProbePair.Sample(req.session,calibration.calibrationId,
                build,image.width,image.height,frameId,captured,base.row,digits.toList(),balance,round))
    }

    private suspend fun probeGold(frame: CapturedBitmap, engine: PaddleOcrEngine, frameId: String,
                                  budget: () -> Boolean): Pair<String, Int?> {
        val image = frame.bitmap
        val w = image.width
        val h = image.height
        val argb = frame.takePixels()
        val pixels = MobileHudEvidence.scan(frameId,w,h,argb) ?: return "unsupported" to null
        val amount = pixels.gold ?: return "pixels_missing" to null
        val lines = mutableListOf<OcrLine>()
        for (field in listOf(MobileHudCrop.Field.PURCHASE,MobileHudCrop.Field.GOLD)) {
            if (!budget()) return "skipped" to null
            val box = MobileHudCrop.forField(field,w,h,
                if (field == MobileHudCrop.Field.GOLD) amount else 1) ?: return "unsupported" to null
            val pair = engine.recognizeLine(image,box) ?: continue
            lines.add(OcrLine(pair.first,box.left,box.top,box.right,box.bottom,pair.second))
        }
        val status = ShopReadOnlyProbe.goldStatus(pixels,lines)
        return status to amount.takeIf { status == "agree" }
    }

    private fun finishProbe(req: ProbeRequest, captured: Long, result: ShopReadOnlyProbe.Feedback) {
        mainHandler.post {
            if (probeRequest !== req) return@post
            if (!probeActive(req)) {
                probeRequest = null
                return@post
            }
            fun finish(message: String, code: String) {
                if (probeRequest !== req) return
                probeRequest = null
                trialNotice(message, code, true)
            }
            val foreground = ChessCoachAccessibilityService.isTargetGameForeground()
            val now = SystemClock.elapsedRealtime()
            if (!dockIsClear()) return@post finish("面板位置变化，结果已丢弃", "shop_dock_changed")
            if (!foreground || !ChessCoachAccessibilityService.isConnected())
                return@post finish("游戏已离开前台或无障碍断开", "shop_probe_background")
            if (req.series.remainingForPair(req.at,now) <= 0L || !ShopReadOnlyProbe.fresh(req.at,captured,now))
                return@post finish("局部读取超时，结果已丢弃", "shop_probe_stale")
            fun diagnostic(code: String, age: Long? = null) {
                recordAgentDiagnostic(AgentDiagnosticEvent.Category.OBSERVATION,
                    AgentDiagnosticEvent.Outcome.UNKNOWN, code, age)
            }
            diagnostic("shop_probe_duration", now-captured)
            result.detail?.let { diagnostic(it) }
            val sample = result.sample
            val first = req.first
            if (sample == null) {
                if (first != null) diagnostic("shop_pair_incomplete")
                val prefix = if (first == null) "" else "复核未完成 · "
                val message = if (result.row.size == 5) "五格名称已读，余额未确认" else result.message
                return@post finish(prefix + message, result.code)
            }
            diagnostic(result.code)
            val mask = sample.digits.mapIndexed { i, digit ->
                when { digit == null -> "n"; digit == sample.row[i].cost -> "e"; else -> "c" }
            }.joinToString("")
            diagnostic("shop_prices_$mask")
            if (!sample.valid()) return@post finish("标价或识别信息冲突，未确认", "shop_pair_invalid")
            if (first == null) {
                req.first = sample
                trialNotice("已读五格，正在核对第二帧", "shop_pair_first", true)
                // Release exactly one more capture only after this frame has completed.
                // Do not extend the request deadline or reuse a cached image.
                req.clearAfter = SystemClock.elapsedRealtime()
                req.claimed.set(false)
                return@post
            }
            val pair = ShopProbePair.compare(first,sample,SystemClock.elapsedRealtime())
            val message = when (pair.outcome) {
                ShopProbePair.Outcome.COMPLETE, ShopProbePair.Outcome.PARTIAL -> {
                    val firstName = championCatalog?.entries?.singleOrNull {
                        it.id == sample.row.first().championId
                    }?.name ?: return@post finish("名称无法核实", "shop_pair_invalid")
                    "回合 ${sample.round} · 两帧同名 5/5 · 标价 ${pair.confirmed}/5\n首格 $firstName ${sample.digits[0]} 金币 · 余额 ${sample.balance}"
                }
                ShopProbePair.Outcome.ROUND_UNKNOWN -> "回合未读清，两帧未确认"
                ShopProbePair.Outcome.ROUND_CHANGED -> "两帧回合不同，未确认"
                ShopProbePair.Outcome.ROW -> "两帧棋子不同，未确认"
                ShopProbePair.Outcome.BALANCE -> "两帧金币不同，未确认"
                ShopProbePair.Outcome.TIMING -> "两帧时间不符合要求，未确认"
                else -> "校准或采集信息变化，未确认"
            }
            val code = "shop_pair_${pair.outcome.name.lowercase(Locale.ROOT)}_${pair.confirmed}"
            diagnostic("shop_pair_ms_${(SystemClock.elapsedRealtime()-req.at).coerceIn(0L,6000L)}")
            val next = req.series.next(pair.outcome, SystemClock.elapsedRealtime())
            if (next != null) {
                diagnostic(code)
                trialNotice("连检 ${req.series.pairNumber}/${req.series.maxPairs} · 已核对，等待下一组", "shop_series_next", true)
                val at = SystemClock.elapsedRealtime()
                val followup = ProbeRequest(req.gate,req.generation,req.session,at,next)
                followup.clearAfter = at + 150L
                probeRequest = followup
                expireProbe(followup)
                return@post
            }
            finish(if (req.series.maxPairs > 1) "连检 ${req.series.pairNumber}/${req.series.maxPairs} · $message" else message, code)
        }
    }

    private fun selectedToken() = getSharedPreferences("coach_settings", MODE_PRIVATE)
        .getString(ShopTrial.TARGET_KEY, null)

    private fun visibleTarget(item: ShopTrial.Offer): Boolean {
        val panel = overlay ?: return false
        if (!panel.isAttachedToWindow || !panel.isShown) return false
        val metrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val xy = IntArray(2)
        panel.getLocationOnScreen(xy)
        return TrialWindowSafety.clearOfPanel(item.x, item.y, item.aspect,
            metrics.widthPixels, metrics.heightPixels, xy[0], xy[1], panel.width, panel.height, dp(10)) &&
            ChessCoachAccessibilityService.isTargetPointClear(item.x, item.y)
    }

    @Volatile private var autoOnce: AutoShopOnce? = null
    private var autoButton: Button? = null

    private fun autoReady(): Boolean =
        !serviceDestroyed && recognitionEnabled && overlayEnabled && !overlayCollapsed &&
            !shopDocked && probeRequest == null && !boardCalibrationActive && !shopCalibrationActive &&
            trialDispatchInFlight == null && pendingTrial == null &&
            ChessCoachAccessibilityService.isConnected() &&
            ChessCoachAccessibilityService.isTargetGameForeground() &&
            !ChessCoachAccessibilityService.isAutomationEnabled()

    private fun stopAuto(message: String) {
        val request = autoOnce ?: return
        autoOnce = null
        request.cancel()
        mainHandler.removeCallbacks(autoWatch)
        autoButton?.text = "长按开启 · 五格自动买一次（30 秒）"
        if (trial === request.gate && !serviceDestroyed) trialNotice(message, "shop_auto_stop")
    }

    private val autoWatch: Runnable = object : Runnable {
        override fun run() {
            val request = autoOnce ?: return
            if (!request.current(trial, captureSessionId, selectedToken(), SystemClock.elapsedRealtime()) ||
                !autoReady()) return stopAuto("自动试购已停止，未点击")
            autoButton?.text = "停止自动试购 · ${request.target.name} · ${request.target.cost} 金币"
            mainHandler.postDelayed(this, 350L)
        }
    }

    private fun startAuto() {
        if (autoOnce != null) return stopAuto("已取消自动试购")
        val token = selectedToken()
        val target = championCatalog?.entries?.singleOrNull { it.id == token?.substringBefore('|') }
        val session = captureSessionId
        if (token == null || target == null || session == null || !autoReady())
            return trialNotice("请先选择目标，开启识别并保持游戏前台", "shop_auto_blocked")
        autoOnce = AutoShopOnce.start(trial, session, token, target, SystemClock.elapsedRealtime())
            ?: return trialNotice("本轮已锁定或目标无效", "shop_auto_blocked")
        trialNotice("30 秒内只买一次 ${target.name}，最多 ${target.cost} 金币。点停止可取消", "shop_auto_start")
        autoWatch.run()
    }

    private fun onAutoFrame(request: AutoShopOnce) {
        if (autoOnce !== request) return
        if (!autoReady()) return stopAuto("自动试购条件变化，已停止")
        val gate = request.gate
        val sample = gate.latestSample
        val clear = sample != null && gate.matchesTarget(sample.offer, request.token, request.target) &&
            visibleTarget(sample.offer) && LatestAgentFrameStore.isCurrent(sample.frame, request.session)
        when (request.evaluate(trial, captureSessionId, selectedToken(), SystemClock.elapsedRealtime(), sample, clear)) {
            AutoShopOnce.State.SEARCH -> Unit
            AutoShopOnce.State.VERIFY -> trialNotice("第${(sample?.offer?.slot ?: 0) + 1}格等待新画面复核，点停止可取消", "shop_auto_verify")
            AutoShopOnce.State.STOP -> stopAuto("报价失效、余额不足或目标被遮挡，已停止")
            AutoShopOnce.State.SEND -> {
                autoOnce = null
                mainHandler.removeCallbacks(autoWatch)
                autoButton?.text = "五格自动试购已锁定"
                dispatchTrial(gate, sample ?: return, request.token, request)
            }
        }
    }

    private fun tryShopOnce() {
        if (autoOnce != null) return stopAuto("自动已取消，请重新手动核对")
        probeRequest = null
        val gate = trial
        val sample = gate.latestSample
        recordAgentDiagnostic(AgentDiagnosticEvent.Category.CAPTURE, AgentDiagnosticEvent.Outcome.STARTED, "shop_trial_pressed")
        fun notice(message: String, code: String = "shop_trial_feedback") = trialNotice(message, code)
        if (trialDispatchInFlight != null || pendingTrial != null)
            return notice("上一次试购仍在等待结果，禁止重复点击")
        val token = selectedToken()
        val target = championCatalog?.entries?.singleOrNull { it.id == token?.substringBefore('|') }
        fun active(): Boolean = sample != null && token == selectedToken() && trial === gate && gate.latestSample === sample &&
            LatestAgentFrameStore.isCurrent(sample.frame, sample.offer.session) &&
            !serviceDestroyed && recognitionEnabled && overlayEnabled && !overlayCollapsed &&
            !boardCalibrationActive && !shopCalibrationActive && captureSessionId == sample.offer.session &&
            gate.valid(sample, SystemClock.elapsedRealtime()) &&
            ChessCoachAccessibilityService.isTargetGameForeground()
        when (gate.pressTarget(sample?.takeIf { it.offer.slot == 0 && active() }, SystemClock.elapsedRealtime(), token, target)) {
            ShopTrial.Decision.BLOCKED -> return notice(if (target == null) "请先在助手主页选择首格试购目标" else if (sample != null && !gate.matchesTarget(sample.offer, token, target)) "首格与所选目标不符，未点击" else shopStatus(gate).takeUnless { it.startsWith("第一格") } ?: "画面或报价失效，未点击", "shop_trial_blocked")
            ShopTrial.Decision.LOCKED -> return notice("本轮试购已锁定，暂停再开启才能重试")
            ShopTrial.Decision.WAIT -> return notice("请等待新画面后再次确认", "shop_trial_wait")
            ShopTrial.Decision.REVIEW -> {
                val item = sample?.offer ?: return
                return notice("第一格 ${item.name}，花费 ${item.cost} 金币。6 秒内再按一次试购", "shop_trial_review")
            }
            ShopTrial.Decision.SEND -> showTrialStatus()
        }
        dispatchTrial(gate, sample ?: return, token ?: return, null)
    }

    private fun dispatchTrial(gate: ShopTrial, sample: ShopTrial.Sample, token: String, auto: AutoShopOnce?) {
        val item = sample.offer
        fun notice(message: String) = trialNotice(message, "shop_trial_feedback")
        fun active(): Boolean = token == selectedToken() && trial === gate && gate.latestSample === sample &&
            LatestAgentFrameStore.isCurrent(sample.frame, item.session) &&
            !serviceDestroyed && recognitionEnabled && overlayEnabled && !overlayCollapsed &&
            !boardCalibrationActive && !shopCalibrationActive && captureSessionId == item.session &&
            gate.valid(sample, SystemClock.elapsedRealtime()) &&
            ChessCoachAccessibilityService.isTargetGameForeground()
        if (!active() || !visibleTarget(item) || ChessCoachAccessibilityService.isAutomationEnabled())
            return notice("目标被遮挡、画面变化或执行器忙，已停止")
        val dispatch = ShopTrial.Dispatch(gate, sample, token, SystemClock.elapsedRealtime())
        fun sameContext() = dispatch.current(trial, captureSessionId, selectedToken()) &&
            !serviceDestroyed && recognitionEnabled
        trialDispatchInFlight = dispatch
        ChessCoachAccessibilityService.setAutomationEnabled(true)
        val timeout = Runnable {
            if (trialDispatchInFlight === dispatch) {
                trialDispatchInFlight = null
                ChessCoachAccessibilityService.setAutomationEnabled(false)
                if (sameContext()) notice("手势回调超时，结果未知，不重试")
            }
        }
        mainHandler.postDelayed(timeout, ShopTrial.Dispatch.TIMEOUT_MS)
        ChessCoachAccessibilityService.tap(item.x, item.y,
            canDispatch = { trialDispatchInFlight === dispatch && active() && visibleTarget(item) &&
                dispatch.withinDeadline(SystemClock.elapsedRealtime()) &&
                (auto == null || auto.current(trial, captureSessionId, selectedToken(), SystemClock.elapsedRealtime())) &&
                gate.valid(sample, SystemClock.elapsedRealtime()) && gate.latestSample === sample }) { result ->
            if (trialDispatchInFlight !== dispatch) return@tap
            trialDispatchInFlight = null
            mainHandler.removeCallbacks(timeout)
            ChessCoachAccessibilityService.setAutomationEnabled(false)
            if (!sameContext()) return@tap
            val completedAt = SystemClock.elapsedRealtime()
            if (!dispatch.withinDeadline(completedAt)) {
                notice("手势回调超时，结果未知，不重试")
                return@tap
            }
            if (!ChessCoachAccessibilityService.isTargetGameForeground()) {
                notice("试购期间对局或识别状态变化，结果未知")
                return@tap
            }
            if (!result.completedByAndroid) notice("未确认点击完成，不重试")
            else {
                val awaiting = ShopTrial.Pending(sample, completedAt, dispatch)
                pendingTrial = awaiting
                notice("点击完成，等待同回合金币变化，不重复点击")
                mainHandler.postDelayed({
                    if (pendingTrial === awaiting) {
                        pendingTrial = null
                        if (!sameContext()) return@postDelayed
                        if (awaiting.expectedDebitSeen) {
                            log("SHOP_TRIAL_BENCH state=${awaiting.lastBenchChange.name}; diagnostic_only=true; identity_unverified=true")
                            notice("曾读到与价格一致的扣减，后续证据不足，结果未知")
                        } else notice("未及时读到金币，购买结果未知")
                    }
                }, 5000L)
            }
        }
    }

    private var overlay: LinearLayout? = null
    private var overlayText: TextView? = null
    private var compactBadge: TextView? = null
    private var shopCalibrationOverlay: ShopCalibrationOverlay? = null
    private var boardGeometryCalibrationOverlay: BoardGeometryCalibrationOverlay? = null
    private var boardEmptyAppearanceCalibrationOverlay: BoardEmptyAppearanceCalibrationOverlay? = null
    private var unitGroundPointCalibrationOverlay: UnitGroundPointCalibrationOverlay? = null
    @Volatile private var shopCalibrationActive = false
    @Volatile private var boardCalibrationActive = false
    @Volatile private var lastShopQualityDiagnosticReason: String? = null
    @Volatile private var lastShopAnalysisDiagnosticReason: String? = null
    @Volatile private var lastShopCoverage: String? = null
    @Volatile private var lastTrialPriceStatus: String? = null
    @Volatile private var lastHudAvailability: String? = null
    @Volatile private var lastBoardScanDiagnosticReason: String? = null
    @Volatile private var overlayCollapsed = false
    @Volatile private var lastOverlayMessage = "教练已启动，等待游戏画面"
    private var overlayParams: WindowManager.LayoutParams? = null
    @Volatile private var overlayEnabled = false
    @Volatile private var recognitionEnabled = false
    @Volatile private var serviceDestroyed = false
    private var windowManager: WindowManager? = null
    private val overlayRenderQueued = AtomicBoolean(false)

    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private val mainHandler = Handler(android.os.Looper.getMainLooper())
    @Volatile private var lastAccessibilityConnected: Boolean? = null
    private val accessibilityHealthPoll = object : Runnable {
        override fun run() {
            if (serviceDestroyed) return
            val connected = ChessCoachAccessibilityService.isConnected()
            if (lastAccessibilityConnected != connected) {
                lastAccessibilityConnected = connected
                recordAgentDiagnostic(
                    AgentDiagnosticEvent.Category.LIFECYCLE,
                    if (connected) AgentDiagnosticEvent.Outcome.SUCCEEDED else AgentDiagnosticEvent.Outcome.STOPPED,
                    if (connected) "accessibility_service_connected" else "accessibility_service_disconnected"
                )
                if (!connected) {
                    // Never leave a stale opt-in armed after the system drops the bridge.
                    ChessCoachAccessibilityService.setAutomationEnabled(false)
                    if (projection != null) updateNotification("无障碍服务已断开 · 自动操作已暂停")
                } else if (projection != null) {
                    updateNotification(if (recognitionEnabled) "识别运行中 · 无障碍已连接" else "识别已暂停 · 无障碍已连接")
                }
            }
            mainHandler.postDelayed(this, 2_500L)
        }
    }

    private val recognizer by lazy {
        TextRecognition.getClient(
            ChineseTextRecognizerOptions.Builder().build()
        )
    }

    private val ocrBusy = AtomicBoolean(false)
    // One gate serializes late OCR publication with user pause and capture teardown.
    private val agentFramePublicationGate = AgentFramePublicationGate<CapturedAgentFrame>(
        onStateChanged = { enabled -> recognitionEnabled = enabled },
        onDisableAutomation = { ChessCoachAccessibilityService.setAutomationEnabled(false) },
        onClear = { LatestAgentFrameStore.clear() },
        onPublish = { frame -> LatestAgentFrameStore.publish(frame) }
    )
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val agentDiagnosticJournal by lazy { AgentDiagnosticJournal(filesDir) }
    @Volatile private var agentNetworkMonitor: AgentNetworkMonitor? = null
    @Volatile private var paddleOcrEngine: PaddleOcrEngine? = null
    private val frameChangeMonitor = FrameChangeMonitor()
    private val shopRowStabilityTracker = ShopRowStabilityTracker()
    private val boardUnitTemporalTracker = BoardUnitTemporalTracker()
    // Per-match temporal context; bounded and reset with this capture-service session.
    private val matchMemory = GameSessionMemory()
    private val augmentCatalog by lazy { AugmentCatalogLoader.load(assets) }
    private val championCatalog by lazy { ChampionCatalogLoader.load(assets) }
    private val visualAssetCatalog by lazy { VisualAssetCatalogLoader.load(assets) }
    private val championPortraitTemplates by lazy {
        val catalog = visualAssetCatalog
        val champions = championCatalog
        if (catalog == null || champions == null) emptyList()
        else VisualAssetCatalogLoader.loadChampionPortraitTemplates(assets, catalog, champions)
    }
    private val equipmentIconTemplates by lazy {
        visualAssetCatalog?.let { VisualAssetCatalogLoader.loadEquipmentTemplates(assets, it) }
            ?: emptyList()
    }
    private val patchBalanceCatalog by lazy { PatchBalanceCatalogLoader.load(assets) }
    @Volatile private var patchBalanceCatalogStatusLogged = false
    @Volatile private var championCatalogWarningLogged = false
    @Volatile private var visualAssetCatalogWarningLogged = false
    @Volatile private var visualTemplateStatusLogged = false
    @Volatile private var augmentCatalogWarningLogged = false
    @Volatile private var lastOcrTime = 0L
    private var frameCount = 0
    private val trialQuoteMetrics = TrialQuoteMetrics()
    private val capturePipelineMetrics = CapturePipelineMetrics()
    private data class ShopFrameAnalysis(
        val candidates: List<ShopChampionDiagnostics.Candidate>,
        val allRows: List<ShopChampionDiagnostics.RowHypothesis>,
        val candidateRows: List<ShopChampionDiagnostics.RowHypothesis>,
        val stableRow: ShopRowStabilityTracker.StableCandidate?,
        val calibration: ShopRegionCalibration?,
        val validationReason: String?,
        val evidence: FrameShopEvidence?,
        val coverage: ShopNameCoverage.Result? = null
    )
    @Volatile private var lastTrialTimingMs = 0L
    private var lastCaptureMetricsLogAt = 0L
    private var recognizerCreated = false

    private val notificationManager by lazy {
        getSystemService(NotificationManager::class.java)
    }

    override fun onCreate() {
        super.onCreate()
        recognitionEnabled = false
        getSharedPreferences("coach_settings", MODE_PRIVATE).edit()
            .putBoolean("recognition_enabled", false).apply()
        log("服务创建；对局识别默认关闭，等待用户手动开启")
        recordAgentDiagnostic(AgentDiagnosticEvent.Category.LIFECYCLE, AgentDiagnosticEvent.Outcome.STARTED, "capture_service_created")
        lastAccessibilityConnected = null
        mainHandler.post(accessibilityHealthPoll)

        try {
            agentNetworkMonitor = AgentNetworkMonitor(applicationContext) { available ->
                // Network callbacks may run on a platform thread; persist diagnostics on the IO scope.
                serviceScope.launch {
                    recordAgentDiagnostic(
                        AgentDiagnosticEvent.Category.NETWORK,
                        if (available) AgentDiagnosticEvent.Outcome.SUCCEEDED else AgentDiagnosticEvent.Outcome.STOPPED,
                        if (available) "validated_route_available" else "validated_route_unavailable"
                    )
                }
            }
        } catch (_: Exception) {
            recordAgentDiagnostic(
                AgentDiagnosticEvent.Category.NETWORK,
                AgentDiagnosticEvent.Outcome.FAILED,
                "network_monitor_start_failed"
            )
        }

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

        // Initialize official PP-OCRv6 once per service session.
        // ML Kit remains a fallback if model/native loading fails.
        serviceScope.launch {
            try {
                val engine = PaddleOcrEngine(applicationContext)
                engine.initialize()
                paddleOcrEngine = engine
                log("PP-OCRv6 初始化成功 coldLoad=${engine.coldLoadTimeMs}ms")
            } catch (e: Exception) {
                log("PP-OCRv6 初始化失败，降级使用 ML Kit：${e.message}")
            }
        }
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
        log("收到启动请求 action=${intent?.action ?: "null"} startId=$startId")
        if (intent == null) {
            log("忽略无有效授权载荷的系统服务重建请求")
            stopSelf(startId)
            return START_NOT_STICKY
        }

        when (intent.action) {
            "com.chesscoach.TOGGLE_OVERLAY" -> {
                overlayEnabled = intent.getBooleanExtra("visible", false)
                if (overlayEnabled) showOverlay("识别状态")
                else {
                    invalidateTrialContext()
                    hideOverlay()
                }
                return START_STICKY
            }
            "com.chesscoach.UPDATE_OVERLAY" -> {
                if (overlayEnabled) showOverlay(lastOverlayMessage)
                return START_STICKY
            }
            "com.chesscoach.TOGGLE_RECOGNITION" -> {
                setRecognitionEnabled(
                    intent.getBooleanExtra("enabled", false),
                    "用户手动"
                )
                if (overlayEnabled) {
                    showOverlay("识别状态")
                }
                updateNotification(if (recognitionEnabled) "对局识别已开启" else "对局识别已暂停")
                return START_STICKY
            }
        }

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

        if (projection != null && virtualDisplay != null) {
            log("忽略重复的屏幕采集授权启动请求；现有采集会话仍有效")
            return START_STICKY
        }

        try {
            shopCalibrationOverlay?.dismiss()
            shopCalibrationOverlay = null
            boardGeometryCalibrationOverlay?.dismiss()
            boardGeometryCalibrationOverlay = null
            boardEmptyAppearanceCalibrationOverlay?.dismiss()
            boardEmptyAppearanceCalibrationOverlay = null
            unitGroundPointCalibrationOverlay?.dismiss()
            unitGroundPointCalibrationOverlay = null
            shopCalibrationActive = false
            boardCalibrationActive = false
            releaseCapture(true)

            val manager = getSystemService(
                MEDIA_PROJECTION_SERVICE
            ) as MediaProjectionManager

            val newProjection = manager.getMediaProjection(
                resultCode,
                data
            )
            projection = newProjection
            val newCaptureSessionId = UUID.randomUUID().toString()
            captureSessionId = newCaptureSessionId
            LatestCapturePreview.beginCaptureSession(newCaptureSessionId)

            newProjection.registerCallback(
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        if (serviceDestroyed || captureSessionId != newCaptureSessionId) return
                        setRecognitionEnabled(false, "系统结束屏幕共享")
                        recordAgentDiagnostic(AgentDiagnosticEvent.Category.LIFECYCLE, AgentDiagnosticEvent.Outcome.STOPPED, "projection_revoked")
                        projection = null
                        releaseCapture(false)
                        showOverlay("屏幕共享已停止，请重新授权")
                        updateNotification("屏幕共享已停止")
                    }
                },
                captureHandler
            )

            val displayMetrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            val display = (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay
            @Suppress("DEPRECATION")
            display.getRealMetrics(displayMetrics)
            val density = displayMetrics.densityDpi
            val initialSize = scaledCaptureSize(displayMetrics.widthPixels, displayMetrics.heightPixels)
            captureWidth = initialSize.first
            captureHeight = initialSize.second
            log("采集初始分辨率：${captureWidth}x${captureHeight}")

            imageReader = createCaptureReader(captureWidth, captureHeight, newCaptureSessionId)
            virtualDisplay = newProjection.createVirtualDisplay(
                "ChessCoachScreen",
                captureWidth,
                captureHeight,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader?.surface,
                null,
                captureHandler
            )

            overlayEnabled = true
            overlayCollapsed = false
            getSharedPreferences("coach_settings", MODE_PRIVATE).edit().putBoolean("overlay_visible", true).apply()
            showOverlay("教练运行中\n屏幕采集已启动")
            updateNotification("屏幕采集运行中")
            registerDisplayRotationListener(density)
            log("屏幕采集启动成功")

        } catch (e: Exception) {
            log("启动异常：${e.stackTraceToString()}")
            releaseCapture(true)
            showOverlay("启动失败，请重新授权")
            updateNotification("采集启动失败")
        }

        return START_NOT_STICKY
    }

    private fun scaledCaptureSize(width: Int, height: Int): Pair<Int, Int> {
        val scale = minOf(1f, 1280f / max(width, height).toFloat())
        return Pair(max(1, (width * scale).toInt()), max(1, (height * scale).toInt()))
    }

    private fun createCaptureReader(width: Int, height: Int, sessionId: String): ImageReader {
        return ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ reader ->
                capturePipelineMetrics.recordImageCallback()
                var acquisitionFailed = false
                val image = try {
                    reader.acquireLatestImage()
                } catch (e: Exception) {
                    acquisitionFailed = true
                    capturePipelineMetrics.recordAcquireFailure()
                    log("读取画面失败：${e.message}")
                    null
                }
                if (image == null && !acquisitionFailed) {
                    capturePipelineMetrics.recordEmptyAcquisition()
                }
                if (image != null) {
                    frameCount++
                    capturePipelineMetrics.recordImageReceived(System.currentTimeMillis(), image.width, image.height)
                    if (!recognitionEnabled) {
                        capturePipelineMetrics.recordPausedDrop()
                        image.close()
                    } else if (image.width <= image.height) {
                        capturePipelineMetrics.recordPortraitDrop()
                        // 金铲铲实战画面为横屏；竖屏通常是主程序、桌面或授权页面。
                        image.close()
                        if (frameCount % 60 == 0) log("跳过竖屏画面，等待横屏游戏")
                    } else {
                        capturePipelineMetrics.recordLandscapeEligible()
                        val capturedAtEpochMs = System.currentTimeMillis()
                        val now = SystemClock.elapsedRealtime()
                        val frameTrialGate = trial
                        val frameTrialGeneration = frameTrialGate.generation()
                        val probe = probeRequest
                        val previousOcr = lastOcrTime
                        var rowExtra = false
                        val shouldRunOcr = if (probe != null) {
                            probeActive(probe) && !probe.claimed.get() && now > probe.clearAfter
                        } else isOcrDue(previousOcr, now, ocrBusy.get()) {
                            frameChangeMonitor.shouldAnalyze(image) ||
                                frameTrialGate.needsFreshFrame(now) ||
                                (pendingTrial?.let { now - it.completedAt in 0L..5000L } == true) ||
                                frameTrialGate.needsRowFrame(previousOcr, now, sessionId) { selectedToken() }
                                    .also { requested -> rowExtra = requested && previousOcr != 0L && now - previousOcr < 5000L }
                        }
                        if (shouldRunOcr && ocrBusy.compareAndSet(false, true)) {
                            val changedRegions = frameChangeMonitor.changedRegionNames()
                            if (rowExtra) trialQuoteMetrics.extraStart()
                            capturePipelineMetrics.recordOcrScheduled()
                            lastOcrTime = now
                            if (changedRegions.isNotEmpty()) log("画面关键区域发生变化，触发识别 regions=${changedRegions.joinToString(",")}")
                            processImage(
                                image, changedRegions.toSet(), capturedAtEpochMs,
                                UUID.randomUUID().toString(), now, sessionId,
                                frameTrialGate, frameTrialGeneration
                            )
                        } else {
                            capturePipelineMetrics.recordOcrSkipped()
                            image.close()
                        }
                    }
                    if (frameCount == 1) {
                        showOverlay("教练运行中\\n屏幕采集正常\\n正在检测画面…")
                        updateNotification("屏幕采集运行中")
                    }
                }
                // Log even when a callback produced no Image; otherwise empty callbacks stay invisible.
                maybeLogCaptureMetrics()
            }, captureHandler)
        }
    }

    private fun registerDisplayRotationListener(density: Int) {
        val manager = getSystemService(DISPLAY_SERVICE) as DisplayManager
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId != android.view.Display.DEFAULT_DISPLAY) return
                captureHandler?.post {
                    try {
                        val metrics = DisplayMetrics()
                        @Suppress("DEPRECATION")
                        val display = (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay
                        @Suppress("DEPRECATION")
                        display.getRealMetrics(metrics)
                        val size = scaledCaptureSize(metrics.widthPixels, metrics.heightPixels)
                        if (size.first == captureWidth && size.second == captureHeight) return@post
                        val oldReader = imageReader
                        val activeSessionId = captureSessionId ?: return@post
                        val newReader = createCaptureReader(size.first, size.second, activeSessionId)
                        virtualDisplay?.resize(size.first, size.second, density)
                        virtualDisplay?.setSurface(newReader.surface)
                        imageReader = newReader
                        captureWidth = size.first
                        captureHeight = size.second
                        lastOcrTime = 0L
                        // A resolution change breaks temporal comparability. Do not let
                        // old-layout detections or agent observations survive into the
                        // resized capture stream.
                        shopRowStabilityTracker.reset()
                        boardUnitTemporalTracker.reset()
                        frameChangeMonitor.reset()
                        LatestAgentFrameStore.clear()
                        invalidateTrialContext()
                        lastBoardScanDiagnosticReason = null
                        lastShopQualityDiagnosticReason = null
                        lastShopAnalysisDiagnosticReason = null
                        oldReader?.setOnImageAvailableListener(null, null)
                        oldReader?.close()
                        log("屏幕方向/尺寸变化，采集已适配：${captureWidth}x${captureHeight}")
                    } catch (e: Exception) {
                        log("屏幕方向适配失败：${e.message}")
                    }
                }
            }
        }
        displayListener = listener
        manager.registerDisplayListener(listener, captureHandler)
    }

    /**
     * A 2x bitmap needs roughly four times the pixel memory. Avoid allocating it
     * when the managed heap has little headroom; OCR can still run on the source frame.
     */
    private fun createUpscaledBitmapIfMemorySafe(source: Bitmap): Bitmap? {
        val runtime = Runtime.getRuntime()
        val used = runtime.totalMemory() - runtime.freeMemory()
        val available = (runtime.maxMemory() - used).coerceAtLeast(0L)
        val requiredHeadroom = 64L * 1024L * 1024L
        if (available < requiredHeadroom) {
            log("MEMORY_GUARD skip_upscale availableMb=${available / (1024L * 1024L)}")
            return null
        }
        return try {
            Bitmap.createScaledBitmap(source, source.width * 2, source.height * 2, true)
        } catch (error: OutOfMemoryError) {
            log("MEMORY_GUARD upscale_oom")
            null
        }
    }

    private fun processImage(
        image: Image,
        frameChangedRegions: Set<String>,
        capturedAtEpochMs: Long,
        captureFrameId: String,
        capturedAtElapsedMs: Long,
        frameCaptureSessionId: String,
        frameTrialGate: ShopTrial,
        frameTrialGeneration: Long
    ) {
        val bitmapStartedAt = SystemClock.elapsedRealtime()
        val captured = try {
            imageToSmallBitmap(image)
        } catch (e: Exception) {
            log("图片转换失败：${e.message}")
            null
        } finally {
            image.close()
        }

        if (captured == null) {
            capturePipelineMetrics.recordBitmapFailure()
            ocrBusy.set(false)
            return
        }

        capturePipelineMetrics.recordBitmapConverted(
            SystemClock.elapsedRealtime() - bitmapStartedAt, captured.alphaReadback
        )
        val sourceBitmap = captured.bitmap
        serviceScope.launch {
            var enlargedBitmap: Bitmap? = null
            var ocrStartedAtElapsedMs: Long? = null
            var ocrMetricsRecorded = false
            try {
                // Recognition is explicitly started by the user while in a match. Do not
                // make OCR depend on AccessibilityService: some devices disconnect it or
                // the user intentionally leaves it disabled. If the service is connected
                // and positively reports another foreground app, fail closed. When its
                // state is unavailable, allow local OCR under the user's active capture
                // consent; AgentFramePublicationGate still independently rejects cloud
                // publication unless foreground can be verified as the target game.
                val initialForegroundStatus = ChessCoachAccessibilityService.foregroundStatusCode()
                if (initialForegroundStatus != "target_game_foreground") {
                    val interrupted = probeRequest
                    if (interrupted != null && interrupted.gate === frameTrialGate &&
                        interrupted.generation == frameTrialGeneration && interrupted.session == frameCaptureSessionId) {
                        mainHandler.post {
                            if (probeRequest === interrupted) {
                                probeRequest = null
                                trialNotice("未确认游戏前台，复核中止", "shop_pair_background", true)
                            }
                        }
                    }
                }
                if (initialForegroundStatus != "target_game_foreground") {
                    autoOnce?.let { request ->
                        if (request.gate === frameTrialGate && frameTrialGate.generation() == frameTrialGeneration)
                            mainHandler.post { if (autoOnce === request) stopAuto("游戏前台未确认，已停止") }
                    }
                }
                if (!RecognitionForegroundPolicy.shouldRunLocalOcr(initialForegroundStatus)) {
                    frameTrialGate.publish(null, frameTrialGeneration)
                    if (!serviceDestroyed) mainHandler.post(refreshQuoteHint)
                    LatestAgentFrameStore.clear()
                    boardUnitTemporalTracker.reset()
                    shopRowStabilityTracker.reset()
                    frameChangeMonitor.reset()
                    recordAgentDiagnostic(
                        AgentDiagnosticEvent.Category.OBSERVATION,
                        AgentDiagnosticEvent.Outcome.REJECTED,
                        initialForegroundStatus
                    )
                    log("OBSERVATION_SKIPPED reason=$initialForegroundStatus")
                    return@launch
                }
                if (shopCalibrationActive) {
                    frameTrialGate.publish(null, frameTrialGeneration)
                    if (!serviceDestroyed) mainHandler.post(refreshQuoteHint)
                    LatestAgentFrameStore.clear()
                    boardUnitTemporalTracker.reset()
                    shopRowStabilityTracker.reset()
                    frameChangeMonitor.reset()
                    log("OBSERVATION_SKIPPED reason=shop_calibration_overlay_active")
                    return@launch
                }
                if (boardCalibrationActive) {
                    frameTrialGate.publish(null, frameTrialGeneration)
                    if (!serviceDestroyed) mainHandler.post(refreshQuoteHint)
                    LatestAgentFrameStore.clear()
                    boardUnitTemporalTracker.reset()
                    shopRowStabilityTracker.reset()
                    frameChangeMonitor.reset()
                    log("OBSERVATION_SKIPPED reason=board_calibration_overlay_active")
                    return@launch
                }
                if (initialForegroundStatus != "target_game_foreground") {
                    log("OCR_FOREGROUND_FALLBACK status=$initialForegroundStatus; manual_capture_consent=true")
                }

                val boardGameBuild = try {
                    @Suppress("DEPRECATION")
                    packageManager.getPackageInfo(
                        ChessCoachAccessibilityService.TARGET_GAME_PACKAGE, 0
                    ).versionName.orEmpty()
                } catch (_: Exception) { "" }
                // At most two new bitmaps per check. A foreground loss ends this request.
                // No result from this branch reaches the publication gate or trial candidates.
                val req = probeRequest
                if (req != null && req.gate === frameTrialGate && req.generation == frameTrialGeneration &&
                    req.session == frameCaptureSessionId && probeActive(req) &&
                    initialForegroundStatus == "target_game_foreground" && capturedAtElapsedMs > req.clearAfter &&
                    req.claimed.compareAndSet(false,true)) {
                    val result = try {
                        readShopOnly(req, captured, capturedAtElapsedMs, boardGameBuild, captureFrameId)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        ShopReadOnlyProbe.Feedback("局部读取失败", "shop_probe_error")
                    }
                    finishProbe(req, capturedAtElapsedMs, result)
                    return@launch
                }
                // Never start a full-frame inference while a local pair is queued or
                // awaiting its main-thread callback. It would consume the next frame's budget.
                if (req != null || probeRequest != null) return@launch
                fun fullFrameAbortReason(): String? = LiveOcrBudget.fullFrameAbortReason(capturedAtElapsedMs,
                    SystemClock.elapsedRealtime(), recognitionEnabled && !serviceDestroyed && probeRequest == null &&
                        !boardCalibrationActive && !shopCalibrationActive && trial === frameTrialGate &&
                        frameTrialGate.generation() == frameTrialGeneration && CaptureSessionPolicy.isCurrent(frameCaptureSessionId, captureSessionId))
                fun checkFullFrameWork(checkpoint: String) {
                    fullFrameAbortReason()?.let { throw com.paddle.ocr.engine.OcrWorkAborted(it, checkpoint) }
                }
                if (projection != null &&
                    CaptureSessionPolicy.isCurrent(frameCaptureSessionId, captureSessionId) &&
                    initialForegroundStatus == "target_game_foreground" && boardGameBuild.isNotBlank()
                ) {
                    LatestCapturePreview.updateIfDue(
                        sourceBitmap, capturedAtElapsedMs, captureFrameId,
                        frameCaptureSessionId, boardGameBuild
                    )
                }
                // Leave preview/calibration and the isolated local probe untouched.
                // Expired ordinary frames cannot publish, so do not spend their
                // remaining time on HUD or board analysis before the OCR guard.
                checkFullFrameWork("before_local_vision")
                var hudPixels: MobileHudEvidence? = null
                var trialBench: TrialBenchEvidence.Snapshot? = null
                try {
                    val boardFrameTrusted =
                        initialForegroundStatus == "target_game_foreground" &&
                            CaptureSessionPolicy.isCurrent(frameCaptureSessionId, captureSessionId) &&
                            boardGameBuild.isNotBlank()
                    // Keep this local analysis available during an accessibility
                    // disconnect. The separate publication gate still checks focus.
                    val pixels = captured.takePixels()
                    hudPixels = MobileHudEvidence.scan(
                        captureFrameId, sourceBitmap.width, sourceBitmap.height, pixels
                    )
                    if (boardFrameTrusted) {
                    checkFullFrameWork("before_board_vision")
                    // Reuse this exact MediaProjection frame and pixel buffer for unit
                    // detection, calibrated ground-point mapping, and the 37-cell scan.
                    // The resulting occupancy remains diagnostic-only.
                    val boardGeometry = if (boardGameBuild.isNotBlank()) {
                        BoardGridGeometrySecureStore.load(
                            this@CaptureService, sourceBitmap.width, sourceBitmap.height, boardGameBuild
                        )
                    } else null
                    val emptyAppearance = boardGeometry?.let { geometry ->
                        BoardCellEmptyAppearanceSecureStore.load(
                            this@CaptureService, sourceBitmap.width, sourceBitmap.height,
                            boardGameBuild, geometry
                        )
                    }
                    checkFullFrameWork("before_board_detection")
                    val rawCandidates = BoardUnitVision.detect(
                        sourceBitmap.width, sourceBitmap.height, pixels
                    )
                    checkFullFrameWork("before_board_tracking")
                    val stableCandidates = boardUnitTemporalTracker.observe(
                        rawCandidates, capturedAtElapsedMs, captureFrameId, boardGameBuild,
                        sessionId = frameCaptureSessionId
                    )
                    val candidates = stableCandidates.map { it.candidate }
                    val unitGroundProfile = if (boardGeometry != null && boardGameBuild.isNotBlank()) {
                        UnitGroundPointProfileSecureStore.load(
                            this@CaptureService, sourceBitmap.width, sourceBitmap.height,
                            boardGameBuild, boardGeometry
                        )
                    } else null
                    val positiveEvidenceResult = if (boardGeometry != null && unitGroundProfile != null) {
                        BoardUnitPositiveEvidenceAssembler.assemble(
                            frameId = captureFrameId,
                            width = sourceBitmap.width,
                            height = sourceBitmap.height,
                            gameBuild = boardGameBuild,
                            stableCandidates = stableCandidates,
                            profile = unitGroundProfile,
                            geometry = boardGeometry
                        )
                    } else null
                    val positiveEvidence = positiveEvidenceResult?.evidence.orEmpty()
                    if (positiveEvidenceResult != null) {
                        log(
                            "BOARD_UNIT_POSITIVE frame=$captureFrameId evidence=${positiveEvidence.size} " +
                                "rejected=${positiveEvidenceResult.rejectedCandidates} " +
                                "cellCollisions=${positiveEvidenceResult.ambiguousCellCollisions} " +
                                "reason=${positiveEvidenceResult.reason}"
                        )
                    }
                    checkFullFrameWork("before_board_scan")
                    val boardScan = if (boardGeometry != null && emptyAppearance != null) {
                        BoardCellScanPipeline.scan(
                            frameId = captureFrameId,
                            width = sourceBitmap.width,
                            height = sourceBitmap.height,
                            gameBuild = boardGameBuild,
                            argb = pixels,
                            geometry = boardGeometry,
                            emptyProfile = emptyAppearance,
                            positiveEvidence = positiveEvidence
                        )
                    } else null
                    // Only collect this optional comparison around an explicit trial.
                    // Even complete bench coverage is still local occupancy, not identity.
                    if (boardScan != null && boardGeometry != null && emptyAppearance != null &&
                        unitGroundProfile != null &&
                        (frameTrialGate.needsFreshFrame(capturedAtElapsedMs) || pendingTrial != null)) {
                        trialBench = TrialBenchEvidence.Snapshot.fromScan(
                            TrialBenchEvidence.Context(boardGeometry, emptyAppearance.calibrationFrameId,
                                unitGroundProfile, sourceBitmap.width, sourceBitmap.height, boardGameBuild),
                            captureFrameId, capturedAtElapsedMs, boardScan.cells)
                    }
                    val boardScanReason = when {
                        boardGameBuild.isBlank() -> "board_game_build_unavailable"
                        boardGeometry == null -> "board_geometry_missing_or_untrusted"
                        emptyAppearance == null -> "board_empty_profile_missing_or_untrusted"
                        boardScan?.accepted == true -> "board_scan_complete"
                        else -> "board_scan_${boardScan?.reason ?: "not_run"}"
                    }
                    if (lastBoardScanDiagnosticReason != boardScanReason) {
                        lastBoardScanDiagnosticReason = boardScanReason
                        val counts = boardScan?.cells.orEmpty().groupingBy { it.state }.eachCount()
                        recordAgentDiagnostic(
                            AgentDiagnosticEvent.Category.OBSERVATION,
                            if (boardScan?.accepted == true) AgentDiagnosticEvent.Outcome.SUCCEEDED
                            else AgentDiagnosticEvent.Outcome.REJECTED,
                            boardScanReason
                        )
                        log(
                            "BOARD_CELL_SCAN frame=$captureFrameId accepted=${boardScan?.accepted == true} " +
                                "reason=$boardScanReason cells=${boardScan?.cells?.size ?: 0} " +
                                "positiveEvidence=${positiveEvidence.size} " +
                                "empty=${counts[BoardScanState.EMPTY] ?: 0} " +
                                "occupied=${counts[BoardScanState.OCCUPIED] ?: 0} " +
                                "unknown=${counts[BoardScanState.UNKNOWN] ?: 0} " +
                                "occluded=${counts[BoardScanState.OCCLUDED] ?: 0}"
                        )
                    }
                    // Templates are loaded only from the hash-pinned JCC CN S19 manifest;
                    // absent, unlicensed, stale-patch, or corrupt assets remain unavailable.
                    val portraitTemplates = championPortraitTemplates
                    val itemTemplates = equipmentIconTemplates
                    if (!visualTemplateStatusLogged) {
                        visualTemplateStatusLogged = true
                        log("VISUAL_TEMPLATE_STATUS portraits=${portraitTemplates.size} equipment=${itemTemplates.size} manifest=${visualAssetCatalog != null}")
                        if (visualAssetCatalog == null && !visualAssetCatalogWarningLogged) {
                            visualAssetCatalogWarningLogged = true
                            log("VISUAL_TEMPLATE_DISABLED 缺少有效的国服S19视觉资源清单；棋子身份保持未知")
                        }
                    }
                    checkFullFrameWork("before_board_diagnostics")
                    val analyzed = BoardVisionAnalyzer.analyze(
                        sourceBitmap.width, sourceBitmap.height, pixels, candidates,
                        championTemplates = portraitTemplates,
                        equipmentTemplates = itemTemplates
                    )
                    val preview = analyzed.take(12).joinToString(";") { unit ->
                        val candidate = unit.geometry
                        "x=${"%.3f".format(candidate.left)},y=${"%.3f".format(candidate.top)}," +
                            "w=${"%.3f".format(candidate.right - candidate.left)}," +
                            "h=${"%.3f".format(candidate.bottom - candidate.top)}," +
                            "star=${candidate.starLevel ?: "?"},area=${candidate.area}," +
                            "portrait=${unit.champion.reason ?: "unknown"}," +
                            "items=${unit.equipment.size},conf=${"%.2f".format(candidate.confidence)}"
                    }
                    val strongBars = candidates.count {
                        it.confidence >= UnitGroundPointMapper.MIN_CANDIDATE_CONFIDENCE
                    }
                    log("BOARD_CV_META size=${sourceBitmap.width}x${sourceBitmap.height} raw=${rawCandidates.size} stable=${candidates.size} aboveMappingFloor=$strongBars analyzed=${analyzed.size} ${preview}")
                } else {
                    boardUnitTemporalTracker.reset()
                    shopRowStabilityTracker.reset()
                    frameChangeMonitor.reset()
                    LatestAgentFrameStore.clear()
                    val skipReason = when {
                        initialForegroundStatus != "target_game_foreground" -> "foreground_not_verified"
                        boardGameBuild.isBlank() -> "game_build_unavailable"
                        else -> "capture_session_not_current"
                    }
                    if (lastBoardScanDiagnosticReason != skipReason) {
                        lastBoardScanDiagnosticReason = skipReason
                        log("BOARD_CV_SKIPPED reason=$skipReason")
                    }
                }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (aborted: com.paddle.ocr.engine.OcrWorkAborted) {
                    throw aborted
                } catch (visionError: Exception) {
                    log("BOARD_CV_ERROR ${visionError.message}")
                }

                val firstPassStart = SystemClock.elapsedRealtime()
                ocrStartedAtElapsedMs = firstPassStart
                var detectorMs = 0L
                var recognitionMs = 0L
                fun mayRetryScreen() = recognitionEnabled && !boardCalibrationActive && !shopCalibrationActive &&
                    trial === frameTrialGate && frameTrialGate.generation() == frameTrialGeneration &&
                    CaptureSessionPolicy.isCurrent(frameCaptureSessionId, captureSessionId) &&
                    LiveOcrBudget.mayRetry(capturedAtElapsedMs, firstPassStart, SystemClock.elapsedRealtime())
                capturePipelineMetrics.recordOcrStarted()
                val paddle = paddleOcrEngine
                var selectedLines: List<OcrLine> = emptyList()
                var selectedWidth = sourceBitmap.width
                var selectedHeight = sourceBitmap.height
                var selectedEngine = "MLKit"

                if (paddle != null && paddle.isReady) {
                    try {
                        val result = paddle.recognizeGuarded(sourceBitmap, ::fullFrameAbortReason)
                        detectorMs = result.detectionTimeMs.toLong()
                        recognitionMs = result.recognitionTimeMs.toLong()
                        selectedLines = result.results.map { item ->
                            val points = item.box.points
                            OcrLine(
                                text = item.text,
                                left = points.minOf { it.x }.toInt(),
                                top = points.minOf { it.y }.toInt(),
                                right = points.maxOf { it.x }.toInt(),
                                bottom = points.maxOf { it.y }.toInt(),
                                confidence = item.confidence
                            )
                        }
                        selectedEngine = "PP-OCRv6"
                        val maxBatch = result.recInputShapes.maxOfOrNull { it.firstOrNull() ?: 0 } ?: 0
                        recordAgentDiagnostic(AgentDiagnosticEvent.Category.OBSERVATION,
                            AgentDiagnosticEvent.Outcome.UNKNOWN,
                            LiveOcrBudget.batchDiagnostic(result.lineCount,result.recInputShapes.size,maxBatch),
                            SystemClock.elapsedRealtime()-capturedAtElapsedMs)
                        LiveOcrBudget.recognitionOrtDiagnostic(result.recOrtTiming)?.let { phase ->
                            recordAgentDiagnostic(AgentDiagnosticEvent.Category.OBSERVATION,
                                AgentDiagnosticEvent.Outcome.UNKNOWN, phase,
                                SystemClock.elapsedRealtime()-capturedAtElapsedMs)
                        }
                        log("PADDLE_META lines=${result.lineCount} total=${result.totalTimeMs}ms det=${result.detectionTimeMs}ms rec=${result.recognitionTimeMs}ms batches=${result.recInputShapes.size} max_batch=$maxBatch " +
                            "rec_pre=${result.recPreprocessMs} rec_inf=${result.recInferenceMs} rec_post=${result.recPostprocessMs}")

                        // Retry at 2x only when the native-resolution pass misses the stage badge.
                        if (mayRetryScreen() && parseGameState(selectedLines, selectedWidth, selectedHeight).stage == null) {
                            checkFullFrameWork("before_upscale")
                            enlargedBitmap = createUpscaledBitmapIfMemorySafe(sourceBitmap)
                            if (enlargedBitmap != null && mayRetryScreen()) {
                            val retryBitmap = enlargedBitmap ?: sourceBitmap
                            val retry = paddle.recognizeGuarded(retryBitmap, ::fullFrameAbortReason)
                            LiveOcrBudget.recognitionOrtDiagnostic(retry.recOrtTiming)?.let { phase ->
                                recordAgentDiagnostic(AgentDiagnosticEvent.Category.OBSERVATION,
                                    AgentDiagnosticEvent.Outcome.UNKNOWN, phase,
                                    SystemClock.elapsedRealtime()-capturedAtElapsedMs)
                            }
                            val retryLines = retry.results.map { item ->
                                val points = item.box.points
                                OcrLine(
                                    text = item.text,
                                    left = points.minOf { it.x }.toInt(),
                                    top = points.minOf { it.y }.toInt(),
                                    right = points.maxOf { it.x }.toInt(),
                                    bottom = points.maxOf { it.y }.toInt(),
                                    confidence = item.confidence
                                )
                            }
                            val retryState = parseGameState(retryLines, enlargedBitmap!!.width, enlargedBitmap!!.height)
                            if (retryState.stage != null || retryLines.size > selectedLines.size) {
                                selectedLines = retryLines
                                selectedWidth = enlargedBitmap!!.width
                                selectedHeight = enlargedBitmap!!.height
                                log("PADDLE_RETRY_META lines=${retry.lineCount} total=${retry.totalTimeMs}ms")
                            }
                            }
                        }

                        // ML Kit is a secondary engine when PP-OCRv6 still cannot find the stage.
                        if (mayRetryScreen() && parseGameState(selectedLines, selectedWidth, selectedHeight).stage == null) {
                            if (enlargedBitmap == null) {
                                checkFullFrameWork("before_upscale")
                                enlargedBitmap = createUpscaledBitmapIfMemorySafe(sourceBitmap)
                            }
                            val fallbackBitmap = enlargedBitmap ?: sourceBitmap
                            val fallbackLines = recognizeWithMlKit(fallbackBitmap, ::checkFullFrameWork)
                            val fallbackState = parseGameState(
                                fallbackLines,
                                fallbackBitmap.width,
                                fallbackBitmap.height
                            )
                            if (fallbackState.stage != null || fallbackLines.size > selectedLines.size) {
                                selectedLines = fallbackLines
                                selectedWidth = fallbackBitmap.width
                                selectedHeight = fallbackBitmap.height
                                selectedEngine = if (enlargedBitmap != null) "MLKit-fallback" else "MLKit-fallback-source"
                            }
                        }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (aborted: com.paddle.ocr.engine.OcrWorkAborted) {
                        throw aborted
                    } catch (paddleError: Exception) {
                        if (!mayRetryScreen()) {
                            frameTrialGate.publish(null, frameTrialGeneration, "识别失败，已跳过超时重读")
                            if (!serviceDestroyed) mainHandler.post(refreshQuoteHint)
                            recordAgentDiagnostic(AgentDiagnosticEvent.Category.OBSERVATION,
                                AgentDiagnosticEvent.Outcome.REJECTED, "ocr_retry_skipped")
                            throw paddleError
                        }
                        log("PP-OCRv6 推理失败，回退 ML Kit：${paddleError.message}")
                        if (enlargedBitmap == null) {
                            checkFullFrameWork("before_upscale")
                            enlargedBitmap = createUpscaledBitmapIfMemorySafe(sourceBitmap)
                        }
                        val fallbackBitmap = enlargedBitmap ?: sourceBitmap
                        selectedLines = recognizeWithMlKit(fallbackBitmap, ::checkFullFrameWork)
                        selectedWidth = fallbackBitmap.width
                        selectedHeight = fallbackBitmap.height
                        selectedEngine = "MLKit-fallback"
                    }
                } else {
                    if (enlargedBitmap == null) {
                        checkFullFrameWork("before_upscale")
                        enlargedBitmap = createUpscaledBitmapIfMemorySafe(sourceBitmap)
                    }
                    val fallbackBitmap = enlargedBitmap ?: sourceBitmap
                    selectedLines = recognizeWithMlKit(fallbackBitmap, ::checkFullFrameWork)
                    selectedWidth = fallbackBitmap.width
                    selectedHeight = fallbackBitmap.height
                }

                fun frameActive() = recognitionEnabled && !boardCalibrationActive && !shopCalibrationActive &&
                    trial === frameTrialGate && frameTrialGate.generation() == frameTrialGeneration &&
                    CaptureSessionPolicy.isCurrent(frameCaptureSessionId, captureSessionId)
                if (!frameActive()) return@launch
                fullFrameAbortReason()?.let { throw com.paddle.ocr.engine.OcrWorkAborted(it,"before_parse") }
                var agentHud = HudObservationParser.parseFrame(
                    selectedLines, selectedWidth, selectedHeight, capturedAtElapsedMs,
                    captureFrameId, hudPixels
                )
                val counters = hudPixels
                if (paddle != null && selectedEngine == "PP-OCRv6" && counters != null &&
                    agentHud.stage.isReliable()
                ) {
                    try {
                        val started = SystemClock.elapsedRealtime()
                        var attempts = 0
                        val extra = MobileHudRetry.readMissing(
                            selectedLines, selectedWidth, selectedHeight, captureFrameId,
                            counters, capturedAtElapsedMs, { SystemClock.elapsedRealtime() }, ::frameActive
                        ) { box ->
                            attempts++
                            paddle.recognizeLine(sourceBitmap, box)
                        }
                        if (extra.isNotEmpty()) {
                            agentHud = HudObservationParser.parseFrame(
                                selectedLines + extra, selectedWidth, selectedHeight,
                                capturedAtElapsedMs, captureFrameId, counters
                            )
                        }
                        if (attempts > 0) log("HUD_RETRY attempts=$attempts acceptedLines=${extra.size} " +
                            "elapsedMs=${SystemClock.elapsedRealtime() - started}")
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Keep valid full-frame OCR if an optional crop fails.
                        log("HUD_RETRY unavailable")
                    }
                }
                if (!frameActive()) return@launch
                // One identity follows this exact captured bitmap through both cloud-frame
                // encoding and OCR diagnostics; later shop validation must reuse this ID.
                val shopStartMs = SystemClock.elapsedRealtime()
                val shopAnalysis = analyzeShopFrame(
                    selectedLines, selectedWidth, selectedHeight,
                    sourceBitmap.width, sourceBitmap.height, captureFrameId, sourceBitmap,
                    capturedAtElapsedMs, frameCaptureSessionId
                )
                val shopElapsedMs = (SystemClock.elapsedRealtime() - shopStartMs).coerceIn(0L, 9999L)
                // Experimental diagnostic-only wide name retry. Two exact name anchors
                // establish the row's left-aligned label strip. Never manufacture OCR
                // bounding boxes or feed retry text into a trusted shop/agent frame.
                val retryFoundSlots = mutableSetOf<Int>()
                val retryCalibration = shopAnalysis.calibration
                val retryCoverage = shopAnalysis.coverage
                val retryCatalog = championCatalog
                if (paddle != null && paddle.isReady && retryCalibration != null &&
                    retryCoverage != null && retryCatalog != null && agentHud.isLikelyGameScreen &&
                    initialForegroundStatus == "target_game_foreground" && frameActive()) {
                    val start = SystemClock.elapsedRealtime()
                    var attempted = 0
                    var exact = 0
                    val crops = ShopTargetedNameRetry.plan(retryCalibration, retryCoverage,
                        shopAnalysis.candidates, sourceBitmap.width, sourceBitmap.height)
                    for (crop in crops) {
                        val now = SystemClock.elapsedRealtime()
                        if (!frameActive() || now-start !in 0L until 150L ||
                            now-capturedAtElapsedMs !in 0L..1_000L) break
                        attempted++
                        val reading = try {
                            paddle.recognizeLineBounds(sourceBitmap,crop.left,crop.top,crop.right,crop.bottom)
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (_: Exception) { null }
                        if (!frameActive() || SystemClock.elapsedRealtime()-capturedAtElapsedMs !in 0L..1_500L) break
                        val match = ShopTargetedNameRetry.exactCandidate(retryCatalog,reading)
                        if (match != null) {
                            exact++
                            // A recovered label can veto an absence, never authorize a tap.
                            retryFoundSlots.add(crop.slot)
                        }
                        log("SHOP_NAME_RETRY slot=${crop.slot+1} exact_candidate=${match!=null} diagnostic_only=true")
                    }
                    if (attempted > 0) log("SHOP_NAME_RETRY attempts=$attempted exact=$exact diagnostic_only=true")
                }
                // First-slot price must come from this image, not only the catalogue.
                // One optional recognition-only crop, with the original freshness budget.
                // Manual trial stays first-slot only. Never use the read-only probe's prices.
                val trialSlot = autoOnce?.slotFor(shopAnalysis.coverage?.exactQuote()) ?: 0
                var displayedTrialPrice: Int? = null
                if (initialForegroundStatus == "target_game_foreground" && frameActive() &&
                    overlayEnabled && !overlayCollapsed && frameTrialGate.canCollectQuote() &&
                    agentHud.isLikelyGameScreen && shopAnalysis.evidence != null &&
                    shopAnalysis.coverage?.exactQuote() != null &&
                    shopAnalysis.stableRow?.changedSlotIndices?.isEmpty() == true) {
                    val calibration = shopAnalysis.calibration
                    val first = shopAnalysis.stableRow?.row?.candidates?.sortedBy { it.normalizedCenterX }?.getOrNull(trialSlot)
                    val box = if (calibration != null && first != null) {
                        ShopTrialPriceReader.crop(calibration, first, sourceBitmap.width, sourceBitmap.height, trialSlot)
                    } else null
                    var status = "price_geometry_unverified"
                    if (box != null && first != null) {
                        val full = ShopTrialPriceReader.fromLines(selectedLines, box, selectedWidth, selectedHeight,
                            sourceBitmap.width, sourceBitmap.height)
                        var price = full.price
                        if (!full.conflict && price == null && paddle != null && paddle.isReady &&
                            SystemClock.elapsedRealtime()-capturedAtElapsedMs in 0L..1_150L && frameActive()) {
                            val startedPrice = SystemClock.elapsedRealtime()
                            suspend fun readPrice(crop: ShopTrialPriceReader.Box): Int? = try {
                                ShopTrialPriceReader.fromCrop(paddle.recognizeLineBounds(sourceBitmap,
                                    crop.left, crop.top, crop.right, crop.bottom))
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (_: Exception) { null }
                            price = readPrice(box)
                            // Real-frame replay found the coin edge can make a slightly
                            // left-shifted crop unreadable. One small right shift only
                            // if the first read is unknown and the frame remains fresh.
                            if (frameActive() && ShopTrialPriceReader.canTryShift(price,full.conflict,
                                    startedPrice,capturedAtElapsedMs,SystemClock.elapsedRealtime())) {
                                val shifted = calibration?.let {
                                    ShopTrialPriceReader.shiftedRight(box,it,sourceBitmap.width)
                                }
                                if (shifted != null) {
                                    price = readPrice(shifted)
                                    log("SHOP_TRIAL_PRICE_RETRY shifted_right=true readable=${price!=null} " +
                                        "elapsedMs=${SystemClock.elapsedRealtime()-startedPrice}")
                                }
                            }
                        }
                        status = when {
                            full.conflict -> "price_conflicting_digits"
                            price == null -> "price_unreadable"
                            price != first.cost -> "price_catalogue_disagreement"
                            !frameActive() || SystemClock.elapsedRealtime()-capturedAtElapsedMs !in 0L..1_500L -> "price_stale"
                            else -> {
                                displayedTrialPrice = price
                                "price_matches_display"
                            }
                        }
                    }
                    if (status != lastTrialPriceStatus) {
                        lastTrialPriceStatus = status
                        log("SHOP_TRIAL_PRICE state=$status")
                    }
                }
                if (shopCalibrationActive) {
                    log("OBSERVATION_SKIPPED reason=shop_calibration_overlay_opened_during_ocr frame=$captureFrameId")
                    return@launch
                }
                // BoardCellScanPipeline results above are diagnostic-only. Do not pass
                // them to FrameBoardEvidence/AgentFrameEncoder until on-device geometry,
                // empty appearance, ground-point mapping and occlusion are validated.
                if (!CaptureSessionPolicy.isCurrent(frameCaptureSessionId, captureSessionId)) {
                    LatestAgentFrameStore.clear()
                    recordAgentDiagnostic(
                        AgentDiagnosticEvent.Category.OBSERVATION,
                        AgentDiagnosticEvent.Outcome.REJECTED,
                        "capture_session_not_current"
                    )
                    log("OBSERVATION_SKIPPED reason=capture_session_not_current frame=$captureFrameId")
                    return@launch
                }
                fun stillFresh() = CaptureFrameFreshness.isFresh(
                    capturedAtElapsedMs, SystemClock.elapsedRealtime(), 1_500L
                )
                // Unknown foreground may run local OCR, never needs an encoded payload.
                val agentFrame = if (initialForegroundStatus != "target_game_foreground" ||
                    !stillFresh()) null else AgentFrameEncoder.encode(
                    sourceBitmap, agentHud, captureFrameId,
                    captureSessionId = frameCaptureSessionId,
                    capturedAtEpochMs = capturedAtEpochMs,
                    shopEvidence = shopAnalysis.evidence,
                    expectedCalibrationId = shopAnalysis.calibration?.calibrationId,
                    expectedGameBuild = shopAnalysis.calibration?.gameBuild
                )
                // Recheck session identity under the publication gate's lock. A late
                // OCR task from an old projection session must not publish after a new
                // session has re-enabled recognition.
                val gateRejection = agentFramePublicationGate.publish(
                    frame = agentFrame,
                    foregroundStatus = {
                        when {
                            !CaptureSessionPolicy.isCurrent(frameCaptureSessionId, captureSessionId) ->
                                "capture_session_not_current"
                            trial !== frameTrialGate || frameTrialGate.generation() != frameTrialGeneration ->
                                "capture_trial_context_changed"
                            initialForegroundStatus != "target_game_foreground" ->
                                "capture_foreground_not_verified"
                            boardCalibrationActive || shopCalibrationActive -> "calibration_in_progress"
                            else -> {
                                val focus = ChessCoachAccessibilityService.foregroundStatusCode()
                                if (focus == "target_game_foreground" && !stillFresh()) {
                                    "capture_frame_expired"
                                } else focus
                            }
                        }
                    },
                    nullFrameReason = {
                        if (agentHud.isLikelyGameScreen) "agent_frame_encoder_rejected"
                        else "hud_not_likely_game_screen"
                    }
                )
                val frameAgeMs = (SystemClock.elapsedRealtime() - capturedAtElapsedMs).coerceAtLeast(0L)
                // Sample after the decision. Do not put journal I/O on the publication path.
                val publicationResult = gateRejection
                var trialBlocker = when (publicationResult) {
                    "capture_frame_expired" -> "画面已过期（${frameAgeMs}毫秒），未点击"
                    "hud_not_likely_game_screen" -> "未确认对局画面，未点击"
                    else -> "等待可用的对局画面"
                }
                var trialCandidate: ShopTrial.Sample? = null
                if (publicationResult == null && agentFrame != null && trial === frameTrialGate &&
                    frameTrialGate.generation() == frameTrialGeneration && agentHud.isLikelyGameScreen) {
                    val balance = agentHud.gold.value?.takeIf { agentHud.gold.isReliable() }
                    val stage = agentHud.stage.value?.takeIf { agentHud.stage.isReliable() }
                    val calibration = shopAnalysis.calibration
                    val stable = shopAnalysis.stableRow
                    val first = stable?.row?.candidates?.sortedBy { it.normalizedCenterX }?.getOrNull(trialSlot)
                    val quote = shopAnalysis.coverage?.exactQuote()
                    if (quote != null && calibration != null && stage != null && balance != null &&
                        trialSlot in quote.indices && balance >= quote[trialSlot].cost && (stable == null || stable.changedSlotIndices.isNotEmpty())) {
                        selectedToken()?.let { token ->
                            frameTrialGate.observeUnstableRow(frameTrialGeneration, frameCaptureSessionId,
                                calibration.calibrationId, stage, quote, token, capturedAtElapsedMs,
                                SystemClock.elapsedRealtime(), trialSlot)
                        }
                    }
                    val verifiedQuote = shopAnalysis.evidence?.slots?.sortedBy { it.slotIndex }?.mapNotNull {
                        val id = it.unitId
                        val cost = it.cost
                        if (id != null && cost != null) ShopNameCoverage.Key(id, cost) else null
                    }
                    if (balance != null && stage != null && calibration != null && stable != null && first != null &&
                        stable.changedSlotIndices.isEmpty() && first.matchMethod == "exact" &&
                        quote != null && quote == verifiedQuote && trialSlot in quote.indices &&
                        quote[trialSlot].championId == first.championId && displayedTrialPrice == first.cost &&
                        agentFrame.observation.shop.size == 5) {
                        trialCandidate = ShopTrial.Sample(ShopTrial.Offer(frameCaptureSessionId,
                            calibration.calibrationId, first.championName, first.cost, balance,
                            calibration.slotCentersX[trialSlot], calibration.slotCenterY,
                            calibration.screenAspectRatio, stage, quote, displayedTrialPrice, trialSlot), captureFrameId, capturedAtElapsedMs,
                            frameTrialGeneration, trialBench)
                    }
                    trialBlocker = when {
                        calibration == null -> "请先校准上方商店"
                        shopAnalysis.coverage?.slots?.any { it.state == ShopNameCoverage.State.UNRENDERED } == true ->
                            "商店画面不全，请将悬浮窗移出商店"
                        balance == null -> "未可靠读到金币"
                        stage == null -> "未可靠读到回合"
                        quote == null -> "五格名称未读全或有冲突"
                        stable == null || stable.changedSlotIndices.isNotEmpty() -> "等待商店画面稳定"
                        verifiedQuote != quote -> "商店位置或清晰度未通过检查"
                        displayedTrialPrice == null -> "第一格标价未读清或与目录不符"
                        else -> "未取得完整商店报价"
                    }
                    val pending = pendingTrial
                    if (pending != null) {
                        mainHandler.post {
                            if (pendingTrial === pending &&
                                pending.dispatch?.current(trial, captureSessionId, selectedToken()) != true) {
                                pendingTrial = null
                                return@post
                            }
                            if (pendingTrial === pending && trial === frameTrialGate &&
                                recognitionEnabled && !serviceDestroyed &&
                                ChessCoachAccessibilityService.isTargetGameForeground() &&
                                LatestAgentFrameStore.isCurrent(captureFrameId, frameCaptureSessionId)) {
                                val result = frameTrialGate.observeGold(pending, frameCaptureSessionId,
                                    captureFrameId, capturedAtElapsedMs, stage, balance, SystemClock.elapsedRealtime())
                                val retryFoundFirst = pending.sample.offer.slot in retryFoundSlots
                                val report = pending.observePost(captureFrameId, capturedAtElapsedMs,
                                    result, calibration?.calibrationId, shopAnalysis.coverage, retryFoundFirst, trialBench)
                                val benchChange = pending.lastBenchChange
                                if (result == ShopTrial.GoldEvidence.EXPECTED_COST) {
                                    log("SHOP_TRIAL_POST debit=expected repeated=${pending.repeatedLabel?.name ?: "NONE"} retryFirst=$retryFoundFirst bench=${benchChange.name} report=${report.name}")
                                }
                                val message = report.message
                                if (message != null) {
                                    pendingTrial = null
                                    log("SHOP_TRIAL_BENCH state=${benchChange.name}; diagnostic_only=true; identity_unverified=true")
                                    trialNotice(message, "shop_trial_observed")
                                }
                            }
                        }
                    }
                }
                val hadQuote = frameTrialGate.latestSample != null
                frameTrialGate.publish(trialCandidate, frameTrialGeneration, trialBlocker)
                autoOnce?.let { request ->
                    if (request.gate === frameTrialGate && frameTrialGeneration == frameTrialGate.generation())
                        mainHandler.post { onAutoFrame(request) }
                }
                if (trialCandidate != null && frameTrialGate.latestSample === trialCandidate)
                    trialQuoteMetrics.quote(capturedAtElapsedMs)
                if (hadQuote || trialCandidate != null) mainHandler.post(refreshQuoteHint)
                if (publicationResult == null && agentFrame != null) {
                    recordAgentDiagnostic(
                        AgentDiagnosticEvent.Category.OBSERVATION, AgentDiagnosticEvent.Outcome.SUCCEEDED,
                        "frame_published", frameAgeMs
                    )
                    log("AGENT_FRAME_READY frame=${agentFrame.observation.frame.frameId} size=${sourceBitmap.width}x${sourceBitmap.height} shop=${agentFrame.observation.shop.size} board=${agentFrame.observation.board.size} image+HUD+verified_shop")
                } else {
                    recordAgentDiagnostic(
                        AgentDiagnosticEvent.Category.OBSERVATION,
                        AgentDiagnosticEvent.Outcome.REJECTED,
                        publicationResult ?: "agent_frame_encoder_rejected", frameAgeMs
                    )
                }

                if (firstPassStart - lastTrialTimingMs >= 5000L || lastTrialTimingMs == 0L) {
                    lastTrialTimingMs = firstPassStart
                    recordAgentDiagnostic(AgentDiagnosticEvent.Category.OBSERVATION,
                        AgentDiagnosticEvent.Outcome.UNKNOWN, LiveOcrBudget.diagnostic(
                            firstPassStart - capturedAtElapsedMs, detectorMs, recognitionMs, frameAgeMs), frameAgeMs)
                    val hudCode = when {
                        !agentHud.stage.isReliable() -> "stage_missing"
                        !agentHud.isLikelyGameScreen -> "marker_missing"
                        !agentHud.gold.isReliable() -> "gold_missing"
                        else -> "present"
                    }
                    recordAgentDiagnostic(AgentDiagnosticEvent.Category.OBSERVATION,
                        AgentDiagnosticEvent.Outcome.UNKNOWN,
                        "hud_${hudCode}_shopms_${shopElapsedMs}_hits_${shopAnalysis.candidates.size.coerceAtMost(99)}")
                }
                handleOcrResult(
                    sourceBitmap = sourceBitmap,
                    lines = selectedLines,
                    imageWidth = selectedWidth,
                    imageHeight = selectedHeight,
                    engineName = selectedEngine,
                    frameChangedRegions = frameChangedRegions,
                    frameId = captureFrameId,
                    shopAnalysis = shopAnalysis,
                    hud = agentHud,
                    pixels = hudPixels
                )
                ocrStartedAtElapsedMs?.let { startedAt ->
                    capturePipelineMetrics.recordOcrSucceeded(
                        (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L)
                    )
                    ocrMetricsRecorded = true
                }
            } catch (oom: OutOfMemoryError) {
                // Do not continue allocating frames after a memory-pressure failure.
                setRecognitionEnabled(false, "memory_pressure_oom")
                recordAgentDiagnostic(
                    AgentDiagnosticEvent.Category.CAPTURE,
                    AgentDiagnosticEvent.Outcome.STOPPED,
                    "memory_pressure_oom"
                )
                log("MEMORY_GUARD recognition_paused_after_oom")
                showOverlay("设备内存不足\\n识别已暂停，请重新启动")
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (aborted: com.paddle.ocr.engine.OcrWorkAborted) {
                val age = (SystemClock.elapsedRealtime()-capturedAtElapsedMs).coerceAtLeast(0L)
                if (trial === frameTrialGate && frameTrialGate.generation() == frameTrialGeneration &&
                    CaptureSessionPolicy.isCurrent(frameCaptureSessionId,captureSessionId)) {
                    frameTrialGate.publish(null,frameTrialGeneration,"全屏识别已中止，等待新画面")
                    if (!serviceDestroyed) mainHandler.post(refreshQuoteHint)
                    LatestAgentFrameStore.clear()
                }
                recordAgentDiagnostic(AgentDiagnosticEvent.Category.OBSERVATION,
                    AgentDiagnosticEvent.Outcome.REJECTED,aborted.reasonCode,age)
                recordAgentDiagnostic(AgentDiagnosticEvent.Category.OBSERVATION,
                    AgentDiagnosticEvent.Outcome.UNKNOWN,LiveOcrBudget.abortDiagnostic(aborted.checkpoint),age)
                val phase = aborted.timing?.let { LiveOcrBudget.partialPhaseDiagnostic(it) }
                if (phase != null) {
                    recordAgentDiagnostic(AgentDiagnosticEvent.Category.OBSERVATION,
                        AgentDiagnosticEvent.Outcome.UNKNOWN, phase, age)
                }
                aborted.timing?.recOrtTiming?.let { LiveOcrBudget.recognitionOrtDiagnostic(it) }?.let { ortPhase ->
                    recordAgentDiagnostic(AgentDiagnosticEvent.Category.OBSERVATION,
                        AgentDiagnosticEvent.Outcome.UNKNOWN, ortPhase, age)
                }
                log("OCR_WORK_ABORTED checkpoint=${aborted.checkpoint} ageMs=$age reason=${aborted.reasonCode} phase=${phase ?: "not_available"}")
            } catch (e: Exception) {
                log("识别启动/推理异常：${e.message}")
                showOverlay("教练运行中\\n画面识别暂不可用")
            } finally {
                ocrStartedAtElapsedMs?.let { startedAt ->
                    if (!ocrMetricsRecorded) {
                        capturePipelineMetrics.recordOcrFailed(
                            (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L)
                        )
                    }
                    maybeLogCaptureMetrics()
                }
                try {
                    sourceBitmap.recycle()
                    enlargedBitmap?.recycle()
                } catch (_: Exception) {
                }
                ocrBusy.set(false)
            }
        }
    }

    private suspend fun recognizeWithMlKit(bitmap: Bitmap, check: (String) -> Unit): List<OcrLine> {
        check("before_mlkit_input")
        recognizerCreated = true
        val input = InputImage.fromBitmap(bitmap, 0)
        check("before_mlkit_native")
        val visionText = recognizer.process(input).await()
        // ML Kit's task is not interrupted; an expired frame does not map or log
        // its result, and no fall-back path can publish it as fresh.
        check("before_mlkit_output")
        val lines = visionText.textBlocks.flatMap { it.lines }.map { line ->
            val box = line.boundingBox
            OcrLine(
                text = line.text,
                left = box?.left ?: 0,
                top = box?.top ?: 0,
                right = box?.right ?: 0,
                bottom = box?.bottom ?: 0,
                // ML Kit exposes no calibrated per-line confidence. Keep fallback OCR below
                // the 0.85 decision threshold instead of inventing a 0.90 score.
                confidence = 0.70f
            )
        }
        check("after_mlkit_output")
        log("MLKIT_META blocks=${visionText.textBlocks.size} lines=${lines.size}")
        return lines
    }

    private fun handleOcrResult(
        sourceBitmap: Bitmap,
        lines: List<OcrLine>,
        imageWidth: Int,
        imageHeight: Int,
        engineName: String,
        frameChangedRegions: Set<String>,
        frameId: String,
        shopAnalysis: ShopFrameAnalysis,
        hud: HudObservation,
        pixels: MobileHudEvidence?
    ) {
        val coachUiMarkers = listOf(
            "CHESS COACH", "对局控制", "悬浮助手外观",
            "复制诊断报告", "授权屏幕采集"
        )
        val isCoachUi = sourceBitmap.height > sourceBitmap.width ||
            lines.any { line ->
                coachUiMarkers.any { marker ->
                    line.text.contains(marker, ignoreCase = true)
                }
            }
        if (isCoachUi) {
            log("跳过非游戏画面：检测到教练主界面/竖屏界面 ${sourceBitmap.width}x${sourceBitmap.height}")
            showOverlay("已连接屏幕采集\\n请切换到横屏金铲铲对局\\n识别会在游戏画面中启动")
            return
        }

        log("OCR_META frame=$frameId engine=$engineName bitmap=${imageWidth}x${imageHeight} lines=${lines.size}")
        if (!patchBalanceCatalogStatusLogged) {
            val patchData = patchBalanceCatalog
            if (patchData == null) {
                log("PATCH_BALANCE_CATALOG_UNAVAILABLE set=19 patch=19.2d locale=zh_CN")
            } else {
                log("PATCH_BALANCE_CATALOG_READY set=19 patch=19.2d changes=${patchData.changes.size}; evidence-only, not yet used for strategy scoring")
            }
            patchBalanceCatalogStatusLogged = true
        }
        // Shop candidates are promoted only after the user has marked all five
        // card-name centers on a recent in-game frame and the same row is stable.
        if (championCatalog == null && !championCatalogWarningLogged) {
            log("CHAMPION_CATALOG_UNAVAILABLE set=19 patch=19.2d locale=zh_CN")
            championCatalogWarningLogged = true
        }
        log("CHAMPION_TEXT_CANDIDATES count=${shopAnalysis.candidates.size} bitmap=${imageWidth}x${imageHeight}")
        shopAnalysis.candidates.take(20).forEach { candidate ->
            log(
                "CHAMPION_TEXT_CANDIDATE id=${candidate.championId} name=${candidate.championName} " +
                    "cost=${candidate.cost} nx=${"%.3f".format(Locale.US, candidate.normalizedCenterX)} " +
                    "ny=${"%.3f".format(Locale.US, candidate.normalizedCenterY)} " +
                    "conf=${"%.2f".format(Locale.US, candidate.confidence)} " +
                    "match=${candidate.matchMethod} identity=${"%.2f".format(Locale.US, candidate.identityScore)} " +
                    "box=${"%.3f".format(Locale.US, candidate.normalizedBoxWidth)}x${"%.3f".format(Locale.US, candidate.normalizedBoxHeight)} " +
                    "text=${candidate.text.take(50)}"
            )
        }
        log("SHOP_ROW_HYPOTHESES all=${shopAnalysis.allRows.size} inCandidateBands=${shopAnalysis.candidateRows.size}")
        shopAnalysis.candidateRows.take(3).forEachIndexed { index, row ->
            log(
                "SHOP_ROW_HYPOTHESIS rank=${index + 1} band=${row.verticalBand} " +
                    "y=${"%.3f".format(Locale.US, row.normalizedCenterY)} " +
                    "gapCv=${"%.3f".format(Locale.US, row.spacingCoefficientOfVariation)} " +
                    "units=${row.candidates.joinToString(",") { it.championId }}"
            )
        }
        val stableRow = shopAnalysis.stableRow
        if (stableRow != null) {
            val expectedRegion = shopCandidateRegionForBand(stableRow.row.verticalBand)
            val bandVisualChange = shopBandHasVisualChange(stableRow.row.verticalBand, frameChangedRegions)
            log(
                "SHOP_ROW_STABLE_CANDIDATE support=${stableRow.supportingFrames}/${stableRow.windowSize} " +
                    "band=${stableRow.row.verticalBand} y=${"%.3f".format(Locale.US, stableRow.row.normalizedCenterY)} " +
                    "changedSlots=${stableRow.changedSlotIndices.map { it + 1 }} " +
                    "sameBandVisualChange=$bandVisualChange region=${expectedRegion ?: "none"} frameRegions=${frameChangedRegions.joinToString(",")}"
            )
            val rowParse = ShopChampionParser.parseStableCandidateRow(stableRow.row)
            log(
                "SHOP_ROW_SLOT_PARSE complete=${rowParse.complete} reason=${rowParse.reason} " +
                    "slots=${rowParse.slots.joinToString(",") { slot -> slot.unitId ?: "?" }} " +
                    "(frame=$frameId; diagnostic_only_if_calibration_missing=true)"
            )
            log(
                "SHOP_CALIBRATION_RESULT accepted=${shopAnalysis.evidence != null} " +
                    "calibration=${shopAnalysis.calibration?.calibrationId ?: "missing"} " +
                    "gameBuild=${shopAnalysis.calibration?.gameBuild ?: "unknown"} " +
                    "reason=${shopAnalysis.validationReason ?: "calibration_missing_or_row_not_stable"}"
            )
        }
        HudNumericDiagnostics.summarize(lines, imageWidth, imageHeight).forEach { candidate ->
            log("HUD_NUMERIC_CANDIDATE $candidate")
        }
        // Augment OCR is invoked only when the selection UI is visible.
        // No recommendation is possible until a pinned S19/19.2d zh_CN catalog is packaged.
        if (lines.any { it.text.contains("强化符文") || it.text.contains("选择符文") }) {
            val catalog = augmentCatalog
            if (catalog == null) {
                if (!augmentCatalogWarningLogged) {
                    log("AUGMENT_CATALOG_UNAVAILABLE set=19 patch=19.2d locale=zh_CN; refusing to guess augment names")
                    augmentCatalogWarningLogged = true
                }
            } else {
                val result = AugmentChoiceParser.parse(lines, imageWidth, catalog.aliases())
                log("AUGMENT_CHOICE complete=${result.complete} count=${result.choices.size} reason=${result.reason ?: "-"}")
                result.choices.forEach { choice ->
                    log("AUGMENT_SLOT slot=${choice.slot + 1} id=${choice.augmentId} name=${choice.displayName} conf=${choice.confidence}")
                }
            }
        }
        // Use exactly the observation supplied to the encoder. The 2x OCR
        // retry must not generate a different record or a later capture time.
        val availability = pixels?.availability(hud) ?: "hud_pixels_unavailable"
        if (availability != lastHudAvailability) {
            lastHudAvailability = availability
            recordAgentDiagnostic(
                AgentDiagnosticEvent.Category.OBSERVATION,
                AgentDiagnosticEvent.Outcome.UNKNOWN, availability
            )
        }
        if (pixels != null) {
            log("HUD_PIXELS frame=$frameId gold=${pixels.gold} level=${pixels.level} " +
                "xp=${pixels.experience}/${pixels.target} ringHp=${pixels.ringHealth} $availability")
        }
        if (hud.isLikelyGameScreen) {
            matchMemory.record(
                MatchObservation(
                    capturedAtMs = hud.stage.capturedAtMs,
                    stage = hud.stage.value,
                    gold = hud.gold.value,
                    health = hud.health.value,
                    level = hud.level.value,
                    experience = hud.experience.value
                )
            )
        }
        val memorySummary = matchMemory.summary()
        log("OCR完成 engine=$engineName frame=$frameId stage=${hud.stage.value ?: "-"} " +
            "gold=${hud.gold.value ?: -1} hp=${hud.health.value ?: -1} " +
            "level=${hud.level.value ?: -1} xp=${hud.experience.value ?: -1}")
        if (hud.isLikelyGameScreen) {
            log("对局记忆 observations=${memorySummary.observationCount} stages=${memorySummary.stagesSeen.joinToString(",")} lowestHp=${memorySummary.lowestHealth ?: -1}")
        }
        lines.take(80).forEach { line ->
            log("OCR_LINE [${line.left},${line.top},${line.right},${line.bottom}] conf=${line.confidence} ${line.text.take(120)}")
        }
        showOverlay("识别状态")
    }

    private fun analyzeShopFrame(
        lines: List<OcrLine>,
        ocrWidth: Int,
        ocrHeight: Int,
        frameWidth: Int,
        frameHeight: Int,
        frameId: String,
        sourceBitmap: Bitmap,
        capturedAtMs: Long,
        sessionId: String
    ): ShopFrameAnalysis {
        val catalog = championCatalog ?: return ShopFrameAnalysis(
            emptyList(), emptyList(), emptyList(), null, null, "champion_catalog_unavailable", null
        )
        val candidates = ShopChampionDiagnostics.findCandidates(lines, ocrWidth, ocrHeight, catalog)
        val allRows = ShopChampionDiagnostics.findFiveCardRowHypotheses(candidates)
        val calibration = ShopRegionCalibrationSecureStore.load(this)
        // On a calibrated device, reject geometrically unrelated rows before temporal
        // stability scoring. Otherwise a stable lower-board text row can outrank the
        // real upper mobile shop and suppress valid shop observations.
        val candidateRows = ShopChampionDiagnostics.keepRowsInCandidateBands(allRows)
            .filter { row -> calibration == null || calibration.matchesCandidateRowGeometry(row) }
        val stable = shopRowStabilityTracker.observe(candidateRows, capturedAtMs, frameId, sessionId)
        val gameBuild = try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(ChessCoachAccessibilityService.TARGET_GAME_PACKAGE, 0).versionName.orEmpty()
        } catch (_: Exception) { "" }
        val validation = if (stable != null && calibration != null) {
            calibration.validate(stable.row, frameId, frameWidth, frameHeight, gameBuild)
        } else null
        val visualQuality = if (calibration != null && frameWidth > 0 && frameHeight > 0 &&
            kotlin.math.abs(frameWidth.toFloat() / frameHeight - calibration.screenAspectRatio) <= 0.04f
        ) {
            ShopSlotVisualQuality.inspect(frameWidth, frameHeight, calibration) { x, y ->
                sourceBitmap.getPixel(x, y)
            }.also { quality ->
                val missingSlots = quality.slots.filter { it.appearsUnrendered }.map { it.index + 1 }
                val diagnosticReason = if (missingSlots.isEmpty()) "shop_slots_rendered"
                    else "shop_slots_${missingSlots.joinToString("_")}_unrendered"
                if (lastShopQualityDiagnosticReason != diagnosticReason) {
                    lastShopQualityDiagnosticReason = diagnosticReason
                    recordAgentDiagnostic(
                        AgentDiagnosticEvent.Category.OBSERVATION,
                        if (missingSlots.isEmpty()) AgentDiagnosticEvent.Outcome.SUCCEEDED
                        else AgentDiagnosticEvent.Outcome.REJECTED,
                        diagnosticReason
                    )
                }
                val details = quality.slots.joinToString(";") { slot ->
                    "${slot.index + 1}:mean=${"%.1f".format(Locale.US, slot.meanLuminance)}," +
                        "black=${"%.3f".format(Locale.US, slot.nearBlackRatio)}," +
                        "samples=${slot.sampleCount},missing=${slot.appearsUnrendered}"
                }
                log("SHOP_SLOT_FRAME_QUALITY frame=$frameId allRendered=${quality.allSlotsRendered} reason=${quality.reason} slots=$details")
            }
        } else null
        val evidence = if (validation?.accepted == true && calibration != null &&
            visualQuality?.allSlotsRendered == true
        ) {
            FrameShopEvidence.fromValidation(frameId, calibration, validation)
        } else null
        val reason = when {
            calibration == null -> "device_shop_calibration_missing_or_invalid"
            visualQuality?.allSlotsRendered == false -> visualQuality.reason
            stable == null -> "stable_five_card_row_not_found"
            gameBuild.isBlank() -> "game_build_unavailable"
            validation == null -> "shop_validation_not_run"
            else -> validation.reason
        }
        val analysisCode = when {
            calibration == null -> "shop_analysis_calibration_missing"
            visualQuality?.allSlotsRendered == false -> "shop_analysis_slot_frame_unrendered"
            stable == null -> "shop_analysis_five_card_row_missing"
            gameBuild.isBlank() -> "shop_analysis_game_build_missing"
            validation == null -> "shop_analysis_validation_missing"
            validation.accepted -> "shop_analysis_accepted"
            else -> "shop_analysis_validation_rejected"
        }
        if (lastShopAnalysisDiagnosticReason != analysisCode) {
            lastShopAnalysisDiagnosticReason = analysisCode
            recordAgentDiagnostic(
                AgentDiagnosticEvent.Category.OBSERVATION,
                if (analysisCode == "shop_analysis_accepted") AgentDiagnosticEvent.Outcome.SUCCEEDED
                else AgentDiagnosticEvent.Outcome.REJECTED,
                analysisCode
            )
        }
        val coverage = if (calibration != null && visualQuality != null) {
            ShopNameCoverage.inspect(candidates, calibration, frameWidth, frameHeight, gameBuild, visualQuality)
        } else null
        val coverageCode = coverage?.slots?.joinToString("_") { it.state.name } ?: "unavailable"
        if (coverageCode != lastShopCoverage) {
            lastShopCoverage = coverageCode
            if (coverage != null) recordAgentDiagnostic(AgentDiagnosticEvent.Category.OBSERVATION,
                AgentDiagnosticEvent.Outcome.UNKNOWN, LiveOcrBudget.slots(coverage))
            log("SHOP_NAME_COVERAGE slots=$coverageCode; diagnostic_only=true")
        }
        return ShopFrameAnalysis(candidates, allRows, candidateRows, stable, calibration, reason, evidence, coverage)
    }

    private data class GameState(
        val stage: String? = null,
        val gold: Int? = null,
        val hp: Int? = null,
        val level: Int? = null,
        val experience: Int? = null,
        val rawText: String = "",
        val isGameScreen: Boolean = false,
        val hudObservation: HudObservation? = null
    )
    // 排除助手自身文字；阶段只从屏幕顶部中央HUD窄区域读取，
    // 避免强化符文说明、聊天内容和悬浮窗中的旧阶段污染结果。
    // Engine selection only. Pixel corroboration happens once after the final retry.
    private fun parseGameState(
        lines: List<OcrLine>,
        imageWidth: Int,
        imageHeight: Int
    ): GameState {
        val observation = HudObservationParser.parse(
            lines,
            imageWidth,
            imageHeight,
            SystemClock.elapsedRealtime()
        )
        val rawText = lines.joinToString("\n") { it.text }
        return GameState(
            stage = observation.stage.value,
            gold = observation.gold.value,
            hp = observation.health.value,
            level = observation.level.value,
            experience = observation.experience.value,
            rawText = rawText,
            isGameScreen = observation.isLikelyGameScreen,
            hudObservation = observation
        )
    }

    private fun buildBasicAdvice(state: GameState): String {
        if (!state.isGameScreen) {
            return "金铲铲 AI 棋手 · 第十一版\n未确认处于真实对局画面\n已暂停运营建议，避免把大厅/聊天文字误判成棋盘数据\n请回到对局棋盘，等待重新识别"
        }
        val detected = mutableListOf<String>()
        state.stage?.let { detected.add("阶段 $it") }
        state.gold?.let { detected.add("金币 $it") }
        state.hp?.let { detected.add("血量 $it") }
        state.level?.let { detected.add("等级 $it") }
        state.experience?.let { detected.add("经验 $it") }
        val missing = mutableListOf<String>()
        if (state.stage == null) missing.add("阶段")
        if (state.gold == null) missing.add("金币")
        if (state.hp == null) missing.add("血量")
        if (state.level == null) missing.add("等级")
        val checklist = listOf("商店买卖：等待商店棋子识别", "棋子管理：等待场上阵容/备战席识别", "经济升级：等待金币、等级与经验识别", "装备分配：等待装备与棋子识别", "阵容规划：等待棋子、羁绊与强化符文识别", "站位调整：默认不侦察；必要时再请求查看指定对手")
        if (missing.isNotEmpty()) {
            return "金铲铲 AI 教练 · 第十一版\n疑似对局画面：${detected.joinToString(" | ")}\n关键数据缺失：${missing.joinToString("、")}\n暂不编造买牌/升级/D牌指令\n${checklist.joinToString("\n")}"
        }
        val observation = state.hudObservation
        if (observation == null) {
            return "金铲铲 AI 教练\\nHUD观测数据不可用\\n暂不生成操作建议"
        }
        val snapshotTime = observation.stage.capturedAtMs
        val snapshot = GameSnapshot(
            capturedAtMs = snapshotTime,
            stage = observation.stage,
            playerLevel = observation.level,
            experience = observation.experience,
            gold = observation.gold,
            health = observation.health,
            shop = emptyList(),
            boardUnits = emptyList(),
            benchUnits = emptyList(),
            inventoryItemIds = emptyList(),
            augmentIds = emptyList(),
            activeTraitIds = emptyList(),
            isCombat = ObservedValue(null, 0f, ObservationSource.OCR, snapshotTime)
        )
        val evaluation = CoachDecisionEngine.evaluate(snapshot, SystemClock.elapsedRealtime())
        if (!evaluation.safeToShow) {
            return "金铲铲 AI 教练\\n决策安全校验未通过\\n" +
                evaluation.validationIssues.joinToString("、") +
                "\\n请等待新画面重新识别，不按过期或不完整数据操作"
        }
        val actionLines = evaluation.plan.actions.map { action ->
            val label = when (action.type) {
                CoachActionType.NO_ACTION -> "稳血/不操作提示"
                CoachActionType.LEVEL_UP -> "升级节奏参考"
                CoachActionType.REROLL -> "刷新策略提醒"
                CoachActionType.HOLD_GOLD -> "经济管理"
                CoachActionType.NO_ACTION -> "稳血提示"
                else -> "待识别"
            }
            "• $label：${action.explanation}"
        }
        val economyText = if (actionLines.isEmpty()) {
            "当前没有足够依据生成经济动作"
        } else {
            actionLines.joinToString("\\n")
        }
        return "金铲铲 AI 教练 · 决策链试运行\\n已识别：${detected.joinToString(" | ")}\\n安全校验：通过\\n经济层建议（非自动操作）：\\n$economyText\\n商店、棋盘、装备和强化符文尚未进入结构化决策，暂不生成具体买卖/站位指令\\n${checklist.joinToString("\\n")}"
    }
    // The read-only probe and full-frame branch are mutually exclusive.
    // Transfer the array once so OCR does not retain it across suspensions.
    private class CapturedBitmap(val bitmap: Bitmap, private var pixels: IntArray?, val alphaReadback: Boolean) {
        fun takePixels(): IntArray = checkNotNull(pixels).also { pixels = null }
    }

    private fun imageToSmallBitmap(image: Image): CapturedBitmap {
        val plane = image.planes[0]
        val frame = CaptureRgba.read(plane.buffer, image.width, image.height, plane.rowStride, plane.pixelStride)
        val bitmap = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
        try {
            bitmap.setPixels(frame.argb, 0, frame.width, 0, 0, frame.width, frame.height)
            // With transparency Android's alpha premultiplication can change RGB.
            // Preserve the old Bitmap.getPixels values without a second allocation.
            if (!frame.opaque) {
                bitmap.getPixels(frame.argb, 0, frame.width, 0, 0, frame.width, frame.height)
            }
            return CapturedBitmap(bitmap, frame.argb, !frame.opaque)
        } catch (failure: Throwable) {
            bitmap.recycle()
            throw failure
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun createOverlayBackground(alphaPercent: Int): GradientDrawable {
        val alpha = (alphaPercent.coerceIn(20, 100) * 255 / 100)
        return GradientDrawable().apply {
            setColor(android.graphics.Color.argb(alpha, 22, 31, 46))
            cornerRadius = dp(14).toFloat()
            setStroke(dp(1), android.graphics.Color.argb(150, 105, 145, 205))
        }
    }

    private fun hideOverlay() {
        // This action is the independent "show/hide assistant" switch.
        // Unlike the panel's minimize button, it must remove both the panel
        // and the compact circular entry without changing recognition state.
        mainHandler.post {
            shopCalibrationOverlay?.dismiss()
            shopCalibrationOverlay = null
            boardGeometryCalibrationOverlay?.dismiss()
            boardGeometryCalibrationOverlay = null
            boardEmptyAppearanceCalibrationOverlay?.dismiss()
            boardEmptyAppearanceCalibrationOverlay = null
            unitGroundPointCalibrationOverlay?.dismiss()
            unitGroundPointCalibrationOverlay = null
            boardCalibrationActive = false
            try {
                overlay?.let { if (it.isAttachedToWindow) windowManager?.removeView(it) }
                compactBadge?.let { if (it.isAttachedToWindow) windowManager?.removeView(it) }
            } catch (e: Exception) {
                log("隐藏悬浮助手失败：${e.message}")
            } finally {
                if (overlay?.isAttachedToWindow != true) {
                    overlay = null
                    overlayText = null
                    overlayParams = null
                }
                if (compactBadge?.isAttachedToWindow != true) compactBadge = null
            }
        }
        getSharedPreferences("coach_settings", MODE_PRIVATE).edit()
            .putBoolean("overlay_visible", false).apply()
        log("用户关闭悬浮助手显示；对局识别状态保持不变")
    }

    private fun overlayButton(label: String, primary: Boolean = false, action: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            this.textSize = 11f
            minHeight = dp(38)
            minimumHeight = dp(38)
            setPadding(dp(8), 0, dp(8), 0)
            setTextColor(android.graphics.Color.WHITE)
            background = GradientDrawable().apply {
                setColor(if (primary) android.graphics.Color.rgb(47, 112, 205) else android.graphics.Color.rgb(53, 66, 84))
                cornerRadius = dp(9).toFloat()
            }
            setOnClickListener { action() }
        }
    }

    private fun renderOverlay(message: String) {
        if (serviceDestroyed || !overlayEnabled || !Settings.canDrawOverlays(this)) return
        if (!overlayRenderQueued.compareAndSet(false, true)) return
        mainHandler.post {
            try {
                windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
                val prefs = getSharedPreferences("coach_settings", MODE_PRIVATE)
                val alphaPercent = prefs.getInt("overlay_alpha", 86).coerceIn(20, 100)
                val textSize = prefs.getInt("overlay_size", 13).coerceIn(10, 22).toFloat()

                if (overlay == null) {
                    overlay?.let { try { windowManager?.removeView(it) } catch (_: Exception) {} }
                    val panel = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(10), dp(8), dp(10), dp(9))
                        background = createOverlayBackground(alphaPercent)
                        elevation = dp(10).toFloat()
                    }
                    val header = TextView(this).apply {
                        text = "AI 实战指挥官 · 拖动移动"
                        this.textSize = 11f
                        setTextColor(android.graphics.Color.rgb(125, 180, 255))
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                        setPadding(dp(2), dp(2), dp(2), dp(7))
                    }
                    header.setOnTouchListener { _, event ->
                        if (prefs.getBoolean("overlay_locked", false)) return@setOnTouchListener false
                        val params = overlayParams ?: return@setOnTouchListener false
                        when (event.action) {
                            MotionEvent.ACTION_DOWN -> {
                                header.tag = floatArrayOf(event.rawX, event.rawY, params.x.toFloat(), params.y.toFloat())
                                true
                            }
                            MotionEvent.ACTION_MOVE -> {
                                val origin = header.tag as? FloatArray
                                if (origin != null) {
                                    params.x = (origin[2] - (event.rawX - origin[0])).toInt().coerceAtLeast(0)
                                    params.y = (origin[3] + (event.rawY - origin[1])).toInt().coerceAtLeast(0)
                                    try { windowManager?.updateViewLayout(overlay, params) } catch (_: Exception) {}
                                }
                                true
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                panel.post(refreshQuoteHint)
                                prefs.edit().putInt("overlay_x", params.x).putInt("overlay_y", params.y).apply()
                                true
                            }
                            else -> true
                        }
                    }
                    panel.addView(header)
                    overlayText = TextView(this).apply {
                        this.textSize = textSize
                        setTextColor(android.graphics.Color.rgb(245, 248, 255))
                        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                        setLineSpacing(dp(3).toFloat(), 1.04f)
                        includeFontPadding = false
                        gravity = Gravity.START
                        // Reserve the feedback area before a press so the buttons stay put.
                        setWidth(dp(270))
                        setHeight(max(dp(55), (resources.displayMetrics.scaledDensity * 51).toInt()))
                        maxLines = 3
                        setPadding(dp(2), dp(2), dp(2), dp(8))
                    }
                    panel.addView(overlayText)
                    val controls = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val recognition = overlayButton(if (recognitionEnabled) "暂停识别" else "开始识别", !recognitionEnabled) {
                        setRecognitionEnabled(!recognitionEnabled, "悬浮窗手动")
                        updateNotification(if (recognitionEnabled) "对局识别已开启" else "对局识别已暂停")
                        lastOverlayMessage = if (recognitionEnabled) "识别运行中" else "识别已暂停"
                        renderOverlay(lastOverlayMessage)
                    }
                    val calibration = overlayButton("商店校准") {
                        openShopCalibrationOverlay()
                    }
                    val collapse = overlayButton("最小化") {
                        overlayCollapsed = true
                        invalidateTrialContext()
                        renderOverlay(lastOverlayMessage)
                        log("用户通过悬浮窗收起助手")
                    }
                    controls.addView(recognition, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(5) })
                    controls.addView(calibration, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(5) })
                    controls.addView(collapse, LinearLayout.LayoutParams(0, dp(38), 1f))
                    panel.addView(controls)
                    panel.addView(LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        addView(overlayButton("仅检查") { checkShopOnly() },
                            LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(5) })
                        addView(overlayButton("连检3组") { checkShopOnly(true) },
                            LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(5) })
                        addView(overlayButton("试购第一格 · 二次确认") { tryShopOnce() },
                            LinearLayout.LayoutParams(0, dp(38), 2f))
                    })
                    val once = overlayButton("长按开启 · 五格自动买一次（30 秒）") {
                        if (autoOnce != null) stopAuto("已取消自动试购")
                        else trialNotice("长按授权五格自动购买一次，会消耗游戏金币", "shop_auto_help")
                    }
                    once.setOnLongClickListener { startAuto(); true }
                    autoButton = once
                    panel.addView(once, LinearLayout.LayoutParams(-1, dp(38)))
                    val boardCalibrationRow = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    boardCalibrationRow.addView(
                        overlayButton("棋盘格位校准") { openBoardGeometryCalibrationOverlay() },
                        LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(5) }
                    )
                    boardCalibrationRow.addView(
                        overlayButton("空棋盘校准") { openBoardEmptyAppearanceCalibrationOverlay() },
                        LinearLayout.LayoutParams(0, dp(36), 1f)
                    )
                    panel.addView(boardCalibrationRow)
                    panel.addView(
                        overlayButton("棋子落点校准") { openUnitGroundPointCalibrationOverlay() },
                        LinearLayout.LayoutParams(-1, dp(36))
                    )
                    panel.addView(LinearLayout(this).apply {
                        tag = "shop_read_controls"
                        visibility = View.GONE
                        orientation = LinearLayout.HORIZONTAL
                        fun control(label: String, action: () -> Unit) {
                            addView(overlayButton(label, action = action),
                                LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(3) })
                        }
                        control("仅检查") { checkShopOnly() }
                        control("连检") { checkShopOnly(true) }
                        control("暂停") { recognition.performClick() }
                        control("展开") {
                            invalidateTrialContext()
                            setShopDocked(false)
                            showTrialStatus()
                        }
                        control("最小化") {
                            if (setShopDocked(false)) collapse.performClick()
                        }
                    })
                    shopDocked = false
                    overlay = panel

                    val params = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else {
                            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
                        },
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_SECURE,
                        PixelFormat.TRANSLUCENT
                    )
                    params.gravity = Gravity.TOP or Gravity.END
                    params.x = prefs.getInt("overlay_x", 20)
                    params.y = prefs.getInt("overlay_y", 180)
                    overlayParams = params
                    log("带识别控制按钮的悬浮助手已创建")
                }

                val panel = overlay ?: return@post
                if (!recognitionEnabled && shopDocked) setShopDocked(false)
                panel.background = createOverlayBackground(alphaPercent)
                showTrialStatus()
                val controls = if (panel.childCount >= 3) panel.getChildAt(2) as? LinearLayout else null
                val recognition = controls?.getChildAt(0) as? Button
                recognition?.text = if (recognitionEnabled) "暂停识别" else "开始识别"

                val params = overlayParams ?: WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else {
                        @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
                    },
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SECURE,
                    PixelFormat.TRANSLUCENT
                ).also {
                    it.gravity = Gravity.TOP or Gravity.END
                    it.x = prefs.getInt("overlay_x", 20)
                    it.y = prefs.getInt("overlay_y", 180)
                    overlayParams = it
                }

                if (overlayCollapsed) {
                    if (panel.isAttachedToWindow) windowManager?.removeView(panel)
                    val badge = compactBadge ?: TextView(this).apply {
                        text = "弈"
                        setTextSize(20f)
                        gravity = Gravity.CENTER
                        setTextColor(android.graphics.Color.WHITE)
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(android.graphics.Color.argb(alphaPercent * 255 / 100, 35, 105, 195))
                            setStroke(dp(1), android.graphics.Color.rgb(145, 190, 255))
                        }
                        elevation = dp(10).toFloat()
                        val touch = FloatArray(4)
                        setOnTouchListener { view, event ->
                            val p = overlayParams ?: return@setOnTouchListener false
                            when (event.action) {
                                MotionEvent.ACTION_DOWN -> {
                                    touch[0] = event.rawX
                                    touch[1] = event.rawY
                                    touch[2] = p.x.toFloat()
                                    touch[3] = p.y.toFloat()
                                    view.tag = false
                                    true
                                }
                                MotionEvent.ACTION_MOVE -> {
                                    val dx = event.rawX - touch[0]
                                    val dy = event.rawY - touch[1]
                                    if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(8)) view.tag = true
                                    if (view.tag == true) {
                                        p.x = (touch[2] - dx).toInt().coerceAtLeast(0)
                                        p.y = (touch[3] + dy).toInt().coerceAtLeast(0)
                                        try { windowManager?.updateViewLayout(view, p) } catch (_: Exception) {}
                                    }
                                    true                                }
                                MotionEvent.ACTION_UP -> {
                                    prefs.edit().putInt("overlay_x", p.x).putInt("overlay_y", p.y).apply()
                                    if (view.tag != true) {
                                        overlayCollapsed = false
                                        renderOverlay(lastOverlayMessage)
                                        log("用户点击圆形悬浮球展开助手")
                                    }
                                    true
                                }
                                MotionEvent.ACTION_CANCEL -> true
                                else -> true
                            }
                        }
                    }.also { compactBadge = it }
                    badge.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(android.graphics.Color.argb(alphaPercent * 255 / 100, 35, 105, 195))
                        setStroke(dp(1), android.graphics.Color.rgb(145, 190, 255))
                    }
                    val size = dp(52)
                    params.width = size
                    params.height = size
                    if (!badge.isAttachedToWindow) windowManager?.addView(badge, params)
                } else {
                    compactBadge?.let { if (it.isAttachedToWindow) windowManager?.removeView(it) }
                    params.width = WindowManager.LayoutParams.WRAP_CONTENT
                    params.height = WindowManager.LayoutParams.WRAP_CONTENT
                    if (!panel.isAttachedToWindow) windowManager?.addView(panel, params)
                }
            } catch (e: Exception) {
                log("悬浮窗更新失败：\${e.message}")
                // Never drop references to attached windows: doing so leaves an orphan
                // overlay that cannot be closed by later UI actions.
                try {
                    overlay?.let { if (it.isAttachedToWindow) windowManager?.removeView(it) }
                } catch (removeError: Exception) {
                    log("异常清理主悬浮窗失败：\${removeError.message}")
                }
                try {
                    compactBadge?.let { if (it.isAttachedToWindow) windowManager?.removeView(it) }
                } catch (removeError: Exception) {
                    log("异常清理圆形悬浮球失败：\${removeError.message}")
                }
                if (overlay?.isAttachedToWindow != true) {
                    overlay = null
                    overlayText = null
                    overlayParams = null
                }
                if (compactBadge?.isAttachedToWindow != true) compactBadge = null
            } finally {
                overlayRenderQueued.set(false)
            }
        }
    }

    private fun openBoardGeometryCalibrationOverlay() {
        if (!recognitionEnabled) {
            android.widget.Toast.makeText(this, "请先在悬浮窗开启识别，再进行棋盘校准。", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (ChessCoachAccessibilityService.foregroundStatusCode() != "target_game_foreground") {
            android.widget.Toast.makeText(this, "请先切回金铲铲真实对局，再打开棋盘校准。", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        mainHandler.post {
            if (serviceDestroyed || !overlayEnabled) return@post
            try {
                shopCalibrationOverlay?.dismiss()
                shopCalibrationOverlay = null
                shopCalibrationActive = false
                boardEmptyAppearanceCalibrationOverlay?.dismiss()
                boardEmptyAppearanceCalibrationOverlay = null
                unitGroundPointCalibrationOverlay?.dismiss()
                unitGroundPointCalibrationOverlay = null
                boardGeometryCalibrationOverlay?.dismiss()
                val wm = windowManager ?: (getSystemService(WINDOW_SERVICE) as WindowManager).also {
                    windowManager = it
                }
                val calibration = BoardGeometryCalibrationOverlay(
                    context = this,
                    windowManager = wm,
                    onDismissed = {
                        boardCalibrationActive = false
                        boardGeometryCalibrationOverlay = null
                        log("游戏内棋盘格位校准悬浮层已关闭")
                    },
                    onCalibrationSaved = {
                        lastBoardScanDiagnosticReason = null
                        recordAgentDiagnostic(
                            AgentDiagnosticEvent.Category.CAPTURE,
                            AgentDiagnosticEvent.Outcome.SUCCEEDED,
                            "board_geometry_calibration_saved"
                        )
                    }
                )
                boardCalibrationActive = true
                invalidateTrialContext()
                if (calibration.show()) {
                    boardGeometryCalibrationOverlay = calibration
                    recordAgentDiagnostic(
                        AgentDiagnosticEvent.Category.CAPTURE,
                        AgentDiagnosticEvent.Outcome.STARTED,
                        "board_geometry_calibration_opened"
                    )
                    log("游戏内棋盘格位校准已打开；使用三帧真实采集截图进行37点人工标注")
                } else {
                    boardCalibrationActive = false
                }
            } catch (error: Exception) {
                boardCalibrationActive = false
                boardGeometryCalibrationOverlay = null
                log("打开游戏内棋盘校准失败：${error.message}")
                android.widget.Toast.makeText(this, "打开棋盘校准失败。", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }


    private fun openBoardEmptyAppearanceCalibrationOverlay() {
        if (!recognitionEnabled) {
            android.widget.Toast.makeText(this, "请先在悬浮窗开启识别，再进行空棋盘校准。", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (ChessCoachAccessibilityService.foregroundStatusCode() != "target_game_foreground") {
            android.widget.Toast.makeText(this, "请先切回金铲铲真实对局，再进行空棋盘校准。", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        mainHandler.post {
            if (serviceDestroyed || !overlayEnabled) return@post
            try {
                shopCalibrationOverlay?.dismiss()
                shopCalibrationOverlay = null
                shopCalibrationActive = false
                boardGeometryCalibrationOverlay?.dismiss()
                boardGeometryCalibrationOverlay = null
                unitGroundPointCalibrationOverlay?.dismiss()
                unitGroundPointCalibrationOverlay = null
                boardEmptyAppearanceCalibrationOverlay?.dismiss()
                val wm = windowManager ?: (getSystemService(WINDOW_SERVICE) as WindowManager).also {
                    windowManager = it
                }
                val calibration = BoardEmptyAppearanceCalibrationOverlay(
                    context = this,
                    windowManager = wm,
                    onDismissed = {
                        boardCalibrationActive = false
                        boardEmptyAppearanceCalibrationOverlay = null
                        log("游戏内空棋盘外观校准悬浮层已关闭")
                    },
                    onCalibrationSaved = {
                        lastBoardScanDiagnosticReason = null
                        recordAgentDiagnostic(
                            AgentDiagnosticEvent.Category.CAPTURE,
                            AgentDiagnosticEvent.Outcome.SUCCEEDED,
                            "board_empty_appearance_calibration_saved"
                        )
                    }
                )
                boardCalibrationActive = true
                invalidateTrialContext()
                if (calibration.show()) {
                    boardEmptyAppearanceCalibrationOverlay = calibration
                    recordAgentDiagnostic(
                        AgentDiagnosticEvent.Category.CAPTURE,
                        AgentDiagnosticEvent.Outcome.STARTED,
                        "board_empty_appearance_calibration_opened"
                    )
                    log("游戏内空棋盘外观校准已打开；等待三帧人工确认和稳定性验证")
                } else {
                    boardCalibrationActive = false
                }
            } catch (error: Exception) {
                boardCalibrationActive = false
                boardEmptyAppearanceCalibrationOverlay = null
                log("打开空棋盘外观校准失败：" + (error.message ?: "unknown"))
                android.widget.Toast.makeText(this, "打开空棋盘校准失败。", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }


    private fun openUnitGroundPointCalibrationOverlay() {
        if (!recognitionEnabled) {
            android.widget.Toast.makeText(this, "请先在悬浮窗开启识别，再进行棋子落点校准。", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (ChessCoachAccessibilityService.foregroundStatusCode() != "target_game_foreground") {
            android.widget.Toast.makeText(this, "请先切回金铲铲真实对局，再进行棋子落点校准。", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        mainHandler.post {
            if (serviceDestroyed || !overlayEnabled) return@post
            try {
                shopCalibrationOverlay?.dismiss()
                shopCalibrationOverlay = null
                shopCalibrationActive = false
                boardGeometryCalibrationOverlay?.dismiss()
                boardGeometryCalibrationOverlay = null
                boardEmptyAppearanceCalibrationOverlay?.dismiss()
                boardEmptyAppearanceCalibrationOverlay = null
                unitGroundPointCalibrationOverlay?.dismiss()
                val wm = windowManager ?: (getSystemService(WINDOW_SERVICE) as WindowManager).also {
                    windowManager = it
                }
                val calibration = UnitGroundPointCalibrationOverlay(
                    context = this,
                    windowManager = wm,
                    onDismissed = {
                        boardCalibrationActive = false
                        boardUnitTemporalTracker.reset()
                        unitGroundPointCalibrationOverlay = null
                        log("游戏内棋子落点校准悬浮层已关闭")
                    },
                    onCalibrationSaved = {
                        lastBoardScanDiagnosticReason = null
                        recordAgentDiagnostic(
                            AgentDiagnosticEvent.Category.CAPTURE,
                            AgentDiagnosticEvent.Outcome.SUCCEEDED,
                            "unit_ground_point_calibration_saved"
                        )
                    }
                )
                boardCalibrationActive = true
                invalidateTrialContext()
                boardUnitTemporalTracker.reset()
                if (calibration.show()) {
                    unitGroundPointCalibrationOverlay = calibration
                    recordAgentDiagnostic(
                        AgentDiagnosticEvent.Category.CAPTURE,
                        AgentDiagnosticEvent.Outcome.STARTED,
                        "unit_ground_point_calibration_opened"
                    )
                    log("游戏内棋子落点校准已打开；使用三帧真实采集截图人工配对血条与格位")
                } else {
                    boardCalibrationActive = false
                }
            } catch (error: Exception) {
                boardCalibrationActive = false
                unitGroundPointCalibrationOverlay = null
                log("打开棋子落点校准失败：" + (error.message ?: "unknown"))
                android.widget.Toast.makeText(this, "打开棋子落点校准失败。", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun openShopCalibrationOverlay() {
        if (!recognitionEnabled) {
            android.widget.Toast.makeText(this, "请先在悬浮窗开启识别，再进行商店校准。", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (ChessCoachAccessibilityService.foregroundStatusCode() != "target_game_foreground") {
            android.widget.Toast.makeText(this, "请先切回金铲铲对局，再打开商店校准。", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (!LatestCapturePreview.hasPreview(5_000L)) {
            android.widget.Toast.makeText(this, "游戏画面已过期。请在对局中等待画面更新后再打开校准。", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        mainHandler.post {
            if (serviceDestroyed || !overlayEnabled) return@post
            try {
                boardGeometryCalibrationOverlay?.dismiss()
                boardGeometryCalibrationOverlay = null
                boardEmptyAppearanceCalibrationOverlay?.dismiss()
                boardEmptyAppearanceCalibrationOverlay = null
                unitGroundPointCalibrationOverlay?.dismiss()
                unitGroundPointCalibrationOverlay = null
                boardCalibrationActive = false
                val wm = windowManager ?: (getSystemService(WINDOW_SERVICE) as WindowManager).also { windowManager = it }
                shopCalibrationOverlay?.dismiss()
                val calibration = ShopCalibrationOverlay(
                    context = this,
                    windowManager = wm,
                    onDismissed = {
                        shopCalibrationActive = false
                        shopCalibrationOverlay = null
                        log("游戏内商店校准悬浮层已关闭")
                    },
                    onCalibrationSaved = {
                        lastShopQualityDiagnosticReason = null
                        lastShopAnalysisDiagnosticReason = null
                        recordAgentDiagnostic(
                            AgentDiagnosticEvent.Category.CAPTURE,
                            AgentDiagnosticEvent.Outcome.SUCCEEDED,
                            "shop_calibration_saved"
                        )
                    }
                )
                shopCalibrationActive = true
                invalidateTrialContext()
                if (calibration.show()) {
                    shopCalibrationOverlay = calibration
                    recordAgentDiagnostic(AgentDiagnosticEvent.Category.CAPTURE, AgentDiagnosticEvent.Outcome.STARTED, "shop_calibration_opened")
                    log("游戏内商店校准悬浮层已打开；暂停画面识别发布，游戏Activity保持在底层")
                } else {
                    shopCalibrationActive = false
                }
            } catch (error: Exception) {
                log("打开游戏内商店校准失败：${error.message}")
                android.widget.Toast.makeText(this, "打开商店校准失败。", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showOverlay(message: String) {
        if (serviceDestroyed) return
        // The in-game surface is a control/status surface, not a text-advice coach.
        val status = if (recognitionEnabled) "识别运行中" else "识别已暂停"
        lastOverlayMessage = status
        if (!overlayEnabled) return
        renderOverlay(status)
    }

    private fun recordAgentDiagnostic(
        category: AgentDiagnosticEvent.Category,
        outcome: AgentDiagnosticEvent.Outcome,
        reasonCode: String,
        frameAgeMs: Long? = null
    ) {
        try {
            agentDiagnosticJournal.record(
                AgentDiagnosticEvent(
                    timestampEpochMs = System.currentTimeMillis(),
                    category = category,
                    outcome = outcome,
                    reasonCode = reasonCode,
                    frameAgeMs = frameAgeMs
                )
            )
        } catch (_: Exception) {
            // Diagnostics must never interrupt capture or game-facing behavior.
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

    private fun maybeLogCaptureMetrics() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastCaptureMetricsLogAt >= CAPTURE_METRICS_LOG_INTERVAL_MS) {
            lastCaptureMetricsLogAt = now
            logCaptureMetrics("periodic")
        }
    }

    private fun logCaptureMetrics(reason: String) {
        val snapshot = capturePipelineMetrics.snapshot()
        log("CAPTURE_PIPELINE_METRICS reason=$reason " + snapshot.toLogFields(System.currentTimeMillis()))
        // At the existing reporting interval, capture only bounded aggregate timings.
        // No frame content, per-frame file writes, or changes to publication gates.
        trialQuoteMetrics.diagnostic()?.let { code ->
            recordAgentDiagnostic(AgentDiagnosticEvent.Category.CAPTURE,
                AgentDiagnosticEvent.Outcome.UNKNOWN, code)
        }
        snapshot.bitmapDiagnostic()?.let { code ->
            recordAgentDiagnostic(AgentDiagnosticEvent.Category.CAPTURE,
                AgentDiagnosticEvent.Outcome.UNKNOWN, code)
        }
    }

    private fun setRecognitionEnabled(enabled: Boolean, source: String) {
        if (!enabled) {
            trial = ShopTrial()
            mainHandler.post { if (autoOnce?.gate !== trial) stopAuto("识别已暂停")
                if (autoOnce == null) autoButton?.text = "长按开启 · 五格自动买一次（30 秒）" }
            probeRequest = null
            mainHandler.post { if (!recognitionEnabled && shopDocked) setShopDocked(false) }
            pendingTrial = null
        }
        if (!enabled || !recognitionEnabled) lastOcrTime = 0L
        agentFramePublicationGate.setEnabled(enabled)
        lastHudAvailability = null
        lastTrialTimingMs = 0L
        lastShopCoverage = null
        if (!enabled) {
            shopCalibrationActive = false
            shopRowStabilityTracker.reset()
            boardUnitTemporalTracker.reset()
            frameChangeMonitor.reset()
            mainHandler.post {
                shopCalibrationOverlay?.dismiss()
                shopCalibrationOverlay = null
                boardGeometryCalibrationOverlay?.dismiss()
                boardGeometryCalibrationOverlay = null
                boardEmptyAppearanceCalibrationOverlay?.dismiss()
                boardEmptyAppearanceCalibrationOverlay = null
                unitGroundPointCalibrationOverlay?.dismiss()
                unitGroundPointCalibrationOverlay = null
                boardCalibrationActive = false
            }
        }
        getSharedPreferences("coach_settings", MODE_PRIVATE).edit()
            .putBoolean("recognition_enabled", enabled).apply()
        log(source + if (enabled) "开启对局识别" else "暂停对局识别")
        if (!enabled) logCaptureMetrics("recognition_paused")
        recordAgentDiagnostic(
            AgentDiagnosticEvent.Category.CAPTURE,
            if (enabled) AgentDiagnosticEvent.Outcome.STARTED else AgentDiagnosticEvent.Outcome.STOPPED,
            if (enabled) "recognition_enabled" else "recognition_paused"
        )
    }

    private fun releaseCapture(stopProjection: Boolean) {
        logCaptureMetrics("capture_release")
        lastOcrTime = 0L
        lastHudAvailability = null
        agentFramePublicationGate.setEnabled(false)
        trial = ShopTrial()
        probeRequest = null
        pendingTrial = null
        getSharedPreferences("coach_settings", MODE_PRIVATE).edit()
            .putBoolean("recognition_enabled", false).apply()
        shopRowStabilityTracker.reset()
        boardUnitTemporalTracker.reset()
        frameChangeMonitor.reset()
        val endingCaptureSessionId = captureSessionId
        captureSessionId = null
        if (endingCaptureSessionId != null) {
            LatestCapturePreview.endCaptureSession(endingCaptureSessionId)
        } else {
            LatestCapturePreview.clear()
        }
        shopCalibrationOverlay?.dismiss()
        shopCalibrationOverlay = null
        boardGeometryCalibrationOverlay?.dismiss()
        boardGeometryCalibrationOverlay = null
        boardEmptyAppearanceCalibrationOverlay?.dismiss()
        boardEmptyAppearanceCalibrationOverlay = null
        unitGroundPointCalibrationOverlay?.dismiss()
        unitGroundPointCalibrationOverlay = null
        shopCalibrationActive = false
        boardCalibrationActive = false
        try {
            virtualDisplay?.release()
        } catch (_: Exception) {
        }
        virtualDisplay = null

        displayListener?.let {
            try {
                (getSystemService(DISPLAY_SERVICE) as DisplayManager).unregisterDisplayListener(it)
            } catch (_: Exception) {
            }
        }
        displayListener = null

        try {
            imageReader?.setOnImageAvailableListener(null, null)
            imageReader?.close()
        } catch (_: Exception) {
        }
        imageReader = null
        captureWidth = 0
        captureHeight = 0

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
        serviceDestroyed = true
        stopAuto("服务已关闭")
        autoButton = null
        mainHandler.removeCallbacks(refreshQuoteHint)
        // Old callbacks must not disable a gesture from a replacement service.
        trialDispatchInFlight = null
        ChessCoachAccessibilityService.setAutomationEnabled(false)
        mainHandler.removeCallbacks(accessibilityHealthPoll)
        overlayEnabled = false
        log("服务销毁")
        recordAgentDiagnostic(AgentDiagnosticEvent.Category.LIFECYCLE, AgentDiagnosticEvent.Outcome.STOPPED, "capture_service_destroyed")

        shopCalibrationOverlay?.dismiss()
        shopCalibrationOverlay = null
        boardGeometryCalibrationOverlay?.dismiss()
        boardGeometryCalibrationOverlay = null
        boardEmptyAppearanceCalibrationOverlay?.dismiss()
        boardEmptyAppearanceCalibrationOverlay = null
        unitGroundPointCalibrationOverlay?.dismiss()
        unitGroundPointCalibrationOverlay = null
        releaseCapture(true)

        if (recognizerCreated) {
            try {
                recognizer.close()
            } catch (_: Exception) {
            }
        }

        try {
            agentNetworkMonitor?.close()
        } catch (_: Exception) {
            recordAgentDiagnostic(
                AgentDiagnosticEvent.Category.NETWORK,
                AgentDiagnosticEvent.Outcome.FAILED,
                "network_monitor_close_failed"
            )
        } finally {
            agentNetworkMonitor = null
        }

        val engineToRelease = paddleOcrEngine
        paddleOcrEngine = null
        mainHandler.removeCallbacks(refreshTrialStatus)
        serviceScope.cancel()
        if (engineToRelease != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    engineToRelease.release()
                } catch (_: Exception) {
                }
            }
        }

        mainHandler.post {
            try {
                overlay?.let { if (it.isAttachedToWindow) windowManager?.removeView(it) }
            } catch (e: Exception) {
                log("服务销毁时移除主悬浮窗失败：\${e.message}")
            }
            try {
                compactBadge?.let { if (it.isAttachedToWindow) windowManager?.removeView(it) }
            } catch (e: Exception) {
                log("服务销毁时移除圆形悬浮球失败：\${e.message}")
            }
            if (overlay?.isAttachedToWindow != true) {
                overlay = null
                overlayText = null
                overlayParams = null
            }
            if (compactBadge?.isAttachedToWindow != true) compactBadge = null
        }

        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CAPTURE_METRICS_LOG_INTERVAL_MS = 15_000L
    }
}