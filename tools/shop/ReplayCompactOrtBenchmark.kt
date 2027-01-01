package com.paddle.ocr.engine

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import com.paddle.ocr.postprocess.CTCDecoder
import com.paddle.ocr.postprocess.OfflineCompactOrtReader
import java.nio.FloatBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import kotlin.math.ceil

/**
 * Test-only comparative timing of actual PP-OCRv6 model heads.
 * Reuse the real production owned dense FloatBuffer helper, NOT the old second copy.
 * All data are synthetic normalized tensors. No pixels, output values/text, or IDs
 * leave the test. Successful parity is mandatory for any aggregate timing report.
 */
internal object ReplayCompactOrtBenchmark {
    private const val CLASSES = 18_710
    private const val BLOCKS = 2
    private const val WARM_ROUNDS = 6
    private const val MEASURE_ROUNDS = 12
    private enum class Mode(val tag: String, val file: String) {
        DENSE("dense", "inference.onnx"), EXPLICIT("explicit", "explicit.onnx"), SUM("sum", "sum.onnx")
    }
    private data class Case(val b: Int, val w: Int, val seed: Int) {
        val id get() = "b${b}w$w"
        val shape get() = longArrayOf(b.toLong(), 3, 48, w.toLong())
    }
    // Synthetic representative shapes, not claims of an observed exact joint histogram.
    // Existing 22-frame study: overwhelmingly singleton groups, maximum width677,
    // all multi-line equal-width groups <=320, average T about 15.
    private val cases = listOf(
        Case(1, 48, 5), Case(1, 128, 11), Case(1, 677, 19),
        Case(2, 95, 23), Case(3, 191, 29), Case(4, 320, 31),
    )
    private val orders = listOf(
        listOf(Mode.DENSE, Mode.EXPLICIT, Mode.SUM),
        listOf(Mode.DENSE, Mode.SUM, Mode.EXPLICIT),
        listOf(Mode.EXPLICIT, Mode.DENSE, Mode.SUM),
        listOf(Mode.EXPLICIT, Mode.SUM, Mode.DENSE),
        listOf(Mode.SUM, Mode.DENSE, Mode.EXPLICIT),
        listOf(Mode.SUM, Mode.EXPLICIT, Mode.DENSE),
    )
    private data class Dense(val shape: LongArray, val data: FloatArray, val fullOwnedArray: Boolean)
    private data class Ref(
        val shape: LongArray, val indices: LongArray, val probs: FloatArray,
        val decoded: List<Pair<String, Float>>,
    )
    private data class Timing(
        val input: Long, val run: Long, val extract: Long, val close: Long,
        val decode: Long, val total: Long, val ownedDense: Boolean,
    ) { val host get() = Math.addExact(extract, decode) }

    private fun inputFor(c: Case): FloatArray = FloatArray(c.b * 3 * 48 * c.w) { i ->
        val x = i % c.w
        val y = i / c.w % 48
        val ch = i / (48 * c.w) % 3
        val row = i / (3 * 48 * c.w)
        val p = (x * 37 + y * 23 + ch * 97 + row * 61 + c.seed * 43 + x * y * 7) and 255
        when {
            y < 5 || y > 42 -> if ((row + c.seed) % 2 == 0) 1f else -1f
            (x / 9 + y / 7 + row + ch) % 3 == 0 -> if (x % 4 == 0) -1f else 1f
            else -> p / 127.5f - 1f
        }
    }

    private fun extractDense(session: OrtSession, result: OrtSession.Result, c: Case): Dense {
        check(result.size() == 1 && session.outputNames.size == 1)
        val tensor = result.get(session.outputNames.single()).orElseThrow() as OnnxTensor
        val info = tensor.info
        check(info.type == OnnxJavaType.FLOAT && info.onnxType == TensorInfo.OnnxTensorType.ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT)
        val shape = info.shape
        check(shape.size == 3 && shape[0] == c.b.toLong() && shape[1] in 1L..3200L && shape[2] == CLASSES.toLong())
        val count = Math.multiplyExact(Math.multiplyExact(c.b, shape[1].toInt()), CLASSES)
        check(info.numElements == count.toLong())
        val buffer = checkNotNull(tensor.floatBuffer)
        check(buffer.position() == 0 && buffer.limit() == count && buffer.capacity() == count)
        val data = OwnedFloatBuffer.toArray(buffer)
        check(data.size == count)
        val owned = buffer.hasArray() && data === buffer.array() && buffer.arrayOffset() == 0 && buffer.limit() == data.size
        return Dense(shape, data, owned)
    }

    // Safety/parity audit deliberately OUTSIDE timed intervals. It scans every
    // dense class even if not selected by old CTC and derives its strict > winners.
    private fun reference(dense: Dense, decoded: List<Pair<String, Float>>): Ref {
        val steps = Math.multiplyExact(dense.shape[0].toInt(), dense.shape[1].toInt())
        val indices = LongArray(steps)
        val probs = FloatArray(steps)
        for (t in 0 until steps) {
            val offset = t * CLASSES
            var winner = 0
            var max = dense.data[offset]
            for (c in 0 until CLASSES) {
                val v = dense.data[offset + c]
                check(v.isFinite() && v in 0f..1f)
                if (v > max) {
                    winner = c
                    max = v
                }
            }
            indices[t] = winner.toLong()
            probs[t] = max
        }
        check(decoded.size == dense.shape[0].toInt())
        return Ref(dense.shape.copyOfRange(0, 2), indices, probs, decoded)
    }

    private fun sameDecoded(actual: List<Pair<String, Float>>, expected: List<Pair<String, Float>>) {
        check(actual.size == expected.size)
        for (i in actual.indices) {
            val a = actual[i]
            val e = expected[i]
            check(a.first == e.first && a.second.toRawBits() == e.second.toRawBits())
            check(a.second.isFinite() && a.second in 0f..1f)
            for (gate in listOf(.85f, .90f)) check((a.second in gate..1f) == (e.second in gate..1f))
        }
    }
    private fun sameReference(actual: Ref, expected: Ref) {
        check(actual.shape.contentEquals(expected.shape) && actual.indices.contentEquals(expected.indices))
        check(actual.probs.size == expected.probs.size)
        for (i in actual.probs.indices) check(actual.probs[i].toRawBits() == expected.probs[i].toRawBits())
        sameDecoded(actual.decoded, expected.decoded)
    }

    private fun timed(
        env: OrtEnvironment, session: OrtSession, mode: Mode, c: Case, data: FloatArray,
        chars: List<String>, baseline: Ref? = null,
    ): Pair<Timing, Ref?> {
        val shape = c.shape
        val inputName = session.inputNames.single()
        val start = System.nanoTime()
        val input = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape)
        val inputEnd = System.nanoTime()
        var inputClosed = false
        var result: OrtSession.Result? = null
        try {
            val nativeStart = System.nanoTime()
            val nativeResult = session.run(mapOf(inputName to input))
            result = nativeResult
            val nativeEnd = System.nanoTime()
            // Current production closes its input tensor immediately after native return.
            val inputCloseStart = System.nanoTime()
            input.close()
            inputClosed = true
            val inputCloseEnd = System.nanoTime()

            val extractStart = System.nanoTime()
            val dense = if (mode == Mode.DENSE) extractDense(session, nativeResult, c) else null
            val compact = if (mode != Mode.DENSE)
                OfflineCompactOrtReader.read(nativeResult, c.b, CLASSES, chars) else null
            val extractEnd = System.nanoTime()

            val resultCloseStart = System.nanoTime()
            nativeResult.close()
            result = null
            val resultCloseEnd = System.nanoTime()

            val decodeStart = System.nanoTime()
            val decoded = if (dense != null) CTCDecoder.decode(dense.data, dense.shape, chars)
                else checkNotNull(compact).decode()
            val end = System.nanoTime()
            val t = Timing(
                inputEnd - start, nativeEnd - nativeStart, extractEnd - extractStart,
                Math.addExact(inputCloseEnd - inputCloseStart, resultCloseEnd - resultCloseStart),
                end - decodeStart, end - start, dense?.fullOwnedArray == true,
            )
            check(listOf(t.input, t.run, t.extract, t.close, t.decode, t.total).all { it >= 0 })
            check(t.input + t.run + t.extract + t.close + t.decode <= t.total)

            // Recheck entire output after resources closed, every trial. The
            // compact reader exposes no native resources and its strict protocol
            // already checks flags, types, element counts, range and dictionary.
            if (dense != null) {
                val ref = reference(dense, decoded)
                if (baseline != null) sameReference(ref, baseline)
                return t to (if (baseline == null) ref else null)
            }
            val ref = checkNotNull(baseline)
            check(checkNotNull(compact).matchesWinners(ref.shape, ref.indices, ref.probs))
            sameDecoded(decoded, ref.decoded)
            return t to null
        } finally {
            try { result?.close() } finally { if (!inputClosed) input.close() }
        }
    }

    private fun med(values: List<Long>): Long {
        val a = values.sorted()
        return if (a.size % 2 == 1) a[a.size / 2] else {
            val b = a[a.size / 2 - 1]
            b + (a[a.size / 2] - b) / 2
        }
    }
    private fun p90(values: List<Long>): Long = values.sorted()[ceil(values.size * .9).toInt() - 1]
    private fun medianRatio(candidate: List<Long>, dense: List<Long>): Int {
        check(candidate.size == dense.size && dense.all { it > 0 })
        val a = candidate.indices.map { candidate[it].toDouble() / dense[it].toDouble() }.sorted()
        val m = (a[a.size / 2 - 1] + a[a.size / 2]) / 2.0
        check(m.isFinite() && m >= 0 && m * 1000 <= Int.MAX_VALUE)
        return ceil(m * 1000).toInt()
    }

    private fun stats(c: Case, block: Int, mode: Mode, ts: List<Timing>): String {
        check(ts.size == MEASURE_ROUNDS)
        fun summary(name: String, get: (Timing) -> Long): String {
            val values = ts.map(get)
            return "${name}_med_ns=${med(values)} ${name}_p90_ns=${p90(values)}"
        }
        return "ART_CTC_MODE shape=${c.id} block=$block mode=${mode.tag} samples=${ts.size} " +
            "${summary("input", Timing::input)} ${summary("run", Timing::run)} " +
            "${summary("extract", Timing::extract)} ${summary("close", Timing::close)} " +
            "${summary("decode", Timing::decode)} ${summary("host", Timing::host)} " +
            "${summary("total", Timing::total)} owned_dense_samples=${ts.count { it.ownedDense }}"
    }
    private data class Signal(val host: Boolean, val total: Boolean, val line: String)
    private fun paired(c: Case, block: Int, mode: Mode, dense: List<Timing>, candidate: List<Timing>): Signal {
        check(dense.size == MEASURE_ROUNDS && candidate.size == MEASURE_ROUNDS)
        val dh = dense.map { it.host }
        val ch = candidate.map { it.host }
        val dt = dense.map { it.total }
        val ct = candidate.map { it.total }
        val hostWins = dh.indices.count { ch[it] < dh[it] }
        val totalWins = dt.indices.count { ct[it] < dt[it] }
        val pairedHostSaving = med(dh.indices.map { dh[it] - ch[it] })
        val pairedTotalSaving = med(dt.indices.map { dt[it] - ct[it] })
        val hostRatio = medianRatio(ch, dh)
        val totalRatio = medianRatio(ct, dt)
        // Strict exploratory screening criteria, NOT product performance criteria.
        // A sub-0.2ms host saving, rank-disagreeing, or tail regression is inconclusive.
        val host = hostRatio <= 800 && pairedHostSaving >= 200_000L && hostWins >= 10 && p90(ch) <= p90(dh)
        val total = totalRatio <= 900 && totalWins >= 9 && Math.multiplyExact(p90(ct), 100L) <= Math.multiplyExact(p90(dt), 105L)
        val line = "ART_CTC_PAIRED shape=${c.id} block=$block mode=${mode.tag} samples=${dense.size} " +
            "host_ratio_permille=$hostRatio host_saving_med_ns=$pairedHostSaving host_wins=$hostWins " +
            "total_ratio_permille=$totalRatio total_saving_med_ns=$pairedTotalSaving total_wins=$totalWins " +
            "host_signal=$host total_signal=$total"
        return Signal(host, total, line)
    }

    fun run(dir: Path): String {
        val chars = Files.readAllLines(dir.resolve("alphabet.b64"))
            .map { String(Base64.getDecoder().decode(it), Charsets.UTF_8) }
        check(chars.size == CLASSES - 1)
        val reports = mutableListOf<String>()
        var measured = 0
        var warm = 0
        var initial = 0
        var steps = 0L
        var denseFastPath = 0
        val signals = mutableMapOf<Pair<Case, Mode>, MutableList<Signal>>()
        val env = OrtEnvironment.getEnvironment()
        OrtSession.SessionOptions().use { options ->
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            options.setIntraOpNumThreads(2)
            options.setInterOpNumThreads(1)
            env.createSession(dir.resolve(Mode.DENSE.file).toString(), options).use { dense ->
                env.createSession(dir.resolve(Mode.EXPLICIT.file).toString(), options).use { explicit ->
                    env.createSession(dir.resolve(Mode.SUM.file).toString(), options).use { sum ->
                        val sessions = mapOf(Mode.DENSE to dense, Mode.EXPLICIT to explicit, Mode.SUM to sum)
                        OfflineCompactOrtReader.validateOutputNames(explicit)
                        OfflineCompactOrtReader.validateOutputNames(sum)
                        check(sessions.values.all { it.inputNames.size == 1 })
                        // Compact immutable winner references are bounded; no retained dense tensors.
                        val inputs = cases.associateWith { inputFor(it) }
                        val references = cases.associateWith { c ->
                            val (_, ref) = timed(env, dense, Mode.DENSE, c, inputs.getValue(c), chars)
                            initial++
                            checkNotNull(ref).also {
                                steps += it.indices.size
                                reports += "ART_CTC_SHAPE shape=${c.id} batch=${c.b} width=${c.w} " +
                                    "time_steps=${it.shape[1]} winner_steps=${it.indices.size}"
                            }
                        }
                        for (block in 1..BLOCKS) {
                            // Reverse case order for block2 to expose thermal/JIT/drift effects.
                            for (c in if (block == 1) cases else cases.reversed()) {
                                val data = inputs.getValue(c)
                                val ref = references.getValue(c)
                                val times = Mode.entries.associateWith { mutableListOf<Timing>() }
                                // All six permutations once each before timing. Each block
                                // balances all six permutations twice among measured rounds.
                                for (r in 0 until WARM_ROUNDS + MEASURE_ROUNDS) {
                                    val shift = (cases.indexOf(c) + block - 1) % orders.size
                                    val k = (r + shift) % orders.size
                                    val order = orders[if (block == 1) k else orders.lastIndex - k]
                                    for (mode in order) {
                                        val (sample, _) = timed(env, sessions.getValue(mode), mode, c, data, chars, ref)
                                        if (r < WARM_ROUNDS) warm++ else {
                                            times.getValue(mode).add(sample)
                                            measured++
                                            if (mode == Mode.DENSE && sample.ownedDense) denseFastPath++
                                        }
                                    }
                                }
                                for (mode in Mode.entries) reports += stats(c, block, mode, times.getValue(mode))
                                for (mode in listOf(Mode.EXPLICIT, Mode.SUM)) {
                                    val s = paired(c, block, mode, times.getValue(Mode.DENSE), times.getValue(mode))
                                    reports += s.line
                                    signals.getOrPut(c to mode) { mutableListOf() }.add(s)
                                }
                            }
                        }
                        // Inputs are deliberately never modified by the tested pipeline.
                        for (c in cases) {
                            check(inputs.getValue(c).contentEquals(inputFor(c)))
                        }
                    }
                }
            }
        }
        check(initial == cases.size && measured == cases.size * BLOCKS * MEASURE_ROUNDS * Mode.entries.size)
        check(warm == cases.size * BLOCKS * WARM_ROUNDS * Mode.entries.size)
        check(denseFastPath == cases.size * BLOCKS * MEASURE_ROUNDS) {
            "Current dense baseline did not use actual pinned owned-array path"
        }
        check(signals.size == cases.size * 2 && signals.values.all { it.size == BLOCKS })
        for (mode in listOf(Mode.EXPLICIT, Mode.SUM)) {
            val byShape = signals.filterKeys { it.second == mode }
            reports += "ART_CTC_SCREEN mode=${mode.tag} shapes=${byShape.size} " +
                "repeat_host_shapes=${byShape.values.count { s -> s.all { it.host } }} " +
                "repeat_total_shapes=${byShape.values.count { s -> s.all { it.total } }} " +
                "repeat_both_shapes=${byShape.values.count { s -> s.all { it.host && it.total } }}"
        }
        val denseBytes = steps * CLASSES * 4
        val compactBytes = steps * 12 + cases.size * 8
        reports += "ART_CTC_STUDY cases=${cases.size} blocks=$BLOCKS warm_rounds=$WARM_ROUNDS measure_rounds=$MEASURE_ROUNDS " +
            "modes=3 measured_runs=$measured warmup_runs=$warm initial_dense_runs=$initial " +
            "measured_owned_dense_runs=$denseFastPath per_shape_pass_steps=$steps per_shape_dense_bytes=$denseBytes " +
            "per_shape_compact_bytes=$compactBytes winner_ctc_gate_mismatch=0"
        return reports.joinToString("\n")
    }
}
