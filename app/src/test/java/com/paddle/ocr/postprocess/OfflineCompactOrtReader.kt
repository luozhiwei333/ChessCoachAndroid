package com.paddle.ocr.postprocess

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo

/**
 * Offline/test-only bridge from the pinned ORT 1.21.1 Result to the strict compact
 * protocol. No production caller, model loading, fallback, or decision linkage.
 *
 * Caller owns Session/Result and must hold them open during read(). No concurrent
 * close is supported. The returned snapshot holds only copied Java arrays and a
 * copied dictionary; it may be decoded after Result, input and Session close.
 */
internal object OfflineCompactOrtReader {
    private const val INDEX = "cc_ctc_first_argmax"
    private const val PROBABILITY = "cc_ctc_max_probability"
    private const val FINITE = "cc_ctc_all_finite"
    private val NAMES = setOf(INDEX, PROBABILITY, FINITE)
    private const val MAX_BATCH = 4
    private const val MAX_STEPS = 3200L
    private const val MAX_CLASSES = 18_710

    /** Inspect ALL model outputs before a future caller requests any subset. */
    fun validateOutputNames(session: OrtSession) {
        require(session.outputNames == NAMES) { "Unexpected compact model output names" }
    }

    internal class Snapshot(
        private val indices: LongArray,
        private val indexShape: LongArray,
        private val probabilities: FloatArray,
        private val probabilityShape: LongArray,
        private val sentinel: LongArray,
        private val sentinelShape: LongArray,
        private val expectedBatch: Int,
        private val expectedClasses: Int,
        private val dictionary: List<String>,
    ) {
        /** Test-only full winner comparison, including blank/repeated timesteps.
         * Never exposes the snapshot's owned arrays or native resources.
         */
        fun matchesWinners(shape: LongArray, expectedIndices: LongArray, expectedProbabilities: FloatArray): Boolean =
            indexShape.contentEquals(shape) &&
                indices.contentEquals(expectedIndices) &&
                probabilities.size == expectedProbabilities.size &&
                probabilities.indices.all { probabilities[it].toRawBits() == expectedProbabilities[it].toRawBits() }

        fun decode(): List<Pair<String, Float>> = OfflineCompactCtcProtocol.decode(
            indices, indexShape, probabilities, probabilityShape, sentinel, sentinelShape,
            expectedBatch, expectedClasses, dictionary,
        )
    }

    private fun namedTensor(
        result: OrtSession.Result,
        name: String,
        type: OnnxJavaType,
        nativeType: TensorInfo.OnnxTensorType,
    ): OnnxTensor {
        val value = result.get(name).orElseThrow {
            IllegalArgumentException("Missing compact output: $name")
        }
        val tensor = value as? OnnxTensor
            ?: throw IllegalArgumentException("Not a tensor: $name")
        val info = tensor.info
        // getFloatBuffer() can convert FP16/BF16. Those are NOT valid FP32 outputs.
        require(info.type == type && info.onnxType == nativeType) { "Wrong compact output type: $name" }
        return tensor
    }

    private fun longs(tensor: OnnxTensor, count: Int): LongArray {
        val buffer = requireNotNull(tensor.longBuffer)
        require(buffer.position() == 0 && buffer.limit() == count && buffer.capacity() == count) {
            "Compact INT64 buffer size mismatch"
        }
        // Deliberately copy even though pinned ORT getLongBuffer() returns a heap copy.
        // This test bridge never retains a tensor, Buffer, or its backing array.
        return LongArray(count).also { buffer.get(it) }
    }

    private fun floats(tensor: OnnxTensor, count: Int): FloatArray {
        val buffer = requireNotNull(tensor.floatBuffer)
        require(buffer.position() == 0 && buffer.limit() == count && buffer.capacity() == count) {
            "Compact FLOAT buffer size mismatch"
        }
        return FloatArray(count).also { buffer.get(it) }
    }

    fun read(
        result: OrtSession.Result,
        expectedBatch: Int,
        expectedClasses: Int,
        characterList: List<String>,
    ): Snapshot {
        // The class count is trusted model/manifest input, not inferable from a
        // compact winner tensor. Future production must separately authenticate
        // the derived graph's SHA, Softmax width, and finite-sentinel semantics.
        require(expectedBatch in 1..MAX_BATCH && expectedClasses in 2..MAX_CLASSES)
        require(characterList.size == expectedClasses - 1)
        val dictionary = characterList.toList()

        require(result.size() == NAMES.size) { "Unexpected compact output count" }
        val ix = namedTensor(result, INDEX, OnnxJavaType.INT64,
            TensorInfo.OnnxTensorType.ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64)
        val p = namedTensor(result, PROBABILITY, OnnxJavaType.FLOAT,
            TensorInfo.OnnxTensorType.ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT)
        val f = namedTensor(result, FINITE, OnnxJavaType.INT64,
            TensorInfo.OnnxTensorType.ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64)

        val indexShape = ix.info.shape.copyOf()
        val probabilityShape = p.info.shape.copyOf()
        val sentinelShape = f.info.shape.copyOf()
        // Validate bounded actual TensorInfo before ANY potentially allocating read.
        require(indexShape.size == 2 && probabilityShape.contentEquals(indexShape))
        require(indexShape[0] == expectedBatch.toLong() && indexShape[1] in 1L..MAX_STEPS)
        require(sentinelShape.contentEquals(longArrayOf(1L)))
        val count = expectedBatch * indexShape[1].toInt() // <= 12800
        require(ix.info.numElements == count.toLong() && p.info.numElements == count.toLong())
        require(f.info.numElements == 1L)

        val sentinel = longs(f, 1)
        require(sentinel[0] == 1L) { "Compact whole-batch finite attestation failed" }
        val indices = longs(ix, count)
        val probabilities = floats(p, count)
        for (i in 0 until count) {
            require(indices[i] in 0L until expectedClasses.toLong()) { "Compact class index invalid" }
            require(probabilities[i].isFinite() && probabilities[i] in 0f..1f) {
                "Compact winning probability invalid"
            }
        }
        // No native resources retained. The existing strict decoder performs its
        // complete validation again when the snapshot is decoded; never emit a partial batch.
        return Snapshot(indices, indexShape, probabilities, probabilityShape,
            sentinel, sentinelShape, expectedBatch, expectedClasses, dictionary)
    }
}
