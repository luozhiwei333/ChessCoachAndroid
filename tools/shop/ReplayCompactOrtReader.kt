package com.paddle.ocr.postprocess

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.nio.file.Path

/**
 * Standalone desktop JNI test harness. Not a Gradle JVM test (the Android AAR
 * does not contain desktop native libraries). Requires synthetic fixture ONNX files.
 */
private val CHARS = listOf("A", "B", "汉", "🛅")
private val SHAPE = longArrayOf(2, 5, 5)

private fun same(actual: List<Pair<String, Float>>, expected: List<Pair<String, Float>>) {
    check(actual.size == expected.size)
    for (i in expected.indices) {
        check(actual[i].first == expected[i].first)
        check(actual[i].second.toRawBits() == expected[i].second.toRawBits()) {
            "CTC confidence bits differ for line $i"
        }
    }
}

private inline fun rejected(label: String, block: () -> Unit) {
    var rejected = false
    try {
        block()
    } catch (_: IllegalArgumentException) {
        rejected = true
    }
    check(rejected) { "Unexpected acceptance: $label" }
}

private fun closedRejected(block: () -> Unit) {
    var rejected = false
    try {
        block()
    } catch (_: IllegalStateException) {
        rejected = true
    }
    check(rejected) { "Closed native result was accepted" }
}

fun main(args: Array<String>) {
    require(args.size == 1)
    println(runSyntheticCompactOrtReplay(Path.of(args[0])))
}

/** Shared offline Android diagnostic entrypoint: returns counters only. */
internal fun runSyntheticCompactOrtReplay(fixtures: Path): String {
    val env = OrtEnvironment.getEnvironment()
    val d1 = floatArrayOf(
        0f,.9f,.9f,.1f,.1f, 0f,.85f,0f,0f,0f, 1f,0f,0f,0f,0f,
        0f,.85f,0f,0f,0f, 0f,0f,.9f,0f,0f,
        .85f,.85f,0f,0f,0f, 0f,0f,0f,.85f,0f, 0f,0f,0f,.9f,0f,
        0f,0f,0f,0f,.9f, 1f,0f,0f,0f,0f,
    )
    val d2 = FloatArray(d1.size) { if (it % 5 == 2) .95f else 0f }
    val legacy1 = CTCDecoder.decode(d1, SHAPE, CHARS)
    val legacy2 = CTCDecoder.decode(d2, SHAPE, CHARS)
    check(legacy1.map { it.first } == listOf("AAB", "汉🛅"))
    check(legacy2.map { it.first } == listOf("B", "B"))

    var keptFirst: OfflineCompactOrtReader.Snapshot? = null
    var keptSecond: OfflineCompactOrtReader.Snapshot? = null
    var badDenseCount = 0
    var requestRejects = 0
    OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(1)
        env.createSession(fixtures.resolve("valid.onnx").toString(), options).use { session ->
            OfflineCompactOrtReader.validateOutputNames(session)
            // Feed two different dense batches. Result iteration is deliberately
            // sentinel/probability/index, NOT the reader's field order.
            fun snapshot(data: FloatArray, chars: List<String>): OfflineCompactOrtReader.Snapshot {
                val resultSnapshot = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), SHAPE).use { input ->
                    val result = session.run(mapOf("dense" to input))
                    val copied = result.use {
                        check(it.iterator().next().key == "cc_ctc_all_finite")
                        OfflineCompactOrtReader.read(it, 2, 5, chars)
                    }
                    closedRejected { OfflineCompactOrtReader.read(result, 2, 5, chars) }
                    copied
                }
                return resultSnapshot
            }

            val mutableDictionary = CHARS.toMutableList()
            keptFirst = snapshot(d1, mutableDictionary)
            mutableDictionary.clear() // reader owns its dictionary copy
            keptSecond = snapshot(d2, CHARS)
            // First copy still decodes after input/result closure and another JNI run.
            same(checkNotNull(keptFirst).decode(), legacy1)
            same(checkNotNull(keptSecond).decode(), legacy2)

            // Inject all 3 non-finite values at both a winning and a non-winning
            // class. The real ORT-produced flag must reject the ENTIRE batch.
            for (position in listOf(1, d1.lastIndex)) for (v in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
                val malformed = d1.copyOf().also { it[position] = v }
                OnnxTensor.createTensor(env, FloatBuffer.wrap(malformed), SHAPE).use { input ->
                    session.run(mapOf("dense" to input)).use { result ->
                        rejected("nonfinite_dense") { OfflineCompactOrtReader.read(result, 2, 5, CHARS) }
                        badDenseCount++
                    }
                }
            }
            OnnxTensor.createTensor(env, FloatBuffer.wrap(d1), SHAPE).use { input ->
                session.run(mapOf("dense" to input)).use { result ->
                    for ((batch, classes, chars) in listOf(
                        Triple(0, 5, CHARS),
                        Triple(3, 5, CHARS),
                        Triple(2, 1, emptyList<String>()),
                        Triple(2, 18_711, CHARS),
                        Triple(2, 5, CHARS.dropLast(1)),
                        Triple(2, 4, CHARS.dropLast(1)),
                    )) {
                        rejected("request") { OfflineCompactOrtReader.read(result, batch, classes, chars) }
                        requestRejects++
                    }
                }
            }
        }
    }
    // No session, input tensor, Result, or ByteBuffer remains alive.
    d1.fill(0f)
    d2.fill(1f)
    same(checkNotNull(keptFirst).decode(), legacy1)
    same(checkNotNull(keptSecond).decode(), legacy2)

    val malformedFixtures = listOf(
        "missing", "unknown_name", "extra", "index_sequence",
        "index_int32", "prob_float64", "prob_float16", "flag_float32",
        "index_rank1", "prob_rank3", "steps_disagree", "batch_disagree",
        "steps_exceed_cap", "flag_scalar", "flag_long", "flag_zero", "flag_two", "flag_negative",
        "negative_index", "out_of_class", "long_index", "prob_nan_blank",
        "prob_inf", "prob_neg_inf", "prob_negative", "prob_above_one",
    )
    val badNames = setOf("missing", "unknown_name", "extra")
    for (name in malformedFixtures) {
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(1)
            env.createSession(fixtures.resolve("$name.onnx").toString(), options).use { session ->
                if (name in badNames) {
                    rejected("model_" + name) { OfflineCompactOrtReader.validateOutputNames(session) }
                } else {
                    OfflineCompactOrtReader.validateOutputNames(session)
                }
                // No native errors are caught as a PASS: model/session/run must
                // succeed; only IllegalArgumentException from the reader is accepted.
                session.run(emptyMap<String, OnnxTensor>()).use { result ->
                    rejected(name) { OfflineCompactOrtReader.read(result, 2, 5, CHARS) }
                }
            }
        }
    }
    return "COMPACT_ORT_BRIDGE native_fixture_rejects=${malformedFixtures.size} " +
        "model_name_rejects=${badNames.size} nonfinite_dense_rejects=$badDenseCount " +
        "request_rejects=$requestRejects two_batch_bit_parity=true " +
        "closed_results_rejected=2 decoded_after_result_session_close=true"
}
