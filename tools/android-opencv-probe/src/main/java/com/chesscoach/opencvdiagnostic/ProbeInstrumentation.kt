package com.chesscoach.opencvdiagnostic

import android.app.Activity
import android.app.Instrumentation
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import com.paddle.ocr.preprocess.AndroidOpenCvReplay
import com.paddle.ocr.preprocess.SyntheticReplayFailure
import org.opencv.core.Core

/** Headless CI-only platform instrumentation, no permission or game integration. */
class ProbeInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    @Suppress("DEPRECATION")
    override fun onStart() {
        val lines = mutableListOf<String>()
        var stage="environment"
        val success=try {
            check(Build.VERSION.SDK_INT==35 && Process.is64Bit() && Build.SUPPORTED_ABIS.firstOrNull()=="x86_64")
            check(targetContext.packageName=="com.chesscoach.opencvdiagnostic.art")
            val permissions=targetContext.packageManager.getPackageInfo(targetContext.packageName,PackageManager.GET_PERMISSIONS)
                .requestedPermissions.orEmpty()
            check(permissions.isEmpty())
            stage="opencv_native_load"
            System.loadLibrary("opencv_java4")
            check(Core.VERSION=="4.5.3")
            lines += "OPENCV_ANDROID_ART_DIAGNOSTIC v1 OpenCV=4.5.3 sdk=35"
            lines += "abi=x86_64 permissions=0"
            stage="synthetic_bitmap_chw"
            lines += AndroidOpenCvReplay.run()
            lines += "RESULT=PASS"
            true
        } catch(error:Throwable) {
            val fixture = (error as? SyntheticReplayFailure)?.fixture ?: stage
            val kind = (error as? SyntheticReplayFailure)?.cause?.javaClass?.simpleName ?: error.javaClass.simpleName
            lines += "RESULT=FAIL stage=$fixture error=$kind"
            false
        }
        val output=Bundle().apply {
            putString("probe_status",if(success) "PASS" else "FAIL")
            lines.forEachIndexed { index,line -> putString("probe_line_$index",line) }
        }
        finish(if(success) Activity.RESULT_OK else Activity.RESULT_CANCELED,output)
    }
}
