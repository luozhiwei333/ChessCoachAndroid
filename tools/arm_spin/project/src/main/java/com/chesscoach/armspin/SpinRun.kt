package com.chesscoach.armspin

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.SystemClock
import com.paddle.ocr.postprocess.CTCDecoder
import java.io.File
import java.nio.FloatBuffer
import java.security.MessageDigest
import java.util.Base64

/** Standalone synthetic runner. A failed or interrupted run never returns timings. */
internal class SpinRun(private val ctx: Context, private val active: () -> Boolean,
                       private val checkpoint: (String) -> Unit,
                       private val recOnly: Boolean = false) {
    private val pins = mapOf(
        "rec.onnx" to "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634",
        "det.onnx" to "d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e",
        "alphabet.b64" to "f82a9e7f0e9d294123dcbf8bba5829c2c05642bb8d82fdc14b6d276cf5a4c80e")
    private val start = SystemClock.elapsedRealtime()
    private val memory = ctx.getSystemService(ActivityManager::class.java)
    private var stage = "setup"
    private var calls = 0
    private var cross = 0
    private var same = 0
    private var off = 0
    private var status = "FAIL"
    private val cases = if (recOnly) 4 else 5
    private val times = Array(4) { LongArray(cases) }
    private val baseline = arrayOfNulls<Sample>(5)
    private val disabled = arrayOfNulls<Sample>(5)
    private lateinit var alphabet: List<String>
    private class Sample(val data: FloatArray, val winners: IntArray, val lines: List<Pair<String, Float>>)
    private class Halt : RuntimeException()
    private fun reject(reason: String): Nothing { status = reason; throw Halt() }
    private fun guard() {
        if (!active()) reject("STOPPED")
        if (SystemClock.elapsedRealtime() - start !in 0L..120000L) reject("TIME_BUDGET")
        val info = ActivityManager.MemoryInfo()
        checkNotNull(memory).getMemoryInfo(info)
        val rt = Runtime.getRuntime()
        if (info.lowMemory || rt.maxMemory()-rt.totalMemory()+rt.freeMemory() < 32L*1024*1024)
            reject("LOW_MEMORY")
    }

    private fun prepare(dir: File) {
        check(dir.usableSpace > 96L*1024*1024)
        for ((name, hash) in pins) {
            guard()
            val file = File(dir, name)
            val digest = MessageDigest.getInstance("SHA-256")
            ctx.assets.open(name).use { input ->
                file.outputStream().use { output ->
                    val buf = ByteArray(65536)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        digest.update(buf, 0, n)
                        output.write(buf, 0, n)
                    }
                }
            }
            check(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == hash)
        }
        alphabet = File(dir,"alphabet.b64").readLines().map {
            Base64.getDecoder().decode(it).toString(Charsets.UTF_8)
        }
        check(alphabet.size == 18709)
    }

    private fun compare(a: Sample, b: Sample) {
        check(a.data.size == b.data.size)
        for (i in a.data.indices) if (a.data[i].toRawBits() != b.data[i].toRawBits()) reject("DENSE_BITS")
        if (!a.winners.contentEquals(b.winners)) reject("WINNER")
        check(a.lines.size == b.lines.size)
        for (i in a.lines.indices) {
            val (text, p) = a.lines[i]
            val (other, q) = b.lines[i]
            if (text != other || p.toRawBits() != q.toRawBits() ||
                (p >= .85f) != (q >= .85f) || (p >= .90f) != (q >= .90f)) reject("CTC")
        }
    }

    private fun sample(data: FloatArray, shape: LongArray, id: Int): Sample {
        var neg = 0
        var high = 0
        var invalid = 0
        for (p in data) when {
            !p.isFinite() -> invalid++
            p < 0f -> neg++
            p > 1f -> high++
        }
        if (neg + high + invalid > 0) reject("RANGE neg=$neg high=$high nonfinite=$invalid")
        if (id == 4) return Sample(data, IntArray(0), emptyList())
        val winners = IntArray(data.size / 18710)
        for (t in winners.indices) {
            val pos = 18710*t
            var top = 0
            for (i in 1 until 18710) if (data[pos+i] > data[pos+top]) top = i
            winners[t] = top
        }
        return Sample(data, winners, CTCDecoder.decode(data, shape, alphabet))
    }

    private fun one(env: OrtEnvironment, session: OrtSession, x: SpinInputs, id: Int,
                    block: Int, repeat: Int): Sample {
        val shape = if (id == 4) longArrayOf(1,1,480,1088)
            else longArrayOf(x.shape[0], (x.shape[3]+7)/8, 18710)
        val owned = OnnxTensor.createTensor(env, FloatBuffer.wrap(x.values), x.shape).use { input ->
            val feeds = mapOf(session.inputNames.single() to input)
            guard()
            val before = SystemClock.elapsedRealtimeNanos()
            session.run(feeds).use { result ->
                val elapsed = SystemClock.elapsedRealtimeNanos() - before
                calls++
                guard()
                check(elapsed > 0 && result.size() == 1)
                val out = result[0] as OnnxTensor
                check(out.info.type == OnnxJavaType.FLOAT && out.info.shape.contentEquals(shape))
                val buf = out.floatBuffer
                check(buf.remaining().toLong() == shape.reduce { a,b -> a*b })
                if (repeat == 1) times[block][id] = elapsed
                FloatArray(buf.remaining()).also { buf.get(it) }
            }
        }
        return sample(owned, shape, id)
    }

    private fun runModel(dir: File, block: Int, det: Boolean) {
        val stopSpin = block == 1 || block == 2
        val name = if (det) "det" else "rec"
        val key = "session.intra_op.allow_spinning"
        stage = "b${block+1}_$name"
        checkpoint("RUNNING $stage calls=$calls")
        guard()
        val env = OrtEnvironment.getEnvironment()
        OrtSession.SessionOptions().use { opts ->
            opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            opts.setIntraOpNumThreads(4)
            check(opts.configEntries.isEmpty())
            if (stopSpin) opts.addConfigEntry(key,"0")
            check(opts.configEntries == if (stopSpin) mapOf(key to "0") else emptyMap<String,String>())
            guard()
            env.createSession(File(dir,"$name.onnx").absolutePath, opts).use { session ->
                guard()
                check(session.inputNames.size == 1 && session.outputNames.size == 1)
                for (id in (if (det) 4..4 else 0..3)) {
                    val x = SpinInputs(id)
                    repeat(2) { r ->
                        stage = "b${block+1}_${name}_${id}_r${r+1}"
                        val y = one(env, session, x, id, block, r)
                        val first = baseline[id]
                        if (first == null) {
                            check(block == 0 && r == 0)
                            baseline[id] = y
                        } else {
                            compare(first,y)
                            cross++
                            if (stopSpin) off++
                        }
                        val profile = if (stopSpin) disabled else baseline
                        if (profile[id] == null) profile[id] = y
                        else if (stopSpin || first != null) {
                            compare(checkNotNull(profile[id]),y)
                            same++
                        }
                        guard()
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    fun run(abi: String): String {
        val suite = if (recOnly) "REC_V1" else "SPIN_V1"
        val header = "$suite abi=$abi sdk=${Build.VERSION.SDK_INT}"
        var dir: File? = null
        var success = false
        try {
            check(Process.is64Bit() && Build.SUPPORTED_ABIS.first() == abi && Build.VERSION.SDK_INT >= 35)
            check(ctx.packageName == if (abi == "arm64-v8a") "com.chesscoach.armspin" else "com.chesscoach.armspin.art")
            check(ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions.isNullOrEmpty())
            guard()
            val work = File(ctx.cacheDir, "spin-v1")
            check(work.deleteRecursively() && work.mkdir())
            dir = work
            prepare(work)
            for (block in 0..3) {
                if (recOnly) runModel(work,block,false)
                else {
                    runModel(work,block,block%2 == 1)
                    runModel(work,block,block%2 == 0)
                }
            }
            guard()
            check(calls == cases*8 && cross == cases*7 && same == cases*6 && off == cases*4)
            check(times.all { row -> row.all { it > 0L } })
            success = true
        } catch (_: Halt) {
            // Only a closed reason and counters are returned.
        } catch (_: OutOfMemoryError) { status = "OOM"
        } catch (_: Exception) { status = "ERROR"
        } catch (_: LinkageError) { status = "NATIVE" }
        finally {
            baseline.fill(null)
            disabled.fill(null)
            if (dir != null && !runCatching { dir.deleteRecursively() }.getOrDefault(false)) {
                success = false
                status = "CLEANUP"
            }
        }
        if (success && !active()) { success = false; status = "STOPPED" }
        if (success && SystemClock.elapsedRealtime()-start !in 0L..120000L) {
            success = false
            status = "TIME_BUDGET"
        }
        val counts = "calls=$calls cross=$cross off=$off same=$same"
        if (!success) return "$header $status stage=$stage $counts"
        return "$header PASS $counts second_run_ns=" + times.joinToString("/") { it.joinToString(",") }
    }
}

/** Independent recognizer run first. Never promote it to a detector or complete pass. */
internal fun diagnostics(ctx: Context, abi: String, active: () -> Boolean,
                         save: (String) -> Unit): Pair<String,String> {
    save("RUNNING rec_setup")
    val rec = SpinRun(ctx, active, { save("$it rec_only") }, recOnly = true).run(abi)
    val full = if (" PASS " in rec && active()) {
        save("RUNNING full_setup\n$rec")
        SpinRun(ctx, active, { save("$it full\n$rec") }).run(abi)
    } else "NOT_RUN"
    save("$full\n$rec")
    return rec to full
}
