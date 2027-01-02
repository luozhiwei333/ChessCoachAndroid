package com.paddle.ocr.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.os.SystemClock
import ai.onnxruntime.OrtSession
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.model.ModelConfig
import com.paddle.ocr.util.OpenCVUtils
import org.opencv.core.Core
import java.security.MessageDigest

/** Used only by the temporary, narrowly injected ORTSessionManager copy. */
internal object SpinProbeOptions {
    private var selected: Boolean? = null
    private var visits=0

    fun begin(disabled: Boolean) {
        check(selected==null && visits==0)
        selected=disabled
    }
    fun configure(options: OrtSession.SessionOptions, threads: Int) {
        val disable=checkNotNull(selected)
        check(threads==4 && visits==0 && options.configEntries.isEmpty())
        if(disable) options.addConfigEntry("session.intra_op.allow_spinning","0")
        val expected=if(disable) mapOf("session.intra_op.allow_spinning" to "0") else emptyMap()
        check(options.configEntries==expected)
        visits++
    }
    fun verify() { check(selected!=null && visits==1) }
    fun reset() { selected=null; visits=0 }
}

/** Isolated offline integration. Never linked to CaptureService, publication, game or actions. */
internal object ArmFullOcrBenchmark {
    private val modelAssets = linkedMapOf(
        "models/det/inference.onnx" to "929c56a377baf3c1980a6bdcbf6d5ac0beece38cde287e2823543237e830d4f3",
        "models/rec/inference.onnx" to "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634",
        "models/rec/inference.yml" to "ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1",
    )
    private fun hex(bytes:ByteArray)=bytes.joinToString("") { "%02x".format(it.toInt() and 255) }

    private fun verifyAssets(context:Context) {
        check(context.assets.list("models").orEmpty().toSet()==setOf("det","rec"))
        check(context.assets.list("models/det").orEmpty().toSet()==setOf("inference.onnx"))
        check(context.assets.list("models/rec").orEmpty().toSet()==setOf("inference.onnx","inference.yml"))
        check(context.assets.list("frames").orEmpty().isEmpty())
        for ((name,sha) in modelAssets) {
            val digest=MessageDigest.getInstance("SHA-256")
            context.assets.open(name).use { input ->
                val buffer=ByteArray(65536)
                while(true) {
                    val n=input.read(buffer)
                    if(n==-1) break
                    check(n>0)
                    digest.update(buffer,0,n)
                }
            }
            check(hex(digest.digest())==sha)
        }
    }

    /** Only a file explicitly chosen via Android's document picker. No URI,
     * pixels, filename, hashes or OCR text are persisted or reported. */
    fun bitmap(context:Context, uri:android.net.Uri, active:()->Boolean):Bitmap {
        check(uri.scheme=="content" && active())
        val bytes=context.contentResolver.openInputStream(uri)?.use { input ->
            val out=java.io.ByteArrayOutputStream()
            val buffer=ByteArray(65536)
            while(true) {
                check(active())
                val n=input.read(buffer)
                if(n==-1) break
                check(n>0 && out.size()+n<=20*1024*1024)
                out.write(buffer,0,n)
            }
            out.toByteArray()
        } ?: error("no_input")
        check(active())
        val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
        check(bounds.outMimeType in setOf("image/png","image/jpeg","image/webp"))
        check(bounds.outWidth in 1280..4096 && bounds.outHeight in 576..2048 &&
            bounds.outWidth.toLong()*bounds.outHeight<=8_388_608L)
        // Fixed landscape 20:9 family used by the recorded mobile fixture.
        check(bounds.outWidth.toLong()*9==bounds.outHeight.toLong()*20)
        val options=BitmapFactory.Options().apply {
            inScaled=false
            inPreferredConfig=Bitmap.Config.ARGB_8888
            inPreferredColorSpace=ColorSpace.get(ColorSpace.Named.SRGB)
        }
        val native=checkNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size,options))
        try {
            check(active())
            check(native.width==bounds.outWidth && native.height==bounds.outHeight &&
                native.config==Bitmap.Config.ARGB_8888 && native.colorSpace?.isSrgb==true)
            val source=IntArray(native.width*native.height)
            native.getPixels(source,0,native.width,0,0,native.width,native.height)
            val w=1280
            val h=576
            val scale=native.width.toFloat()/w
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
            return try { out.setPixels(pixels,0,w,0,0,w,h);out.setHasAlpha(false);out }
            catch(error:Throwable) { out.recycle();throw error }
        } finally { native.recycle() }
    }

    // Explicit mirror of production PaddleOcrEngine.initialize at reviewed source.
    private fun engine(context: Context) = OCREngine(
        context,
        PaddleOCRConfig(detImgMode="BGR",detLimitSideLen=1088,detLimitType="max",detMaxSideLimit=4000,
            detThresh=.20f,detBoxThresh=.45f,detUnclipRatio=1.4f,detMaxCandidates=3000,
            detUseDilation=false,detScoreMode="fast",detBoxType="quad",recScoreThresh=0f,recBatchSize=1),
        EngineConfig(numThreads=4),
        "models/det/inference.onnx","models/rec/inference.onnx","models/rec/inference.yml",
    )
    private fun gate(c: Float, threshold: Float): Boolean = c in threshold..1f

    private fun proveExpired(engine: OCREngine, image: Bitmap) {
        // Deterministic already-expired fixture, not production elapsed-time policy.
        // No native call or result may occur after this fail-closed first guard.
        var checks=0
        val thrown=runCatching { engine.runGuarded(image) { checks++; "ocr_budget_exhausted" } }.exceptionOrNull()
        check(thrown is OcrWorkAborted)
        check(checks==1 && thrown.reasonCode=="ocr_budget_exhausted" && thrown.checkpoint=="before_bitmap")
        val t=checkNotNull(thrown.timing)
        check(t.detectionMs==null && t.recBatches==0 && t.recPreMs==0L && t.recInferenceMs==0L && t.recPostMs==0L)
        check(t.recOrtTiming==RecognitionOrtTiming())
    }

    private data class Observation(val result: OCREngineResult, val summary: String)
    private fun observe(engine: OCREngine, bitmap: Bitmap, id: String, guard:()->String?): Observation {
        val start=SystemClock.elapsedRealtime()
        // Deliberately complete the offline fixture to obtain phases; no
        // production call sites, budgets or publication gate are modified.
        val r=engine.runGuarded(bitmap,guard)
        val elapsed=(SystemClock.elapsedRealtime()-start).coerceAtLeast(0L)
        check(!bitmap.isRecycled)
        check(r.detInputShape==listOf(1,3,480,1088))
        check(r.results.size==r.lineCount && r.lineCount in 1..3000)
        check(r.recInputShapes.isNotEmpty() && r.recInputShapes.size<=3000)
        check(r.recInputShapes.all { it.size==4 && it[0] in 1..4 && it[1]==3 && it[2]==48 && it[3] in 1..3200 })
        check(r.recInputShapes.sumOf { it[0] }==r.lineCount)
        val phases=listOf(r.detPreprocessMs,r.detInferenceMs,r.detPostprocessMs,
            r.recPreprocessMs,r.recInferenceMs,r.recPostprocessMs)
        check(phases.all { it>=0L })
        check(r.detectionTimeMs==phases.take(3).sum() && r.recognitionTimeMs==phases.drop(3).sum())
        val ort=r.recOrtTiming
        check(listOf(ort.inputCalls,ort.nativeCalls,ort.outputCalls).all { it==r.recInputShapes.size })
        check(listOf(ort.inputMs,ort.nativeMs,ort.outputMs).all { it>=0L })
        check(r.perLineRecMs.isEmpty()) // guarded equal-width path, not singleton API
        for (line in r.results) {
            check(line.confidence.isFinite() && line.confidence in 0f..1f)
            check(line.wordBoxes==null && line.box.points.size==4)
            check(line.box.points.all { p -> p.x.isFinite() && p.y.isFinite() &&
                p.x in 0f..bitmap.width.toFloat() && p.y in 0f..bitmap.height.toFloat() })
        }
        val lineCount=r.lineCount
        val empty=r.results.count { it.text.isEmpty() }
        val g85=r.results.count { gate(it.confidence,.85f) }
        val g90=r.results.count { gate(it.confidence,.90f) }
        val summary="FRAME id=$id lines=$lineCount batches=${r.recInputShapes.size} max_batch=${r.recInputShapes.maxOf { it[0] }} " +
            "empty=$empty gate85=$g85 gate90=$g90 det_shape=480x1088 " +
            "det_pre=${r.detPreprocessMs} det_inf=${r.detInferenceMs} det_post=${r.detPostprocessMs} " +
            "rec_pre=${r.recPreprocessMs} rec_inf=${r.recInferenceMs} rec_post=${r.recPostprocessMs} " +
            "ort_input=${ort.inputMs} ort_native=${ort.nativeMs} ort_output=${ort.outputMs} " +
            "ort_calls=${ort.inputCalls}/${ort.nativeCalls}/${ort.outputCalls} elapsed=$elapsed"
        return Observation(r,summary)
    }

    private data class RepeatResult(val line: String, val passed: Boolean)
    data class Report(val lines: List<String>, val passed: Boolean)

    private fun repeat(first: OCREngineResult, second: OCREngineResult): RepeatResult {
        val sameShapes=first.detInputShape==second.detInputShape && first.recInputShapes==second.recInputShapes
        var textMismatch=0
        var coordinateBitMismatch=0
        var confidenceBitMismatch=0
        var gateMismatch=0
        for(i in 0 until minOf(first.results.size,second.results.size)) {
            val a=first.results[i]
            val b=second.results[i]
            if(a.text!=b.text) textMismatch++
            if(a.confidence.toRawBits()!=b.confidence.toRawBits()) confidenceBitMismatch++
            for(threshold in listOf(.85f,.90f)) {
                if(gate(a.confidence,threshold)!=gate(b.confidence,threshold)) gateMismatch++
            }
            for(j in 0 until 4) {
                if(a.box.points[j].x.toRawBits()!=b.box.points[j].x.toRawBits()) coordinateBitMismatch++
                if(a.box.points[j].y.toRawBits()!=b.box.points[j].y.toRawBits()) coordinateBitMismatch++
            }
        }
        val passed=first.lineCount==second.lineCount && sameShapes && textMismatch==0 &&
            coordinateBitMismatch==0 && confidenceBitMismatch==0 && gateMismatch==0
        return RepeatResult("PARITY lines_a=${first.lineCount} lines_b=${second.lineCount} " +
            "text_mismatch=$textMismatch box_bit_mismatch=$coordinateBitMismatch " +
            "confidence_bit_mismatch=$confidenceBitMismatch gate_mismatch=$gateMismatch shapes_equal=$sameShapes",passed)
    }

    fun run(context:Context,image:Bitmap,active:()->Boolean):Report {
        check(android.os.Build.VERSION.SDK_INT>=35 && android.os.Process.is64Bit() &&
            android.os.Build.SUPPORTED_ABIS.firstOrNull()=="arm64-v8a")
        check(context.packageName=="com.chesscoach.armocrbench")
        @Suppress("DEPRECATION")
        val permissions=context.packageManager.getPackageInfo(context.packageName,
            android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        check(permissions.isEmpty())
        val started=SystemClock.elapsedRealtime()
        val guard:()->String?={
            val now=SystemClock.elapsedRealtime()
            if(!active() || now<started || now-started>120000L) "diagnostic_stopped" else null
        }
        fun requireActive() { check(guard()==null) }
        requireActive()
        verifyAssets(context)
        check(OpenCVUtils.init(context) && Core.VERSION=="4.5.3")
        check(ModelConfig.parse(context,"models/rec/inference.yml").characterList.size==18709)
        check(image.width==1280 && image.height==576 && !image.isRecycled)
        val lines=mutableListOf("ARM_FULL_OCR_BENCH_V1 sdk=${android.os.Build.VERSION.SDK_INT} abi=arm64-v8a permissions=0",
            "assets_sha256=PASS count=3 dictionary=18709",
            "fixture=input_1280x576 det_edge=1088 threads=4 spinning=default,off,off,default offline_completion_only=true")
        var ref:OCREngineResult?=null
        var candidateRef:OCREngineResult?=null
        var allEqual=true
        for((block,disabled) in listOf(false,true,true,false).withIndex()) {
            requireActive()
            val start=SystemClock.elapsedRealtime()
            SpinProbeOptions.begin(disabled)
            val ocr=try {
                engine(context).let { loaded ->
                    try { SpinProbeOptions.verify();loaded }
                    catch(error:Throwable) { loaded.release();throw error }
                }
            } finally { SpinProbeOptions.reset() }
            try {
                lines+="BLOCK id=b$block threads=4 spinning=${if(disabled) "off" else "default"} config_verified=true engine_load_ms=${SystemClock.elapsedRealtime()-start}"
                requireActive()
                proveExpired(ocr,image)
                lines+="expired_guard=PASS checkpoint=before_bitmap native_calls=0"
                // Same immutable selected bitmap in all four independent blocks.
                // One warm-up and two timed observations per block.
                for(position in 0..2) {
                    requireActive()
                    val id="b${block}_p$position"
                    val observation=observe(ocr,image,id,guard)
                    requireActive()
                    lines+=observation.summary
                    val previous=ref
                    if(previous==null) { ref=observation.result;lines+="REFERENCE id=$id" }
                    else {
                        val parity=repeat(previous,observation.result)
                        allEqual=allEqual && parity.passed
                        lines+=parity.line.replace("PARITY ","PARITY scope=baseline id=$id ")
                    }
                    if(disabled) {
                        val previousCandidate=candidateRef
                        if(previousCandidate==null) { candidateRef=observation.result;lines+="CANDIDATE_REFERENCE id=$id" }
                        else {
                            val parity=repeat(previousCandidate,observation.result)
                            allEqual=allEqual && parity.passed
                            lines+=parity.line.replace("PARITY ","PARITY scope=candidate id=$id ")
                        }
                    }
                }
            } finally { ocr.release() }
        }
        requireActive()
        check(ref!=null && candidateRef!=null)
        lines+=if(allEqual) "RESULT=PASS calls=12 measured=8 parity_checks=16 NO_DEPLOYMENT"
            else "RESULT=FAIL stage=profile_bit_parity NO_DEPLOYMENT"
        return Report(lines,allEqual)
    }
}
