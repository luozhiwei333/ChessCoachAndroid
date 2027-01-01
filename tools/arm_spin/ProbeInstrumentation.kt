package com.chesscoach.armspin

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle

class ProbeInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); start() }
    override fun onStart() {
        val (rec, report) = diagnostics(targetContext, "x86_64", { true }, {})
        finish(if (" PASS " in report) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply { putString("spin", report); putString("rec", rec) })
    }
}
