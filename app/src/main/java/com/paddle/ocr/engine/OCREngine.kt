// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.paddle.ocr.engine

import android.content.Context
import android.graphics.Bitmap
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.model.ModelConfig
import com.paddle.ocr.model.OCRError
import com.paddle.ocr.model.OCRResult
import com.paddle.ocr.postprocess.BoxSorter
import com.paddle.ocr.postprocess.QuadTextCrop
import com.paddle.ocr.preprocess.RecognitionWidthPlan
import com.paddle.ocr.util.BitmapUtils

class OCREngine(
    context: Context,
    private val config: PaddleOCRConfig,
    engineConfig: EngineConfig,
    detModelAsset: String = "models/det/inference.onnx",
    recModelAsset: String = "models/rec/inference.onnx",
    recConfigAsset: String = "models/rec/inference.yml",
) {
    private val ortManager = ORTSessionManager(context, engineConfig)
    private val detectionEngine: DetectionEngine
    private val recognitionEngine: RecognitionEngine
    val coldLoadTimeMs: Long get() = ortManager.coldLoadTimeMs

    init {
        val configured = try {
            ortManager.loadModels(detModelAsset, recModelAsset)
            val recModelConfig = ModelConfig.parse(context, recConfigAsset)
            recModelConfig
        } catch (t: Throwable) {
            ortManager.release()
            throw t
        }
        detectionEngine = DetectionEngine(ortManager, config)
        recognitionEngine = RecognitionEngine(ortManager, configured.characterList)
    }

    fun run(bitmap: Bitmap): OCREngineResult = runWithOwnedMat(BitmapUtils.bitmapToBGRMat(bitmap))

    internal fun runGuarded(bitmap: Bitmap, abortReason: () -> String?): OCREngineResult {
        val guard = OcrWorkGuard(abortReason)
        guard.check("before_bitmap")
        val srcMat = BitmapUtils.bitmapToBGRMat(bitmap)
        return runWithOwnedMat(srcMat, guard, exactWidthGrouping = true)
    }

    // ChessCoach extension: the caller already located a single small line.
    // Reuse the loaded model and decoder without another full detection pass.
    internal fun recognizeLine(bitmap: Bitmap): Pair<String, Float>? {
        val mat = BitmapUtils.bitmapToBGRMat(bitmap)
        return try {
            if (mat.empty()) null else recognitionEngine.recognize(listOf(mat)).texts.singleOrNull()
        } finally {
            mat.release()
        }
    }

    fun run(imageBytes: ByteArray): OCREngineResult {
        val srcMat = BitmapUtils.imdecodeBGR(imageBytes)
        if (srcMat.empty()) {
            srcMat.release()
            throw OCRError.InvalidImage()
        }
        return runWithOwnedMat(srcMat)
    }

    private fun runWithOwnedMat(srcMat: org.opencv.core.Mat, guard: OcrWorkGuard = OcrWorkGuard { null },
                                exactWidthGrouping: Boolean = false): OCREngineResult {
        return try {
            run(srcMat, guard, exactWidthGrouping)
        } finally {
            srcMat.release()
        }
    }

    private fun run(srcMat: org.opencv.core.Mat, guard: OcrWorkGuard, exactWidthGrouping: Boolean): OCREngineResult {
        val totalStart = System.currentTimeMillis()
        guard.check("before_detection")
        val detResult = detectionEngine.detect(srcMat, guard)
        guard.recordDetection(detResult.timeMs)
        guard.check("after_detection")
        val boxes = detResult.boxes

        if (boxes.isEmpty()) {
            val elapsed = System.currentTimeMillis() - totalStart
            return OCREngineResult(
                results = emptyList(),
                detectionTimeMs = detResult.timeMs,
                recognitionTimeMs = 0,
                totalTimeMs = elapsed,
                lineCount = 0,
                detPreprocessMs = detResult.preprocessMs,
                detInferenceMs = detResult.inferenceMs,
                detPostprocessMs = detResult.postprocessMs,
                detInputShape = detResult.inputShape,
                coldLoadTimeMs = ortManager.coldLoadTimeMs,
                recOrtTiming = guard.recognitionOrtTiming(),
            )
        }

        // 2. Sort boxes
        val sortedBoxes = BoxSorter.sortInReadingOrder(boxes)

        // 3. Crop and recognize text regions
        var totalRecPreMs = 0L
        var totalRecInfMs = 0L
        var totalRecPostMs = 0L
        var totalRecMs = 0L
        val allResults = mutableListOf<OCRResult>()
        val recInputShapes = mutableListOf<List<Int>>()
        val perLineRecMs = mutableListOf<Long>()
        val batchSize = config.recBatchSize.coerceAtLeast(1)
        // Look ahead at most 16 raw regions and bound their total pixel buffer.
        // Each native inference still takes at most four identical resized widths.
        val lookahead = if (exactWidthGrouping) RecognitionWidthPlan.MAX_LOOKAHEAD else batchSize

        var i = 0
        while (i < sortedBoxes.size) {
            guard.check("before_crop_batch")
            val batchCrops = mutableListOf<org.opencv.core.Mat>()
            val batchBoxIndices = mutableListOf<Int>()
            var next = i
            var rawPixels = 0L
            try {
                while (next < sortedBoxes.size && batchCrops.size < lookahead &&
                    (!exactWidthGrouping || next-i < lookahead)) {
                    guard.check("before_crop")
                    val crop = QuadTextCrop.crop(srcMat, sortedBoxes[next])
                    if (crop.rows() > 0 && crop.cols() > 0) {
                        val pixels = crop.rows().toLong()*crop.cols()
                        if (exactWidthGrouping && !RecognitionWidthPlan.canBuffer(rawPixels,pixels,batchCrops.size)) {
                            // Keep every box. This crop is released and retried as the
                            // first item of the next group, not silently omitted.
                            crop.release()
                            break
                        }
                        batchCrops.add(crop)
                        batchBoxIndices.add(next)
                        rawPixels += pixels
                    } else {
                        crop.release()
                    }
                    next++
                }
                if (batchCrops.isNotEmpty()) {
                    val groups = if (exactWidthGrouping) {
                        RecognitionWidthPlan.groups(batchCrops.map {
                            RecognitionWidthPlan.width(it.cols(),it.rows())
                        })
                    } else listOf(batchCrops.indices.toList())
                    val chunkResults = mutableListOf<Pair<Int,OCRResult>>()
                    for (group in groups) {
                        guard.check("before_recognition")
                        val batchResult = recognitionEngine.recognize(group.map { batchCrops[it] }, guard)
                        // Stage runner records each completed phase, including an
                        // inference whose result arrived after the deadline.
                        guard.check("after_recognition")
                        check(batchResult.texts.size == group.size) { "OCR batch output count mismatch" }
                        totalRecPreMs += batchResult.preprocessMs
                        totalRecInfMs += batchResult.inferenceMs
                        totalRecPostMs += batchResult.postprocessMs
                        totalRecMs += batchResult.timeMs
                        recInputShapes.add(batchResult.inputShape)
                        // A mixed sequence of singleton and grouped calls is not a
                        // complete per-line timing series, so do not publish it as one.
                        if (!exactWidthGrouping && batchSize == 1) perLineRecMs.add(batchResult.timeMs)
                        for (j in batchResult.texts.indices) {
                            val boxIdx = batchBoxIndices[group[j]]
                            val (text, confidence) = batchResult.texts[j]
                            if (confidence >= config.recScoreThresh) {
                                chunkResults.add(boxIdx to OCRResult(
                                    box = sortedBoxes[boxIdx],
                                    text = text,
                                    confidence = confidence,
                                ))
                            }
                        }
                    }
                    // Regrouping must not change the association or reading order.
                    allResults.addAll(chunkResults.sortedBy { it.first }.map { it.second })
                }
            } finally {
                batchCrops.forEach { it.release() }
            }
            i = next
        }

        guard.check("after_all_batches")
        val totalElapsed = System.currentTimeMillis() - totalStart
        val pipelineOverhead = totalElapsed - detResult.timeMs - totalRecMs

        return OCREngineResult(
            results = allResults,
            detectionTimeMs = detResult.timeMs,
            recognitionTimeMs = totalRecMs,
            totalTimeMs = totalElapsed,
            lineCount = allResults.size,
            detPreprocessMs = detResult.preprocessMs,
            detInferenceMs = detResult.inferenceMs,
            detPostprocessMs = detResult.postprocessMs,
            recPreprocessMs = totalRecPreMs,
            recInferenceMs = totalRecInfMs,
            recPostprocessMs = totalRecPostMs,
            pipelineOverheadMs = pipelineOverhead,
            coldLoadTimeMs = ortManager.coldLoadTimeMs,
            detInputShape = detResult.inputShape,
            recInputShapes = recInputShapes,
            perLineRecMs = perLineRecMs,
            recOrtTiming = guard.recognitionOrtTiming(),
        )
    }

    fun release() {
        ortManager.release()
    }
}
