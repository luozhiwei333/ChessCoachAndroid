package com.chesscoach.ocrdiagnostic

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle

/** CI-only Android platform runner. No UI, no external app, no permissions. */
class ProbeInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val report = try {
            ProbeRunner.run(targetContext, "x86_64")
        } catch (error: Throwable) {
            "RESULT=FAIL stage=instrumentation error=${error.javaClass.simpleName}"
        }
        val lines = report.lines()
        val success = lines.count { it == "RESULT=PASS" } == 1 &&
            lines.none { it.startsWith("RESULT=FAIL") }
        val output = Bundle().apply {
            putString("probe_status", if (success) "PASS" else "FAIL")
            lines.forEachIndexed { index, line ->
                putString("probe_line_$index", line)
            }
        }
        finish(if (success) Activity.RESULT_OK else Activity.RESULT_CANCELED, output)
    }
}
