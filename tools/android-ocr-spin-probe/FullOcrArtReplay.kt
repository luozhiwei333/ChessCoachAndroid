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
import kotlin.math.ceil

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
internal object FullOcrArtReplay {
    private val modelAssets = linkedMapOf(
        "models/det/inference.onnx" to "d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e",
        "models/rec/inference.onnx" to "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634",
        "models/rec/inference.yml" to "ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1",
    )
    private data class Frame(val name: String, val size: Int, val sha: String)
    private val frames = listOf(
        Frame("frame0.jpg",260667,"cf7f210b66df3aefcea43731483d861d9fc71b9a20a9636871c82ed80902a0a2"),
        Frame("frame1.jpg",273642,"e1424a305c834face8ac711b3d8e16855a31ececc746fefe807aa7405cbdab82"),
        Frame("frame2.jpg",280187,"bc3f1da52093ada0d074ed7beb2f5390b51689295021efd0a4cebb537e6586c2"),
    )
    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }

    private fun verifyAssets(context: Context) {
        check(context.assets.list("models").orEmpty().toSet() == setOf("det","rec"))
        check(context.assets.list("models/det").orEmpty().toSet() == setOf("inference.onnx"))
        check(context.assets.list("models/rec").orEmpty().toSet() == setOf("inference.onnx","inference.yml"))
        check(context.assets.list("frames").orEmpty().toSet() == frames.map { it.name }.toSet())
        val expected = modelAssets + frames.associate { "frames/${it.name}" to it.sha }
        check(expected.size == 6)
        for ((name, sha) in expected) {
            val digest = MessageDigest.getInstance("SHA-256")
            var length=0L
            context.assets.open(name).use { input ->
                val buffer=ByteArray(65536)
                while (true) {
                    val n=input.read(buffer)
                    if(n==-1) break
                    check(n>0)
                    digest.update(buffer,0,n)
                    length+=n
                }
            }
            check(length>0 && hex(digest.digest()) == sha)
            if(name.startsWith("frames/")) check(length == frames.single { "frames/${it.name}" == name }.size.toLong())
        }
    }

    /** Original JPEG asset, decoded by Android; nearest coordinate selection only,
     * matching CaptureRgba width cap formula. Not a capture plane or screenshot API.
     */
    private fun bitmap(context: Context, frame: Frame): Bitmap {
        val input=context.assets.open("frames/${frame.name}").use { it.readBytes() }
        check(input.size == frame.size && hex(MessageDigest.getInstance("SHA-256").digest(input)) == frame.sha)
        val options=BitmapFactory.Options().apply {
            inScaled=false
            inPreferredConfig=Bitmap.Config.ARGB_8888
            inPreferredColorSpace=ColorSpace.get(ColorSpace.Named.SRGB)
        }
        val native=checkNotNull(BitmapFactory.decodeByteArray(input,0,input.size,options))
        try {
            check(native.width==1600 && native.height==720 && native.config==Bitmap.Config.ARGB_8888)
            check(native.colorSpace?.isSrgb == true)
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
                    check((p ushr 24) == 255)
                    pixels[y*w+x]=p
                }
            }
            val out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
            return try {
                out.setPixels(pixels,0,w,0,0,w,h)
                out.setHasAlpha(false)
                out
            } catch(error:Throwable) {
                out.recycle()
                throw error
            }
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
    private fun observe(engine: OCREngine, bitmap: Bitmap, id: String): Observation {
        val start=SystemClock.elapsedRealtime()
        // Deliberately complete the offline fixture to obtain phases; no
        // production call sites, budgets or publication gate are modified.
        val r=engine.runGuarded(bitmap) { null }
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

    fun run(context: Context): Report {
        verifyAssets(context)
        check(OpenCVUtils.init(context) && Core.VERSION=="4.5.3")
        check(ModelConfig.parse(context,"models/rec/inference.yml").characterList.size==18709)
        val lines=mutableListOf("assets_sha256=PASS count=6 dictionary=18709",
            "fixture=input_1280x576 det_edge=1088 threads=4 spinning=default,off,off,default guarded_equal_width=true offline_completion_only=true")
        val refs=mutableMapOf<Int,OCREngineResult>()
        val candidateRefs=mutableMapOf<Int,OCREngineResult>()
        var allEqual=true
        for((block,disabled) in listOf(false,true,true,false).withIndex()) {
            val start=SystemClock.elapsedRealtime()
            SpinProbeOptions.begin(disabled)
            val ocr=try {
                engine(context).let { loaded ->
                    try { SpinProbeOptions.verify(); loaded }
                    catch(error:Throwable) { loaded.release(); throw error }
                }
            } finally { SpinProbeOptions.reset() }
            try {
                lines += "BLOCK id=b$block threads=4 spinning=${if(disabled) "off" else "default"} config_verified=true engine_load_ms=${(SystemClock.elapsedRealtime()-start).coerceAtLeast(0L)}"
                // Each independently loaded engine receives the same cold f0 warm-up.
                // Only one profile is resident; no idle ORT worker pool competes.
                val order=listOf(0) + if(block<2) listOf(0,1,2) else listOf(2,1,0)
                for((position,index) in order.withIndex()) {
                    val image=bitmap(context,frames[index])
                    try {
                        if(position==0) {
                            proveExpired(ocr,image)
                            lines += "expired_guard=PASS checkpoint=before_bitmap native_calls=0"
                        }
                        val id="b${block}_p${position}_f$index"
                        val observation=observe(ocr,image,id)
                        lines += observation.summary
                        val ref=refs[index]
                        if(ref==null) {
                            check(block==0)
                            refs[index]=observation.result
                            lines += "REFERENCE id=$id"
                        } else {
                            val parity=repeat(ref,observation.result)
                            allEqual=allEqual && parity.passed
                            lines += parity.line.replace("PARITY ","PARITY scope=baseline id=$id ")
                        }
                        if(disabled) {
                            val candidateRef=candidateRefs[index]
                            if(candidateRef==null) {
                                check(block==1)
                                candidateRefs[index]=observation.result
                                lines += "CANDIDATE_REFERENCE id=$id"
                            } else {
                                val parity=repeat(candidateRef,observation.result)
                                allEqual=allEqual && parity.passed
                                lines += parity.line.replace("PARITY ","PARITY scope=candidate id=$id ")
                            }
                        }
                    } finally { image.recycle() }
                }
            } finally { ocr.release() }
        }
        check(refs.size==3 && candidateRefs.size==3)
        return Report(lines,allEqual)
    }
}
