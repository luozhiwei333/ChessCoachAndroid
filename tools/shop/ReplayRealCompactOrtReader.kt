package com.paddle.ocr.postprocess

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64

/** Real pinned recognizer JNI replay, desktop CPU only. No text or input pixels logged. */
private const val CLASSES = 18_710
private data class Case(val batch: Int, val width: Int, val seed: Int)
private data class Dense(
    val shape: LongArray, val indices: LongArray, val winners: FloatArray,
    val decoded: List<Pair<String, Float>>,
)
private fun inputFor(c: Case): FloatArray {
    // Deterministic, channel-dependent synthetic patterns within [-1,1].
    // Mix flat areas, periodic stripes and pseudo-random variation, not real OCR samples.
    return FloatArray(c.batch * 3 * 48 * c.width) { i ->
        val x = i % c.width
        val y = i / c.width % 48
        val channel = i / (48 * c.width) % 3
        val row = i / (3 * 48 * c.width)
        val p = (x * 37 + y * 23 + channel * 97 + row * 61 + c.seed * 43 + x * y * 7) and 255
        when {
            y < 5 || y > 42 -> if ((row + c.seed) % 2 == 0) 1f else -1f
            (x / 9 + y / 7 + row + channel) % 3 == 0 -> if (x % 4 == 0) -1f else 1f
            else -> p / 127.5f - 1f
        }
    }
}
private fun denseResult(session: OrtSession, dictionary: List<String>, c: Case, result: OrtSession.Result): Dense {
    check(result.size() == 1 && session.outputNames.size == 1)
    val tensor = result.get(session.outputNames.single()).orElseThrow() as OnnxTensor
    val info = tensor.info
    check(info.type == OnnxJavaType.FLOAT && info.onnxType == TensorInfo.OnnxTensorType.ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT)
    val shape = info.shape
    check(shape.size == 3 && shape[0] == c.batch.toLong() && shape[1] in 1L..3200L && shape[2] == CLASSES.toLong())
    val steps = Math.multiplyExact(c.batch, shape[1].toInt())
    val count = Math.multiplyExact(steps, CLASSES)
    check(info.numElements == count.toLong())
    val buffer = checkNotNull(tensor.floatBuffer)
    check(buffer.position() == 0 && buffer.limit() == count && buffer.capacity() == count)
    val dense = FloatArray(count).also { buffer.get(it) }
    // Check all probabilities, not only winners. Match old CTC strict > tie rule.
    val indices = LongArray(steps)
    val maxima = FloatArray(steps)
    for (t in 0 until steps) {
        val offset = t * CLASSES
        var best = 0
        var max = dense[offset]
        for (klass in 0 until CLASSES) {
            val current = dense[offset + klass]
            check(current.isFinite() && current in 0f..1f) { "Dense Softmax range violation" }
            if (current > max) {
                best = klass
                max = current
            }
        }
        indices[t] = best.toLong()
        maxima[t] = max
    }
    return Dense(shape.copyOfRange(0,2), indices, maxima, CTCDecoder.decode(dense, shape, dictionary))
}
private fun compare(snapshot: OfflineCompactOrtReader.Snapshot, reference: Dense) {
    check(snapshot.matchesWinners(reference.shape, reference.indices, reference.winners)) {
        "Compact winner shape, index or raw probability mismatch"
    }
    val lines = snapshot.decode()
    check(lines.size == reference.decoded.size)
    for (line in lines.indices) {
        val (text, confidence) = lines[line]
        val (expectedText, expectedConfidence) = reference.decoded[line]
        check(text == expectedText) { "CTC text changed" }
        check(confidence.toRawBits() == expectedConfidence.toRawBits()) { "CTC confidence changed" }
        for (gate in listOf(.85f, .90f)) check((confidence in gate..1f) == (expectedConfidence in gate..1f))
    }
}

fun main(args: Array<String>) {
    require(args.size == 1)
    println(runRealCompactOrtReplay(Path.of(args[0])))
}

/** Shared offline Android diagnostic entrypoint: returns counters only. */
internal fun runRealCompactOrtReplay(dir: Path): String {
    val chars = Files.readAllLines(dir.resolve("alphabet.b64"))
        .map { String(Base64.getDecoder().decode(it), Charsets.UTF_8) }
    check(chars.size == CLASSES - 1)
    val cases = listOf(Case(1, 48, 5), Case(2, 95, 11), Case(3, 160, 19), Case(4, 320, 23))
    val env = OrtEnvironment.getEnvironment()
    val references = mutableListOf<Dense>()
    val explicitSnapshots = mutableListOf<OfflineCompactOrtReader.Snapshot>()
    val sumSnapshots = mutableListOf<OfflineCompactOrtReader.Snapshot>()
    val snapshotsByMode = mapOf("explicit" to explicitSnapshots, "sum" to sumSnapshots)
    var closedRejects = 0
    OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(2)
        options.setInterOpNumThreads(1)
        env.createSession(dir.resolve("inference.onnx").toString(), options).use { session ->
            check(session.inputNames.size == 1)
            for (c in cases) {
                val data = inputFor(c)
                val buffer = ByteBuffer.allocateDirect(Math.multiplyExact(data.size, 4))
                    .order(ByteOrder.nativeOrder()).asFloatBuffer()
                buffer.put(data).rewind()
                OnnxTensor.createTensor(env, buffer, longArrayOf(c.batch.toLong(),3,48,c.width.toLong())).use { input ->
                    session.run(mapOf(session.inputNames.single() to input)).use { result ->
                        references.add(denseResult(session, chars, c, result))
                    }
                }
                data.fill(0f)
                buffer.clear()
                while (buffer.hasRemaining()) buffer.put(0f)
            }
        }
        for ((mode, snapshots) in snapshotsByMode) {
            env.createSession(dir.resolve("$mode.onnx").toString(), options).use { session ->
                OfflineCompactOrtReader.validateOutputNames(session)
                check(session.inputNames.size == 1)
                for ((i, c) in cases.withIndex()) {
                    val data = inputFor(c)
                    val buffer = ByteBuffer.allocateDirect(Math.multiplyExact(data.size, 4))
                        .order(ByteOrder.nativeOrder()).asFloatBuffer()
                    buffer.put(data).rewind()
                    val dictionary = chars.toMutableList()
                    OnnxTensor.createTensor(env, buffer, longArrayOf(c.batch.toLong(),3,48,c.width.toLong())).use { input ->
                        val result = session.run(mapOf(session.inputNames.single() to input))
                        val snapshot = result.use { OfflineCompactOrtReader.read(it, c.batch, CLASSES, dictionary) }
                        var rejected = false
                        try {
                            OfflineCompactOrtReader.read(result, c.batch, CLASSES, dictionary)
                        } catch (_: IllegalStateException) { rejected = true }
                        check(rejected) { "Closed Result accepted" }
                        closedRejects++
                        snapshots.add(snapshot)
                    }
                    dictionary.clear()
                    data.fill(0f)
                    buffer.clear()
                    while (buffer.hasRemaining()) buffer.put(0f)
                    // After new JNI runs and Result/input closure, older copies must stay valid.
                    for (previous in 0..i) compare(snapshots[previous], references[previous])
                }
            }
        }
    }
    // The dense baseline and both compact sessions are closed, all input buffers overwritten.
    for ((_, snapshots) in snapshotsByMode) {
        check(snapshots.size == cases.size)
        for (i in cases.indices) compare(snapshots[i], references[i])
    }
    val steps = references.sumOf { it.indices.size.toLong() }
    val rows = cases.sumOf { it.batch }
    val denseBytes = steps * CLASSES * 4
    val compactBytes = steps * 12 + cases.size * 8
    return "REAL_COMPACT_JNI cases=${cases.size} lines=$rows steps=$steps modes=2 " +
        "dense_bytes=$denseBytes compact_bytes_per_mode=$compactBytes winner_bit_mismatches=0 " +
        "ctc_text_confidence_gate_mismatches=0 closed_result_rejections=$closedRejects after_session_close=true"
}
