package com.chesscoach.armspin

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.SystemClock
import java.nio.FloatBuffer
import java.security.MessageDigest

/** Foreground-only synthetic measurement. Does not access the game, images or production files. */
internal object ConditionalRun {
    private val shape=longArrayOf(1,1,480,1088)
    private val inputShape=longArrayOf(1,3,480,1088)
    private const val size=522240
    private val hashes=mapOf(
        "inference.onnx" to "d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e",
        "pre.onnx" to "5764b08bf05b098ed82d3f9895a51669089f48f904bf50d0b5279130d588d996",
        "conditional-tail.onnx" to "915ee79c00c194b07a8b0806babd7d7b570f5a627871743ec991d2653181c0f4",
        "candidate.onnx" to "929c56a377baf3c1980a6bdcbf6d5ac0beece38cde287e2823543237e830d4f3",
    )
    private class Stopped(val code:String): RuntimeException()
    private fun model(ctx:Context,name:String):ByteArray {
        val bytes=ctx.assets.open("models/$name").use{it.readBytes()}
        val digest=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
        check(digest==hashes.getValue(name))
        return bytes
    }

    private fun equal(a:FloatArray,b:FloatArray):Boolean =
        a.size==b.size && a.indices.all { a[it].toRawBits()==b[it].toRawBits() }

    private fun once(env:OrtEnvironment,s:OrtSession,x:FloatArray,dims:LongArray,names:List<String>,
                     guard:()->Unit):List<FloatArray> {
        guard()
        check(x.size==dims.fold(1L){a,b->a*b}.toInt() && x.all { it.isFinite() })
        check(s.outputNames==names.toSet())
        OnnxTensor.createTensor(env,FloatBuffer.wrap(x),dims).use { input->
            guard()
            s.run(mapOf(s.inputNames.single() to input)).use { result->
                guard()
                check(result.size()==names.size)
                return names.map { name->
                    val tensor=result.get(name).get() as OnnxTensor
                    check(tensor.info.type==OnnxJavaType.FLOAT && tensor.info.shape.contentEquals(shape))
                    val buffer=tensor.floatBuffer
                    check(buffer.remaining()==size)
                    FloatArray(size).also {
                        buffer.get(it)
                        if(!it.all { v->v.isFinite() }) throw Stopped("nonfinite")
                    }
                }
            }
        }
    }

    private fun twice(env:OrtEnvironment,s:OrtSession,x:FloatArray,dims:LongArray,names:List<String>,
                      guard:()->Unit):List<FloatArray> {
        val a=once(env,s,x,dims,names,guard);val b=once(env,s,x,dims,names,guard)
        check(a.indices.all { equal(a[it],b[it]) })
        guard()
        return a
    }

    @Suppress("DEPRECATION")
    fun run(ctx:Context,active:()->Boolean,save:(String)->Unit) {
        val head="ARM_CONDITIONAL_V1 abi=arm64-v8a sdk=${Build.VERSION.SDK_INT}"
        val started=SystemClock.elapsedRealtime()
        var stage="environment"
        val guard={
            val now=SystemClock.elapsedRealtime()
            if(!active()) throw Stopped("paused")
            if(now<started || now-started>120000L) throw Stopped("time_limit")
        }
        try {
            save("RUNNING $head stage=$stage")
            check(Build.VERSION.SDK_INT>=35 && Process.is64Bit() && Build.SUPPORTED_ABIS.firstOrNull()=="arm64-v8a")
            check(ctx.packageName=="com.chesscoach.armconditional")
            check(ctx.packageManager.getPackageInfo(ctx.packageName,PackageManager.GET_PERMISSIONS)
                .requestedPermissions.orEmpty().isEmpty())
            check(ctx.assets.list("models").orEmpty().toSet()==hashes.keys)
            stage="models";save("RUNNING $head stage=$stage");guard()
            val env=OrtEnvironment.getEnvironment()
            val synthetic=SpinInputs(4)
            check(synthetic.shape.contentEquals(inputShape))
            OrtSession.SessionOptions().use { opts->
                opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                opts.setIntraOpNumThreads(4)
                check(opts.configEntries.isEmpty())
                fun session(name:String):OrtSession { guard();return env.createSession(model(ctx,name),opts) }
                stage="original";save("RUNNING $head stage=$stage")
                val old=session("inference.onnx").use { twice(env,it,synthetic.values,inputShape,listOf("fetch_name_0"),guard).single() }
                stage="prefix";save("RUNNING $head stage=$stage")
                val logits=session("pre.onnx").use { twice(env,it,synthetic.values,inputShape,listOf("Add.221"),guard).single() }
                stage="tail";save("RUNNING $head stage=$stage")
                val split=session("conditional-tail.onnx").use { twice(env,it,logits,shape,listOf("baseline","hypothesis"),guard) }
                stage="candidate";save("RUNNING $head stage=$stage")
                val candidate=session("candidate.onnx").use { twice(env,it,synthetic.values,inputShape,listOf("fetch_name_0"),guard).single() }
                stage="compare";guard()
                var neg=0;var high=0;var candidateOut=0;var splitDiff=0;var candidateDiff=0
                var validDiff=0;var invalidUnchanged=0;var changed=0;var mask=0;var numeric=0
                for(i in old.indices) {
                    val a=old[i];val b=candidate[i];val invalid=a<0f||a>1f
                    val different=a.toRawBits()!=b.toRawBits()
                    if(a<0f) neg++
                    if(a>1f) high++
                    if(b<0f||b>1f) candidateOut++
                    if(a.toRawBits()!=split[0][i].toRawBits()) splitDiff++
                    if(b.toRawBits()!=split[1][i].toRawBits()) candidateDiff++
                    if(!invalid&&different) validDiff++
                    if(invalid&&!different) invalidUnchanged++
                    if(different) changed++
                    if((a>.20f)!=(b>.20f)) mask++
                    if((a>=.45f)!=(b>=.45f)) numeric++
                }
                guard()
                val verdict=if(candidateOut!=0||splitDiff!=0||candidateDiff!=0||validDiff!=0||invalidUnchanged!=0||mask!=0||numeric!=0)
                    "HYPOTHESIS_REJECTED" else "SYNTHETIC_CONDITIONAL_PARITY_ONLY"
                val original=if(neg+high>0) "ORIGINAL_RANGE_REJECTED" else "ORIGINAL_SAMPLE_IN_RANGE"
                save("$head elements=$size old_neg=$neg old_high=$high candidate_out=$candidateOut split_diff=$splitDiff " +
                    "candidate_split_diff=$candidateDiff valid_diff=$validDiff invalid_unchanged=$invalidUnchanged changed=$changed " +
                    "mask020_diff=$mask numeric045_diff=$numeric $verdict $original NO_DEPLOYMENT")
            }
        } catch(e:Stopped) {
            save("$head STOPPED stage=$stage reason=${e.code} NO_DEPLOYMENT")
        } catch(e:Throwable) {
            save("$head MEASUREMENT_FAILED stage=$stage error=${e.javaClass.simpleName} NO_DEPLOYMENT")
        }
    }
}
