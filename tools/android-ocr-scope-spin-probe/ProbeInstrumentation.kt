package com.chesscoach.fullocrdiagnostic

import android.app.Activity
import android.app.Instrumentation
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import com.paddle.ocr.engine.FullOcrArtReplay

/** CI-only platform instrumentation. No game, UI, network permissions or result publication. */
class ProbeInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    @Suppress("DEPRECATION")
    override fun onStart() {
        val summary=mutableListOf<String>()
        var stage="environment"
        val success=try {
            check(Build.VERSION.SDK_INT==35 && Process.is64Bit() && Build.SUPPORTED_ABIS.firstOrNull()=="x86_64")
            check(targetContext.packageName=="com.chesscoach.fullocrdiagnostic.art")
            val grants=targetContext.packageManager.getPackageInfo(targetContext.packageName,PackageManager.GET_PERMISSIONS)
                .requestedPermissions.orEmpty()
            check(grants.isEmpty())
            summary += "FULL_OCR_SCOPE_SPIN_ART v1 OpenCV=4.5.3 ORT=1.21.1 sdk=35 abi=x86_64 permissions=0"
            stage="offline_full_replay"
            val replay=FullOcrArtReplay.run(targetContext)
            summary += replay.lines
            summary += if(replay.passed) "RESULT=PASS" else "RESULT=FAIL stage=profile_bit_parity"
            replay.passed
        } catch(error:Throwable) {
            summary += "RESULT=FAIL stage=$stage error=${error.javaClass.simpleName}"
            false
        }
        val result=Bundle().apply {
            putString("probe_status",if(success) "PASS" else "FAIL")
            summary.forEachIndexed { index,line -> putString("probe_line_$index",line) }
        }
        finish(if(success) Activity.RESULT_OK else Activity.RESULT_CANCELED,result)
    }
}
