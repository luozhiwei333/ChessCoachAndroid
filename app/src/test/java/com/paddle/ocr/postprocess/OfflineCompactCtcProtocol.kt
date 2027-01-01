package com.paddle.ocr.postprocess

/**
 * Offline/test-only compact CTC host contract. No production callers or graph
 * deployment. A trusted derived graph must attest that the ENTIRE dense output
 * was finite; any failure invalidates the entire batch before decoding.
 */
internal object OfflineCompactCtcProtocol {
    private const val MAX_BATCH = 4
    private const val MAX_STEPS = 3200
    private const val MAX_CLASSES = 18_710

    fun decode(
        indices: LongArray,
        indexShape: LongArray,
        probabilities: FloatArray,
        probabilityShape: LongArray,
        finiteSentinel: LongArray,
        finiteShape: LongArray,
        expectedBatch: Int,
        expectedClasses: Int,
        characterList: List<String>,
    ): List<Pair<String, Float>> {
        require(expectedBatch in 1..MAX_BATCH && expectedClasses in 2..MAX_CLASSES)
        require(characterList.size == expectedClasses - 1)
        require(finiteShape.contentEquals(longArrayOf(1L)) &&
            finiteSentinel.size == 1 && finiteSentinel[0] == 1L)
        require(indexShape.size == 2 && probabilityShape.contentEquals(indexShape))
        require(indexShape[0] == expectedBatch.toLong() && indexShape[1] in 1L..MAX_STEPS.toLong())
        val steps = indexShape[1].toInt()
        val count = expectedBatch * steps  // bounded above by 12,800
        require(indices.size == count && probabilities.size == count)
        for (i in 0 until count) {
            require(indices[i] >= 0L && indices[i] < expectedClasses.toLong())
            require(probabilities[i].isFinite() && probabilities[i] in 0f..1f)
        }

        // All validation is complete. Same greedy order, blank and duplicate
        // behavior and double accumulation/float result as CTCDecoder.decode.
        val results = ArrayList<Pair<String, Float>>(expectedBatch)
        for (b in 0 until expectedBatch) {
            var previous = -1
            var sum = 0.0
            var kept = 0
            val out = StringBuilder()
            for (t in 0 until steps) {
                val p = b * steps + t
                val idx = indices[p].toInt()
                if (idx != 0 && idx != previous) {
                    out.append(characterList[idx - 1])
                    sum += probabilities[p]
                    kept++
                }
                previous = idx
            }
            val confidence = if (kept == 0) 0f else (sum / kept).toFloat()
            results.add(out.toString() to confidence)
        }
        return results
    }
}
