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

import com.paddle.ocr.postprocess.CTCDecoder
import com.paddle.ocr.preprocess.RecPreprocessor
import org.opencv.core.Mat

class RecognitionEngine(
    private val ortManager: ORTSessionManager,
    private val characterList: List<String>,
) {
    data class RecognitionResult(
        val texts: List<Pair<String, Float>>,
        val preprocessMs: Long,
        val inferenceMs: Long,
        val postprocessMs: Long,
        val timeMs: Long,
        val inputShape: List<Int>,
    )

    fun recognize(crops: List<Mat>): RecognitionResult = recognize(crops, null)

    internal fun recognize(crops: List<Mat>, guard: OcrWorkGuard?): RecognitionResult {
        val phases = RecognitionStages.run(
            guard = guard,
            prepare = { RecPreprocessor.preprocessBatch(crops) },
            infer = { ortManager.runRecognition(it.tensorData, it.shape, guard) },
            decode = { (outputData, outputShape) -> CTCDecoder.decode(outputData, outputShape, characterList) },
        )
        val inputShape = phases.preprocessed.shape.map { it.toInt() }
        val timeMs = phases.preprocessMs + phases.inferenceMs + phases.postprocessMs
        return RecognitionResult(
            texts = phases.decoded,
            preprocessMs = phases.preprocessMs,
            inferenceMs = phases.inferenceMs,
            postprocessMs = phases.postprocessMs,
            timeMs = timeMs,
            inputShape = inputShape,
        )
    }
}
