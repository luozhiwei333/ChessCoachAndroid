package com.chesscoach.armspin

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.app.Activity
import android.app.Instrumentation
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.engine.OCREngine
import com.paddle.ocr.engine.OCREngineResult
import com.paddle.ocr.preprocess.DetPreprocessor
import com.paddle.ocr.util.OpenCVUtils
import java.nio.FloatBuffer
import java.security.MessageDigest
import kotlin.math.ceil

/** Isolated x86 Android CI measurement, never authorizes the original invalid output or any action. */
class FullDetectorParityInstrumentation : Instrumentation() {
    private val shape = longArrayOf(1,1,480,1088)
    private val inputShape = longArrayOf(1,3,480,1088)
    private val modelHashes = linkedMapOf(
        "det/inference.onnx" to "d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e",
        "det/pre.onnx" to "5764b08bf05b098ed82d3f9895a51669089f48f904bf50d0b5279130d588d996",
        "det/conditional-tail.onnx" to "915ee79c00c194b07a8b0806babd7d7b570f5a627871743ec991d2653181c0f4",
        "det/candidate.onnx" to "929c56a377baf3c1980a6bdcbf6d5ac0beece38cde287e2823543237e830d4f3",
        "rec/inference.onnx" to "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634",
        "rec/inference.yml" to "ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1",
    )
    private data class Frame(val file:String,val size:Int,val sha:String)
    private val frames = listOf(
        Frame("frame0.jpg",260667,"cf7f210b66df3aefcea43731483d861d9fc71b9a20a9636871c82ed80902a0a2"),
        Frame("frame1.jpg",273642,"e1424a305c834face8ac711b3d8e16855a31ececc746fefe807aa7405cbdab82"),
        Frame("frame2.jpg",280187,"bc3f1da52093ada0d074ed7beb2f5390b51689295021efd0a4cebb537e6586c2"),
    )

    override fun onCreate(arguments:Bundle?) { super.onCreate(arguments); start() }
    private fun checkedAsset(name:String,sha:String,size:Int?=null):ByteArray {
        val bytes=targetContext.assets.open(name).use { it.readBytes() }
        check(bytes.isNotEmpty() && (size==null || size==bytes.size))
        val got=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
        check(got==sha)
        return bytes
    }

    // Exact frozen JPEG decode and nearest sampling contract from FullOcrArtReplay.
    private fun bitmap(frame:Frame):Bitmap {
        val input=checkedAsset("frames/${frame.file}",frame.sha,frame.size)
        val options=BitmapFactory.Options().apply {
            inScaled=false
            inPreferredConfig=Bitmap.Config.ARGB_8888
            inPreferredColorSpace=ColorSpace.get(ColorSpace.Named.SRGB)
        }
        val native=checkNotNull(BitmapFactory.decodeByteArray(input,0,input.size,options))
        try {
            check(native.width==1600 && native.height==720 && native.config==Bitmap.Config.ARGB_8888)
            check(native.colorSpace?.isSrgb==true)
            val source=IntArray(native.width*native.height)
            native.getPixels(source,0,native.width,0,0,native.width,native.height)
            val w=minOf(native.width,1280)
            val scale=native.width.toFloat()/w
            val h=maxOf(1,ceil(native.height/scale).toInt())
            check(w==1280 && h==576)
            val pixels=IntArray(w*h)
            for(y in 0 until h) {
                val row=minOf(native.height-1,(y*scale).toInt())*native.width
                for(x in 0 until w) {
                    val p=source[row+minOf(native.width-1,(x*scale).toInt())]
                    check((p ushr 24)==255)
                    pixels[y*w+x]=p
                }
            }
            val out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
            return try { out.setPixels(pixels,0,w,0,0,w,h); out.setHasAlpha(false); out }
            catch(error:Throwable) { out.recycle(); throw error }
        } finally { native.recycle() }
    }

    private fun run(env:OrtEnvironment,session:OrtSession,x:FloatArray,dims:LongArray,names:List<String>):List<FloatArray> {
        check(x.size==dims.fold(1L) { a,b->a*b }.toInt() && x.all { it.isFinite() })
        check(session.outputNames==names.toSet())
        OnnxTensor.createTensor(env,FloatBuffer.wrap(x),dims).use { input ->
            session.run(mapOf(session.inputNames.single() to input)).use { result ->
                check(result.size()==names.size)
                return names.map { name ->
                    val tensor=result.get(name).get() as OnnxTensor
                    check(tensor.info.type==OnnxJavaType.FLOAT && tensor.info.shape.contentEquals(shape))
                    val buffer=tensor.floatBuffer
                    check(buffer.remaining()==522240)
                    FloatArray(522240).also { buffer.get(it); check(it.all { v->v.isFinite() }) }
                }
            }
        }
    }

    private fun equal(a:FloatArray,b:FloatArray):Boolean =
        a.size==b.size && a.indices.all { a[it].toRawBits()==b[it].toRawBits() }

    private fun compare(env:OrtEnvironment,full:OrtSession,pre:OrtSession,dual:OrtSession,candidate:OrtSession,
                        x:FloatArray,dims:LongArray,id:String):String {
        check(dims.contentEquals(inputShape))
        val original=run(env,full,x,dims,listOf("fetch_name_0")).single()
        val logits=run(env,pre,x,dims,listOf("Add.221")).single()
        check(equal(original,run(env,full,x,dims,listOf("fetch_name_0")).single()))
        check(equal(logits,run(env,pre,x,dims,listOf("Add.221")).single()))
        val pair=run(env,dual,logits,shape,listOf("baseline","hypothesis"))
        val again=run(env,dual,logits,shape,listOf("baseline","hypothesis"))
        check(equal(pair[0],again[0]) && equal(pair[1],again[1]))
        val cand=run(env,candidate,x,dims,listOf("fetch_name_0")).single()
        check(equal(cand,run(env,candidate,x,dims,listOf("fetch_name_0")).single()))
        var oldNeg=0; var oldHigh=0; var candidateOut=0; var splitDiff=0; var candidateSplitDiff=0
        var validDiff=0; var invalidUnchanged=0; var changed=0; var maskDiff=0; var numericDiff=0
        for(i in original.indices) {
            val a=original[i]; val b=pair[0][i]; val c=cand[i]
            if(c.toRawBits()!=pair[1][i].toRawBits()) candidateSplitDiff++
            val invalid=a<0f || a>1f
            if(a<0f) oldNeg++
            if(a>1f) oldHigh++
            if(c<0f || c>1f) candidateOut++
            if(a.toRawBits()!=b.toRawBits()) splitDiff++
            val different=a.toRawBits()!=c.toRawBits()
            if(different) changed++
            if(!invalid && different) validDiff++
            if(invalid && !different) invalidUnchanged++
            if((a>.20f)!=(c>.20f)) maskDiff++
            if((a>=.45f)!=(c>=.45f)) numericDiff++
        }
        val state=if(candidateSplitDiff!=0 || splitDiff!=0 || candidateOut!=0 || validDiff!=0 || invalidUnchanged!=0 || maskDiff!=0 || numericDiff!=0)
            "HYPOTHESIS_REJECTED" else "OFFLINE_CONDITIONAL_PARITY_ONLY"
        val sourceState=if(oldNeg+oldHigh>0) "ORIGINAL_RANGE_REJECTED" else "ORIGINAL_SAMPLE_IN_RANGE"
        return "FULL_DET_RAW id=$id elements=522240 old_neg=$oldNeg old_high=$oldHigh candidate_out=$candidateOut " +
            "split_diff=$splitDiff candidate_split_diff=$candidateSplitDiff valid_diff=$validDiff invalid_unchanged=$invalidUnchanged changed=$changed " +
            "mask020_diff=$maskDiff numeric045_diff=$numericDiff $state $sourceState"
    }

    private fun makeEngine(candidate:Boolean)=OCREngine(
        targetContext,
        PaddleOCRConfig(detImgMode="BGR",detLimitSideLen=1088,detLimitType="max",detMaxSideLimit=4000,
            detThresh=.20f,detBoxThresh=.45f,detUnclipRatio=1.4f,detMaxCandidates=3000,
            detUseDilation=false,detScoreMode="fast",detBoxType="quad",recScoreThresh=0f,recBatchSize=1),
        EngineConfig(numThreads=4),
        if(candidate) "models/det/candidate.onnx" else "models/det/inference.onnx",
        "models/rec/inference.onnx","models/rec/inference.yml"
    )

    private data class Observation(val r:OCREngineResult,val elapsed:Long)
    private fun observe(engine:OCREngine,bmp:Bitmap):Observation {
        val start=SystemClock.elapsedRealtime()
        // Reference-only offline comparison. It does not publish or approve any original invalid signal.
        val r=engine.runGuarded(bmp) { null }
        val elapsed=(SystemClock.elapsedRealtime()-start).coerceAtLeast(0L)
        check(r.detInputShape==listOf(1,3,480,1088))
        check(r.results.size==r.lineCount && r.lineCount in 1..3000)
        check(r.recInputShapes.sumOf { it[0] }==r.lineCount)
        check(r.recInputShapes.all { it.size==4 && it[0] in 1..4 && it[1]==3 && it[2]==48 && it[3] in 1..3200 })
        for (line in r.results) {
            check(line.confidence.isFinite() && line.confidence in 0f..1f)
            check(line.wordBoxes==null && line.box.points.size==4)
            check(line.box.points.all { p->p.x.isFinite() && p.y.isFinite() &&
                p.x in 0f..bmp.width.toFloat() && p.y in 0f..bmp.height.toFloat() })
        }
        check(listOf(r.detPreprocessMs,r.detInferenceMs,r.detPostprocessMs,
            r.recPreprocessMs,r.recInferenceMs,r.recPostprocessMs).all { it>=0 })
        return Observation(r,elapsed)
    }

    private fun parity(a:OCREngineResult,b:OCREngineResult):Boolean {
        if(a.detInputShape!=b.detInputShape || a.recInputShapes!=b.recInputShapes ||
            a.results.size!=b.results.size) return false
        return a.results.indices.all { i->
            val x=a.results[i]; val y=b.results[i]
            x.text==y.text && x.confidence.toRawBits()==y.confidence.toRawBits() &&
                (.85f<=x.confidence)==(.85f<=y.confidence) && (.90f<=x.confidence)==(.90f<=y.confidence) &&
                (0..3).all { j->
                    x.box.points[j].x.toRawBits()==y.box.points[j].x.toRawBits() &&
                    x.box.points[j].y.toRawBits()==y.box.points[j].y.toRawBits()
                }
        }
    }

    private fun timing(o:Observation):String =
        listOf(o.elapsed,o.r.detPreprocessMs,o.r.detInferenceMs,o.r.detPostprocessMs,
            o.r.recPreprocessMs,o.r.recInferenceMs,o.r.recPostprocessMs).joinToString("/")

    @Suppress("DEPRECATION")
    override fun onStart() {
        val lines=mutableListOf<String>()
        var stage="environment"
        val success=try {
            check(Build.VERSION.SDK_INT==35 && Process.is64Bit() && Build.SUPPORTED_ABIS.firstOrNull()=="x86_64")
            check(targetContext.packageName=="com.chesscoach.fullocrdiagnostic.art")
            check(targetContext.packageManager.getPackageInfo(targetContext.packageName,PackageManager.GET_PERMISSIONS)
                .requestedPermissions.orEmpty().isEmpty())
            check(OpenCVUtils.init(targetContext))
            stage="assets"
            check(targetContext.assets.list("models").orEmpty().toSet()==setOf("det","rec"))
            check(targetContext.assets.list("models/det").orEmpty().toSet()==setOf("inference.onnx","pre.onnx","conditional-tail.onnx","candidate.onnx"))
            check(targetContext.assets.list("models/rec").orEmpty().toSet()==setOf("inference.onnx","inference.yml"))
            check(targetContext.assets.list("frames").orEmpty().toSet()==frames.map { it.file }.toSet())
            modelHashes.forEach { (name,sha)->checkedAsset("models/$name",sha) }
            stage="raw_probe"
            val env=OrtEnvironment.getEnvironment()
            OrtSession.SessionOptions().use { opts ->
                opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                opts.setIntraOpNumThreads(4)
                check(opts.configEntries.isEmpty())
                fun session(name:String)=env.createSession(checkedAsset("models/det/$name",modelHashes.getValue("det/$name")),opts)
                session("inference.onnx").use { full ->
                    session("pre.onnx").use { pre ->
                        session("conditional-tail.onnx").use { dual ->
                            session("candidate.onnx").use { candidate ->
                                val synthetic=SpinInputs(4)
                                lines += compare(env,full,pre,dual,candidate,synthetic.values,synthetic.shape,"synthetic")
                                frames.forEachIndexed { i,frame ->
                                    val bmp=bitmap(frame)
                                    try {
                                        val det=DetPreprocessor.preprocess(bmp,1088,"max",4000,"BGR")
                                        lines += compare(env,full,pre,dual,candidate,det.tensorData,det.shape,"f$i")
                                    } finally { bmp.recycle() }
                                }
                            }
                        }
                    }
                }
            }
            // Numerical mismatch is a hard barrier to launching OCR on the candidate.
            if(lines.any { "HYPOTHESIS_REJECTED" in it }) {
                lines += "FULL_OCR_REFERENCE_NOT_RUN raw_gate_failed"
                false
            } else {
                stage="reference_only_ocr"
                val a=makeEngine(false)
                try {
                    val b=makeEngine(true)
                    try {
                        frames.forEachIndexed { i,frame ->
                            val bmp=bitmap(frame)
                            try {
                                // ABBA, raw emulator timing only, no operational deadline override.
                                val a1=observe(a,bmp);val b1=observe(b,bmp)
                                val b2=observe(b,bmp);val a2=observe(a,bmp)
                                val same=parity(a1.r,a2.r) && parity(a1.r,b1.r) && parity(a1.r,b2.r)
                                lines += "FULL_OCR_REF_COMPARE id=f$i same=$same lines=${a1.r.lineCount} batches=${a1.r.recInputShapes.size} " +
                                    "a1=${timing(a1)} b1=${timing(b1)} b2=${timing(b2)} a2=${timing(a2)}"
                            } finally { bmp.recycle() }
                        }
                    } finally { b.release() }
                } finally { a.release() }
                lines.filter { it.startsWith("FULL_OCR_REF_COMPARE") }.size==3 && lines.none { "same=false" in it }
            }
        } catch(error:Throwable) {
            lines.clear()
            lines += "MEASUREMENT_FAILED stage=$stage error=${error.javaClass.simpleName}"
            false
        }
        finish(if(success) Activity.RESULT_OK else Activity.RESULT_CANCELED,Bundle().apply {
            putString("measurement_status",if(success) "REFERENCE_PARITY_ONLY_NO_DEPLOYMENT" else "FAILED")
            lines.forEachIndexed { index,line -> putString("measurement_line_$index",line) }
        })
    }
}
