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

import android.graphics.Bitmap
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.model.OCRBox
import com.paddle.ocr.postprocess.DBPostProcessor
import com.paddle.ocr.preprocess.DetPreprocessResult
import com.paddle.ocr.preprocess.DetPreprocessor
import org.opencv.core.Mat

class DetectionEngine(
    private val ortManager: ORTSessionManager,
    private val config: PaddleOCRConfig,
) {
    data class DetectionResult(
        val boxes: List<OCRBox>,
        val preprocessMs: Long,
        val inferenceMs: Long,
        val postprocessMs: Long,
        val timeMs: Long,
        val inputShape: List<Int>,
    )

    fun detect(bitmap: Bitmap): DetectionResult {
        return detect(null) {
            DetPreprocessor.preprocess(
                bitmap,
                config.detLimitSideLen,
                config.detLimitType,
                config.detMaxSideLimit,
                config.detImgMode,
            )
        }
    }

    fun detect(src: Mat): DetectionResult = detect(src, null)

    internal fun detect(src: Mat, guard: OcrWorkGuard?): DetectionResult {
        return detect(guard) {
            DetPreprocessor.preprocess(
                src,
                config.detLimitSideLen,
                config.detLimitType,
                config.detMaxSideLimit,
                config.detImgMode,
            )
        }
    }

    private fun detect(guard: OcrWorkGuard?, preprocessor: () -> DetPreprocessResult): DetectionResult {
        val phases = RecognitionStages.runDetection(
            guard = guard,
            prepare = preprocessor,
            infer = { ortManager.runDetection(it.tensorData, it.shape, guard) },
            postprocess = { preResult, (outputData, outputShape) ->
                DBPostProcessor.process(
                    pred = outputData,
                    predShape = outputShape,
                    thresh = config.detThresh,
                    boxThresh = config.detBoxThresh,
                    unclipRatio = config.detUnclipRatio,
                    maxCandidates = config.detMaxCandidates,
                    useDilation = config.detUseDilation,
                    scoreMode = config.detScoreMode,
                    boxType = config.detBoxType,
                    originalH = preResult.originalH,
                    originalW = preResult.originalW,
                )
            },
        )
        val preResult = phases.preprocessed
        return DetectionResult(
            boxes = phases.decoded,
            preprocessMs = phases.preprocessMs,
            inferenceMs = phases.inferenceMs,
            postprocessMs = phases.postprocessMs,
            timeMs = phases.preprocessMs + phases.inferenceMs + phases.postprocessMs,
            inputShape = listOf(1, 3, preResult.shape[2].toInt(), preResult.shape[3].toInt()),
        )
    }
}
