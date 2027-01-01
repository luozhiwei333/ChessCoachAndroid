package com.chesscoach

import android.content.Context
import android.graphics.Bitmap
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCR
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.model.OCRRunResult
import com.paddle.ocr.util.OpenCVUtils
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Thin app adapter around PaddlePaddle's official Android PP-OCRv6 SDK.
 * Model assets are pinned and downloaded by scripts/download_ppocrv6_models.sh.
 */
class PaddleOcrEngine(context: Context) {
    private val appContext = context.applicationContext
    // Cancellation does not interrupt a native ORT call. Service teardown
    // must wait for either full-frame or single-line inference to return.
    private val sessionLock = Mutex()
    @Volatile private var engine: PaddleOCR? = null

    val isReady: Boolean
        get() = engine != null

    val coldLoadTimeMs: Long
        get() = engine?.coldLoadTimeMs ?: 0L

    suspend fun initialize() {
        check(OpenCVUtils.init(appContext)) { "OpenCV native library failed to load" }
        engine = PaddleOCR.create(
            context = appContext,
            config = PaddleOCRConfig(
                // Cap the detector only. QuadTextCrop still reads the original pixels.
                detLimitSideLen = LiveOcrBudget.DETECTOR_LONG_EDGE,
                detLimitType = "max",
                detMaxSideLimit = 4000,
                detThresh = 0.20f,
                detBoxThresh = 0.45f,
                detUnclipRatio = 1.4f,
                recScoreThresh = 0.0f,
                recBatchSize = 1
            ),
            engineConfig = EngineConfig(numThreads = 4),
            detModelAssetPath = "models/det/inference.onnx",
            recModelAssetPath = "models/rec/inference.onnx",
            recConfigAssetPath = "models/rec/inference.yml"
        )
    }

    suspend fun recognize(bitmap: Bitmap): OCRRunResult = sessionLock.withLock {
        checkNotNull(engine) { "PP-OCRv6 is not initialized" }.recognize(bitmap)
    }

    internal suspend fun recognizeGuarded(bitmap: Bitmap, abortReason: () -> String?): OCRRunResult = sessionLock.withLock {
        checkNotNull(engine) { "PP-OCRv6 is not initialized" }.recognizeGuarded(bitmap, abortReason)
    }

    internal suspend fun recognizeLine(source: Bitmap, box: MobileHudCrop): Pair<String, Float>? =
        recognizeLineBounds(source, box.left, box.top, box.right, box.bottom)

    internal suspend fun recognizeLineBounds(source: Bitmap, left: Int, top: Int, right: Int, bottom: Int): Pair<String, Float>? =
        sessionLock.withLock {
            val ready = engine ?: return@withLock null
            if (left !in 0 until right || right > source.width ||
                top !in 0 until bottom || bottom > source.height) return@withLock null
            val crop = Bitmap.createBitmap(source, left, top, right - left, bottom - top)
            try {
                ready.recognizeLine(crop)
            } finally {
                if (crop !== source) crop.recycle()
            }
        }

    suspend fun release() = sessionLock.withLock {
        val current = engine
        engine = null
        current?.release()
        Unit
    }
}
