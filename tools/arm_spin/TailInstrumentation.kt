package com.chesscoach.armspin

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.app.Activity
import android.app.Instrumentation
import android.os.Build
import android.os.Bundle
import java.nio.FloatBuffer

/** x86 emulator only. Locate a range defect without accepting any invalid model outputs. */
class TailInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); start() }
    private val shape = longArrayOf(1,1,480,1088)

    private fun compute(name: String, data: FloatArray, dims: LongArray): FloatArray {
        val env = OrtEnvironment.getEnvironment()
        val model = targetContext.assets.open(name).use { it.readBytes() }
        OrtSession.SessionOptions().use { opts ->
            opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            opts.setIntraOpNumThreads(4)
            check(opts.configEntries.isEmpty())
            env.createSession(model, opts).use { session ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(data), dims).use { input ->
                    session.run(mapOf(session.inputNames.single() to input)).use { out ->
                        check(out.size() == 1)
                        val y = out[0] as OnnxTensor
                        check(y.info.type == OnnxJavaType.FLOAT && y.info.shape.contentEquals(shape))
                        val buffer = y.floatBuffer
                        check(buffer.remaining() == 522240)
                        return FloatArray(522240).also { buffer.get(it) }
                    }
                }
            }
        }
    }

    // Same binary32 inputs as sigmoid_grid.py. Count only the unpadded prefix.
    private class Counts {
        var total = 0
        var negative = 0
        var high = 0
    }

    private fun scan(x: FloatArray, count: Int, stats: Counts) {
        val baseline = compute("tail.onnx", x, shape)
        check(baseline.all { it.isFinite() })
        for (shift in intArrayOf(0, 1, 7)) {
            val moved = FloatArray(x.size) { x[(it + x.size - shift) % x.size] }
            val y = compute("tail.onnx", moved, shape)
            for (i in baseline.indices) {
                check(y[(i + shift) % x.size].toRawBits() == baseline[i].toRawBits())
            }
        }
        for (i in 0 until count) {
            val value = baseline[i]
            if (value < 0f || value > 1f) {
                val ref = 1.0 / (1.0 + Math.exp(-x[i].toDouble()))
                check(ref > 0.0 && ref < 1.0)
                if (value < 0f) stats.negative++ else stats.high++
            }
        }
        stats.total += count
    }

    private fun grid(logits: FloatArray, tail: FloatArray): String {
        val size = logits.size
        val coarse = Counts()
        scan(FloatArray(size) { (it - size / 2) / 8192f }, size, coarse)
        val dense = Counts()
        val end = 20f.toRawBits()
        for (base in 14f.toRawBits() until end step size) {
            for (sign in intArrayOf(-1, 1)) {
                val x = FloatArray(size) { Float.fromBits(base + it) * sign }
                scan(x, minOf(end - base, size), dense)
            }
        }
        check(coarse.total == 522240 && dense.total == 8388608)
        val bad = tail.indices.filter { tail[it] < 0f }
        // Replay the actual failing inputs in new positions, surrounded by zeros.
        val isolated = FloatArray(size)
        bad.forEachIndexed { i, index -> isolated[i] = logits[index] }
        val replay = compute("tail.onnx", isolated, shape)
        check(replay.all { it.isFinite() })
        val same = bad.indices.count { replay[it].toRawBits() == tail[bad[it]].toRawBits() }
        val inside = bad.count { logits[it] <= -14f && logits[it] > -20f }
        return "coarse_neg=${coarse.negative} coarse_high=${coarse.high} " +
            "dense_neg=${dense.negative} dense_high=${dense.high} " +
            "tail_bad=${bad.size} in_negative_band=$inside replay_same=$same"
    }

    override fun onStart() {
        check(Build.SUPPORTED_ABIS.first() == "x86_64" && Build.VERSION.SDK_INT == 35)
        val input = SpinInputs(4)
        val full = compute("det.onnx", input.values, input.shape)
        val logits = compute("pre.onnx", input.values, input.shape)
        check(logits.all { it.isFinite() })
        val tail = compute("tail.onnx", logits, shape)
        check(full.all { it.isFinite() } && tail.all { it.isFinite() })
        val mismatch = full.indices.count { full[it].toRawBits() != tail[it].toRawBits() }
        val shared = full.indices.count { full[it] < 0 && tail[it] < 0 }
        val positiveReference = logits.indices.count {
            // Reference only. Never substitute, clip, or republish any probability.
            val p = 1.0 / (1.0 + Math.exp(-logits[it].toDouble()))
            check(p.isFinite() && p in 0.0..1.0)
            tail[it] < 0f && p > 0.0
        }
        val report = "elements=${full.size} full_neg=${full.count { it < 0 }} " +
            "tail_neg=${tail.count { it < 0 }} shared_neg=$shared " +
            "high=${full.count { it > 1 } + tail.count { it > 1 }} " +
            "bit_diff=$mismatch ref_pos_at_tail_neg=$positiveReference"
        val measurement = grid(logits, tail)
        finish(Activity.RESULT_OK, Bundle().apply {
            putString("location", report)
            putString("grid", measurement)
        })
    }
}
