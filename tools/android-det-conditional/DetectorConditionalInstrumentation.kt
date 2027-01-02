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
import com.paddle.ocr.preprocess.DetPreprocessor
import com.paddle.ocr.util.OpenCVUtils
import java.nio.FloatBuffer
import java.security.MessageDigest
import kotlin.math.ceil

/** Isolated x86 Android CI measurement, never authorizes the original invalid output or any action. */
class DetectorConditionalInstrumentation : Instrumentation() {
    private val shape = longArrayOf(1,1,480,1088)
    private val inputShape = longArrayOf(1,3,480,1088)
    private val modelHashes = linkedMapOf(
        "det.onnx" to "d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e",
        "pre.onnx" to "5764b08bf05b098ed82d3f9895a51669089f48f904bf50d0b5279130d588d996",
        "conditional.onnx" to "915ee79c00c194b07a8b0806babd7d7b570f5a627871743ec991d2653181c0f4",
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

    private fun compare(env:OrtEnvironment,full:OrtSession,pre:OrtSession,dual:OrtSession,
                        x:FloatArray,dims:LongArray,id:String):String {
        check(dims.contentEquals(inputShape))
        val original=run(env,full,x,dims,listOf("fetch_name_0")).single()
        val logits=run(env,pre,x,dims,listOf("Add.221")).single()
        check(equal(original,run(env,full,x,dims,listOf("fetch_name_0")).single()))
        check(equal(logits,run(env,pre,x,dims,listOf("Add.221")).single()))
        val pair=run(env,dual,logits,shape,listOf("baseline","hypothesis"))
        val again=run(env,dual,logits,shape,listOf("baseline","hypothesis"))
        check(equal(pair[0],again[0]) && equal(pair[1],again[1]))
        var oldNeg=0; var oldHigh=0; var candidateOut=0; var splitDiff=0
        var validDiff=0; var invalidUnchanged=0; var changed=0; var maskDiff=0; var numericDiff=0
        for(i in original.indices) {
            val a=original[i]; val b=pair[0][i]; val c=pair[1][i]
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
        val state=if(splitDiff!=0 || candidateOut!=0 || validDiff!=0 || invalidUnchanged!=0 || maskDiff!=0 || numericDiff!=0)
            "HYPOTHESIS_REJECTED" else "OFFLINE_CONDITIONAL_PARITY_ONLY"
        val sourceState=if(oldNeg+oldHigh>0) "ORIGINAL_RANGE_REJECTED" else "ORIGINAL_SAMPLE_IN_RANGE"
        return "DET_CONDITIONAL id=$id elements=522240 old_neg=$oldNeg old_high=$oldHigh candidate_out=$candidateOut " +
            "split_diff=$splitDiff valid_diff=$validDiff invalid_unchanged=$invalidUnchanged changed=$changed " +
            "mask020_diff=$maskDiff numeric045_diff=$numericDiff $state $sourceState"
    }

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
            val dir=targetContext.assets.list("models").orEmpty().toSet()
            check(dir==modelHashes.keys)
            check(targetContext.assets.list("frames").orEmpty().toSet()==frames.map { it.file }.toSet())
            val models=modelHashes.mapValues { (name,sha)->checkedAsset("models/$name",sha) }
            stage="numeric_probe"
            val env=OrtEnvironment.getEnvironment()
            OrtSession.SessionOptions().use { opts ->
                opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                opts.setIntraOpNumThreads(4)
                check(opts.configEntries.isEmpty())
                env.createSession(models.getValue("det.onnx"),opts).use { full ->
                    env.createSession(models.getValue("pre.onnx"),opts).use { pre ->
                        env.createSession(models.getValue("conditional.onnx"),opts).use { dual ->
                            val synthetic=SpinInputs(4)
                            lines += compare(env,full,pre,dual,synthetic.values,synthetic.shape,"synthetic")
                            frames.forEachIndexed { i,frame ->
                                val bmp=bitmap(frame)
                                try {
                                    val det=DetPreprocessor.preprocess(bmp,1088,"max",4000,"BGR")
                                    lines += compare(env,full,pre,dual,det.tensorData,det.shape,"f$i")
                                } finally { bmp.recycle() }
                            }
                        }
                    }
                }
            }
            true
        } catch(error:Throwable) {
            lines.clear()
            lines += "MEASUREMENT_FAILED stage=$stage error=${error.javaClass.simpleName}"
            false
        }
        finish(if(success) Activity.RESULT_OK else Activity.RESULT_CANCELED,Bundle().apply {
            putString("measurement_status",if(success) "COMPLETE_NO_DEPLOYMENT" else "FAILED")
            lines.forEachIndexed { index,line -> putString("measurement_line_$index",line) }
        })
    }
}
