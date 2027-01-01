package com.chesscoach.ocrdiagnostic

import android.app.Activity
import android.app.Instrumentation
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import com.paddle.ocr.engine.ReplayCompactOrtBenchmark
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

/** Headless standalone measurement only, isolated from both parity APKs and production. */
class BenchmarkInstrumentation : Instrumentation() {
    private val pinned = mapOf(
        "inference.onnx" to "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634",
        "inference.yml" to "ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1",
        "explicit.onnx" to "35175e79de77849c096b1c8cfaffde04aab83c3d0d30548fbba8265899368410",
        "sum.onnx" to "19861a765c696e5600d77880d7a1ec339d2f7a53127f2c6c4169a7c00876f7a8",
        "alphabet.b64" to "f82a9e7f0e9d294123dcbf8bba5829c2c05642bb8d82fdc14b6d276cf5a4c80e",
    )
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }
    @Suppress("DEPRECATION")
    override fun onStart() {
        var work: File? = null
        var stage = "environment"
        var report: List<String> = emptyList()
        var success = false
        try {
            val context = targetContext
            check(context.packageName == "com.chesscoach.ocrdiagnostic.benchmark")
            check(Build.VERSION.SDK_INT == 35 && Process.is64Bit() && Build.SUPPORTED_ABIS.firstOrNull() == "x86_64")
            check(context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions.orEmpty().isEmpty())
            stage = "asset_integrity"
            val temp = Files.createTempDirectory(context.cacheDir.toPath(), "compact-benchmark-").toFile()
            work = temp
            check(context.assets.list("models").orEmpty().toSet() == pinned.keys)
            for ((name, expected) in pinned) {
                val digest = MessageDigest.getInstance("SHA-256")
                context.assets.open("models/$name").use { input ->
                    File(temp, name).outputStream().use { output ->
                        val chunk = ByteArray(65536)
                        while (true) {
                            val n = input.read(chunk)
                            if (n == -1) break
                            check(n > 0)
                            digest.update(chunk, 0, n)
                            output.write(chunk, 0, n)
                        }
                    }
                }
                check(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == expected)
            }
            stage = "benchmark"
            // No partial timing report can escape if any parity check failed.
            report = listOf("ART_CTC_BENCHMARK sdk=35 abi=x86_64 permissions=0 assets_sha256=PASS count=5 ORT=1.21.1") +
                ReplayCompactOrtBenchmark.run(temp.toPath()).lines()
            success = true
        } catch (error: Throwable) {
            report = listOf("ART_CTC_BENCHMARK_FAILURE stage=$stage error=${error.javaClass.simpleName}")
        } finally {
            if (!runCatching { work?.deleteRecursively() != false }.getOrDefault(false)) {
                success = false
                report = listOf("ART_CTC_BENCHMARK_FAILURE stage=temporary_cleanup")
            }
        }
        val output = Bundle().apply {
            putString("benchmark_status", if (success) "PASS" else "FAIL")
            report.forEachIndexed { index, line -> putString("benchmark_line_$index", line) }
        }
        finish(if (success) Activity.RESULT_OK else Activity.RESULT_CANCELED, output)
    }
}
