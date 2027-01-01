package com.paddle.ocr.preprocess

import nu.pattern.OpenCV
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import java.util.Random

/** Desktop-only full preprocessing parity against the prior RecPreprocessor source
 * compiled as LegacyRecPreprocessor. No user images; see audit doc for compiling.
 */
fun main() {
    OpenCV.loadLocally()
    check(Core.VERSION.startsWith("4.5.3"))
    val rng = Random(17012027)
    val cases = listOf(
        listOf(32 to 48), listOf(64 to 48), listOf(65 to 48),
        listOf(13 to 29, 97 to 48), listOf(32 to 48, 320 to 48),
        listOf(32 to 48, 97 to 48, 191 to 48, 320 to 48),
        listOf(32 to 48, 321 to 48), listOf(1280 to 48),
        listOf(3200 to 48), List(5) {32 to 48},
    )
    var direct = 0
    var fallback = 0
    var count = 0L
    fun compare(crops: List<Mat>) {
        val old = LegacyRecPreprocessor.preprocessBatch(crops)
        val actual = RecPreprocessor.preprocessBatch(crops)
        check(old.shape.contentEquals(actual.shape))
        check(old.tensorData.size == actual.tensorData.size)
        for (i in old.tensorData.indices) {
            check(old.tensorData[i].toRawBits() == actual.tensorData[i].toRawBits()) {
                "CHW full preprocess mismatch at $i"
            }
        }
        if (RecognitionChwPacking.canUse(crops.size, actual.shape[3].toInt())) direct++ else fallback++
        count += actual.tensorData.size
    }
    for (case in cases) {
        val mats = case.map { (w,h) ->
            Mat(h,w,CvType.CV_8UC3).also { m ->
                val bytes = ByteArray(h*w*3)
                rng.nextBytes(bytes)
                check(m.put(0,0,bytes) == bytes.size)
            }
        }
        try { compare(mats) } finally { mats.forEach { it.release() } }
    }
    val root = Mat(48,104,CvType.CV_8UC3)
    val raw = ByteArray(48*104*3)
    rng.nextBytes(raw)
    check(root.put(0,0,raw) == raw.size)
    val roi = root.submat(0,48,3,100)
    val roi2 = root.submat(0,48,3,67)
    try {
        check(!roi.isContinuous && !roi2.isContinuous)
        compare(listOf(roi,roi2))
    } finally { roi2.release(); roi.release(); root.release() }

    // Float input is not a normal capture input, but exercises special-bit
    // propagation through the unchanged OpenCV preprocessing arithmetic.
    val special = Mat(48,32,CvType.CV_32FC3)
    val f = FloatArray(48*32*3) {
        when (it % 6) {
            0 -> -0f
            1 -> Float.fromBits(0x7fc12345)
            2 -> Float.POSITIVE_INFINITY
            3 -> Float.NEGATIVE_INFINITY
            4 -> Float.fromBits(1)
            else -> .9f
        }
    }
    check(special.put(0,0,f) == f.size*Float.SIZE_BYTES)
    try { compare(listOf(special)) } finally { special.release() }
    println("CHW_FULL_PREPROCESS parity=true direct_cases=$direct fallback_cases=$fallback values=$count")
    check(direct>0 && fallback>0)
}
