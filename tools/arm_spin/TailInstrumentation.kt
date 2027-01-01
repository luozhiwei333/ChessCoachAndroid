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
        finish(Activity.RESULT_OK, Bundle().apply { putString("location",report) })
    }
}
