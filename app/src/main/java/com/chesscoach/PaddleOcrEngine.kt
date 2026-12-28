package com.chesscoach

import android.content.Context
import android.graphics.Bitmap
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCR
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.model.OCRRunResult
import com.paddle.ocr.util.OpenCVUtils

/**
 * Thin app adapter around PaddlePaddle's official Android PP-OCRv6 SDK.
 * Model assets are pinned and downloaded by scripts/download_ppocrv6_models.sh.
 */
class PaddleOcrEngine(context: Context) {
    private val appContext = context.applicationContext
    private var engine: PaddleOCR? = null

    val isReady: Boolean
        get() = engine != null

    val coldLoadTimeMs: Long
        get() = engine?.coldLoadTimeMs ?: 0L

    suspend fun initialize() {
        check(OpenCVUtils.init(appContext)) { "OpenCV native library failed to load" }
        engine = PaddleOCR.create(
            context = appContext,
            config = PaddleOCRConfig(
                detLimitSideLen = 736,
                detLimitType = "min",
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

    suspend fun recognize(bitmap: Bitmap): OCRRunResult {
        val readyEngine = checkNotNull(engine) { "PP-OCRv6 is not initialized" }
        return readyEngine.recognize(bitmap)
    }

    suspend fun release() {
        engine?.release()
        engine = null
    }
}
