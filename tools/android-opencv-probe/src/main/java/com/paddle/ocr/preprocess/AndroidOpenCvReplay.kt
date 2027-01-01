package com.paddle.ocr.preprocess

import android.graphics.Bitmap
import com.paddle.ocr.util.BitmapUtils
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc
import java.io.ByteArrayOutputStream
import java.util.Random

internal class SyntheticReplayFailure(val fixture: String, cause: Throwable) : RuntimeException(cause)

/** Synthetic-only Android OpenCV JNI and CHW protocol. Not linked into production. */
internal object AndroidOpenCvReplay {
    private fun pixels(bitmap: Bitmap): IntArray =
        IntArray(bitmap.width * bitmap.height).also {
            bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }

    private fun bytes(mat: Mat, type: Int, width: Int, height: Int, channels: Int): ByteArray {
        check(mat.type() == type && mat.cols() == width && mat.rows() == height)
        return ByteArray(width * height * channels).also { check(mat.get(0, 0, it) == it.size) }
    }

    private fun color(i: Int, alpha: Int = 255): Int {
        val r = (i * 37 + 11) and 255
        val g = (i * 71 + 3) and 255
        val b = (i * 19 + 251) and 255
        return (alpha shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun expectedOpaque(colors: IntArray, rgb: Boolean): ByteArray =
        ByteArray(colors.size * 3).also { out ->
            for (i in colors.indices) {
                val p = colors[i]
                check((p ushr 24) == 255)
                val r = (p ushr 16).toByte()
                val g = (p ushr 8).toByte()
                val b = p.toByte()
                out[3*i] = if (rgb) r else b
                out[3*i+1] = g
                out[3*i+2] = if (rgb) b else r
            }
        }

    private fun expectedFromRgba(rgba: ByteArray, rgb: Boolean): ByteArray =
        ByteArray(rgba.size / 4 * 3).also { out ->
            for (i in 0 until rgba.size / 4) {
                out[3*i] = rgba[4*i + if (rgb) 0 else 2]
                out[3*i+1] = rgba[4*i+1]
                out[3*i+2] = rgba[4*i + if (rgb) 2 else 0]
            }
        }

    // A conservative fixture eligibility condition ONLY; no production shortcut.
    private fun opaqueShortcutFixture(bitmap: Bitmap): Boolean =
        !bitmap.isRecycled && bitmap.config == Bitmap.Config.ARGB_8888 &&
            !bitmap.hasAlpha() && bitmap.colorSpace?.isSrgb == true

    private fun verifyOpaqueBitmap(bitmap: Bitmap, checkShortcut: Boolean, checkPng: Boolean) {
        val width = bitmap.width
        val height = bitmap.height
        val original = pixels(bitmap)
        val expectedBgr = expectedOpaque(original, false)
        val expectedRgb = expectedOpaque(original, true)
        val bgr = BitmapUtils.bitmapToBGRMat(bitmap)
        val rgb = BitmapUtils.bitmapToRGBMat(bitmap)
        val directRgba = Mat()
        try {
            check(bytes(bgr, CvType.CV_8UC3, width, height, 3).contentEquals(expectedBgr))
            check(bytes(rgb, CvType.CV_8UC3, width, height, 3).contentEquals(expectedRgb))
            val roundtrip = BitmapUtils.bgrMatToBitmap(bgr)
            try { check(pixels(roundtrip).contentEquals(original)) } finally { roundtrip.recycle() }
            if (checkPng) {
                val encoded = ByteArrayOutputStream()
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, encoded))
                val decoded = BitmapUtils.imdecodeBGR(encoded.toByteArray())
                try {
                    check(bytes(decoded, CvType.CV_8UC3, width, height, 3).contentEquals(expectedBgr))
                } finally { decoded.release() }
            }
            check(!bitmap.isRecycled && pixels(bitmap).contentEquals(original))
            if (checkShortcut) {
                check(opaqueShortcutFixture(bitmap))
                Utils.bitmapToMat(bitmap, directRgba, false)
                val raw = bytes(directRgba, CvType.CV_8UC4, width, height, 4)
                check(expectedFromRgba(raw, false).contentEquals(expectedBgr))
                check(expectedFromRgba(raw, true).contentEquals(expectedRgb))
                for (i in original.indices) check((raw[i*4+3].toInt() and 255) == 255)
                check(!bitmap.isRecycled && pixels(bitmap).contentEquals(original))
                bitmap.recycle()
                // Native output must remain owned after source is destroyed.
                check(bytes(directRgba, CvType.CV_8UC4, width, height, 4).contentEquals(raw))
            } else {
                check(!opaqueShortcutFixture(bitmap))
            }
        } finally {
            directRgba.release()
            rgb.release()
            bgr.release()
        }
    }

    private fun verifyBitmapConversions(): String {
        val opaque = Bitmap.createBitmap(7, 5, Bitmap.Config.ARGB_8888)
        try {
            opaque.setPixels(IntArray(35) { color(it) }, 0, 7, 0, 0, 7, 5)
            opaque.setHasAlpha(false)
            verifyOpaqueBitmap(opaque, checkShortcut = true, checkPng = true)
            check(opaque.isRecycled)
        } finally { if (!opaque.isRecycled) opaque.recycle() }

        val reduced = Bitmap.createBitmap(5, 3, Bitmap.Config.RGB_565)
        try {
            reduced.setPixels(IntArray(15) { i ->
                val r = if ((i and 1) != 0) 255 else 0
                val g = if ((i and 2) != 0) 255 else 0
                val b = if ((i and 4) != 0) 255 else 0
                (255 shl 24) or (r shl 16) or (g shl 8) or b
            }, 0, 5, 0, 0, 5, 3)
            // Expected is RGB565's actual opaque expanded color (not original
            // 8-bit input, which the bitmap already quantized).
            verifyOpaqueBitmap(reduced, checkShortcut = false, checkPng = false)
        } finally { reduced.recycle() }

        val alpha = Bitmap.createBitmap(7, 5, Bitmap.Config.ARGB_8888)
        val expectedRgba = Mat()
        try {
            val alphas = intArrayOf(0, 1, 63, 127, 254, 255)
            alpha.setHasAlpha(true)
            alpha.setPixels(IntArray(35) { color(it + 7, alphas[it % alphas.size]) }, 0, 7, 0, 0, 7, 5)
            check(!opaqueShortcutFixture(alpha))
            val original = pixels(alpha)
            // Android stores premultiplied pixels; do not assume logical
            // getPixels() straight RGB equals raw stored RGB at alpha<255.
            // Independent reference is direct RGBA JNI read of separate copy
            // with explicit unPremultiplyAlpha=false, followed by manual swizzle.
            val copy = checkNotNull(alpha.copy(Bitmap.Config.ARGB_8888, false))
            try { Utils.bitmapToMat(copy, expectedRgba, false) } finally { copy.recycle() }
            val rgba = bytes(expectedRgba, CvType.CV_8UC4, 7, 5, 4)
            for (i in original.indices) check((rgba[4*i+3].toInt() and 255) == (original[i] ushr 24))
            val bgr = BitmapUtils.bitmapToBGRMat(alpha)
            val rgb = BitmapUtils.bitmapToRGBMat(alpha)
            try {
                check(bytes(bgr, CvType.CV_8UC3, 7, 5, 3).contentEquals(expectedFromRgba(rgba, false)))
                check(bytes(rgb, CvType.CV_8UC3, 7, 5, 3).contentEquals(expectedFromRgba(rgba, true)))
                check(!alpha.isRecycled && pixels(alpha).contentEquals(original))
            } finally { rgb.release(); bgr.release() }
        } finally { expectedRgba.release(); alpha.recycle() }
        return "BITMAP_UTILS opaque_pixels=35 rgb565_pixels=15 alpha_reference_pixels=35 png_pixels=35 roundtrip_pixels=50 shortcut_opaque_pixels=35 shortcut_owned_after_recycle=true shortcut_alpha_rgb565_rejected=true"
    }

    private fun sameBits(a: FloatArray, b: FloatArray) {
        check(a.size == b.size)
        for (i in a.indices) check(a[i].toRawBits() == b[i].toRawBits())
    }

    private fun rawLayout(): String {
        val count = 48*32
        val mat = Mat(48,32,CvType.CV_32FC3)
        val channels = mutableListOf<Mat>()
        try {
            val bits = intArrayOf(0, Int.MIN_VALUE, 1, 0x80000001.toInt(),
                0x7fc12345, 0x7f812345, 0x7f800000, 0xff800000.toInt(), 0x3f800000, 0xbf800000.toInt())
            val values = FloatArray(count*3) { Float.fromBits(bits[it % bits.size]) }
            check(mat.put(0,0,values) == values.size*Float.SIZE_BYTES)
            val interleaved = FloatArray(values.size)
            check(mat.get(0,0,interleaved) == interleaved.size*Float.SIZE_BYTES)
            Core.split(mat, channels)
            check(channels.size == 3)
            val reference = FloatArray(values.size)
            for (c in 0..2) {
                val buf = FloatArray(count)
                check(channels[c].get(0,0,buf) == count*Float.SIZE_BYTES)
                buf.copyInto(reference,c*count)
            }
            val packed = FloatArray(values.size)
            RecognitionChwPacking.deinterleave(interleaved,packed,count,0)
            sameBits(reference,packed)
        } finally { channels.forEach { it.release() };mat.release() }
        return "CHW_RAW_LAYOUT values=4608 split_direct_bits_equal=true"
    }

    private fun knownChwOracle(): String {
        val widths = listOf(32,64)
        val raw = widths.map { w ->
            IntArray(w*48) { i ->
                val x = i%w
                val y = i/w
                val r = if ((x+y)%2 == 0) 255 else 0
                val g = if (x%3 == 0) 255 else 0
                val b = if (y%3 == 0) 255 else 0
                (255 shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        val mats = mutableListOf<Mat>()
        try {
            for (k in widths.indices) {
                val bmp = Bitmap.createBitmap(raw[k],widths[k],48,Bitmap.Config.ARGB_8888)
                try { mats.add(BitmapUtils.bitmapToBGRMat(bmp)) } finally { bmp.recycle() }
            }
            val result = RecPreprocessor.preprocessBatch(mats)
            check(result.shape.contentEquals(longArrayOf(2,3,48,64)))
            check(RecognitionChwPacking.canUse(2,64))
            var pad = 0
            for (b in widths.indices) for (c in 0..2) for (y in 0 until 48) for (x in 0 until 64) {
                val expected = if(x>=widths[b]) {
                    pad++
                    0f
                } else {
                    val value = (raw[b][y*widths[b]+x] ushr (16-8*c)) and 255
                    check(value==0 || value==255)
                    if(value==255) 1f else -1f
                }
                val i = (b*3+c)*48*64+y*64+x
                check(result.tensorData[i].toRawBits()==expected.toRawBits())
            }
            check(result.tensorData.size==18432 && pad==4608)
        } finally { mats.forEach { it.release() } }
        return "CHW_KNOWN_LAYOUT values=18432 right_pad_zero_values=4608 rgb_endpoints_bits_equal=true"
    }

    private fun fullPreprocess(): String {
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
            sameBits(old.tensorData, actual.tensorData)
            if (RecognitionChwPacking.canUse(crops.size, actual.shape[3].toInt())) direct++ else fallback++
            count += actual.tensorData.size
        }
        for(case in cases) {
            val mats = mutableListOf<Mat>()
            try {
                for((w,h) in case) {
                    val m=Mat(h,w,CvType.CV_8UC3)
                    mats.add(m)
                    val b=ByteArray(h*w*3)
                    rng.nextBytes(b)
                    check(m.put(0,0,b)==b.size)
                }
                compare(mats)
            } finally { mats.forEach { it.release() } }
        }
        val root=Mat(48,104,CvType.CV_8UC3)
        try {
            val raw=ByteArray(48*104*3)
            rng.nextBytes(raw)
            check(root.put(0,0,raw)==raw.size)
            val roi=root.submat(0,48,3,100)
            val roi2=root.submat(0,48,3,67)
            try {
                check(!roi.isContinuous && !roi2.isContinuous)
                compare(listOf(roi,roi2))
            } finally { roi2.release();roi.release() }
        } finally { root.release() }
        val special=Mat(48,32,CvType.CV_32FC3)
        try {
            val f=FloatArray(48*32*3) {
                when(it%6) {
                    0 -> -0f
                    1 -> Float.fromBits(0x7fc12345)
                    2 -> Float.POSITIVE_INFINITY
                    3 -> Float.NEGATIVE_INFINITY
                    4 -> Float.fromBits(1)
                    else -> .9f
                }
            }
            check(special.put(0,0,f)==f.size*Float.SIZE_BYTES)
            compare(listOf(special))
        } finally { special.release() }
        check(direct==7 && fallback==5 && count==1120752L)
        return "CHW_FULL_PREPROCESS direct_cases=7 fallback_cases=5 values=1120752 shape_and_bits_equal=true"
    }

    fun run(): List<String> {
        fun verify(fixture: String, replay: () -> String): String = try {
            replay()
        } catch (error: Throwable) {
            throw SyntheticReplayFailure(fixture, error)
        }
        return listOf(verify("bitmap_conversions", ::verifyBitmapConversions),
            verify("raw_chw_layout", ::rawLayout), verify("known_chw_oracle", ::knownChwOracle),
            verify("full_preprocess", ::fullPreprocess))
    }
}
