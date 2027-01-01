package com.chesscoach.ocrdiagnostic

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import com.paddle.ocr.postprocess.runRealCompactOrtReplay
import com.paddle.ocr.postprocess.runSyntheticCompactOrtReplay
import java.io.File
import java.security.MessageDigest

/** Shared isolated offline diagnostic for manual ARM64 UI and x86_64 ART CI.
 * Report is anonymous counters only. No game, screen, network, account, permission requests.
 */
internal object ProbeRunner {
    private val pinnedModels = mapOf(
        "models/inference.onnx" to "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634",
        "models/inference.yml" to "ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1",
        "models/explicit.onnx" to "35175e79de77849c096b1c8cfaffde04aab83c3d0d30548fbba8265899368410",
        "models/sum.onnx" to "19861a765c696e5600d77880d7a1ec339d2f7a53127f2c6c4169a7c00876f7a8",
        "models/alphabet.b64" to "f82a9e7f0e9d294123dcbf8bba5829c2c05642bb8d82fdc14b6d276cf5a4c80e",
    )
    private val entryPattern = Regex("([0-9a-f]{64})  ((models|fixtures)/[A-Za-z0-9_.-]+)")
    private fun verifyAndCopyAssets(context: Context, dir: File) {
        val entries = linkedMapOf<String, String>()
        context.assets.open("files.sha256").bufferedReader(Charsets.US_ASCII).useLines { lines ->
            lines.forEach { line ->
                val m = requireNotNull(entryPattern.matchEntire(line))
                val sha = m.groupValues[1]
                val name = m.groupValues[2]
                require(name.substringAfter('/') !in setOf(".", ".."))
                require(entries.put(name, sha) == null)
            }
        }
        check(entries.filterKeys { it.startsWith("models/") } == pinnedModels)
        check(entries.keys.count { it.startsWith("fixtures/") } == 27)
        check(entries.keys == setOf("models", "fixtures").flatMap { folder ->
            context.assets.list(folder).orEmpty().map { "$folder/$it" }
        }.toSet())
        for ((name, expected) in entries) {
            val dest = File(dir, name)
            check(dest.parentFile?.mkdirs() == true || dest.parentFile?.isDirectory == true)
            val digest = MessageDigest.getInstance("SHA-256")
            context.assets.open(name).use { input ->
                dest.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        val count = input.read(buffer)
                        if (count == -1) break
                        check(count > 0)
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
            check(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == expected)
        }
    }


    @Suppress("DEPRECATION")
    fun run(context: Context, expectedAbi: String): String {
        var stage = "environment"
        var temp: File? = null
        val summary = mutableListOf("OCR_ANDROID_DIAGNOSTIC v1 ORT=1.21.1 sdk=${Build.VERSION.SDK_INT}")
        val start = android.os.SystemClock.elapsedRealtime()
        var succeeded = false
        try {
            check(expectedAbi in setOf("arm64-v8a", "x86_64"))
            check(Process.is64Bit() && Build.SUPPORTED_ABIS.firstOrNull() == expectedAbi)
            val permissions = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions.orEmpty()
            check(permissions.isEmpty())
            summary += "abi=$expectedAbi permissions=0"
            stage = "asset_integrity"
            val work = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "compact-probe-").toFile()
            temp = work
            var phaseStart = android.os.SystemClock.elapsedRealtime()
            verifyAndCopyAssets(context, work)
            summary += "assets_sha256=PASS count=32 verify_ms=${android.os.SystemClock.elapsedRealtime() - phaseStart}"
            stage = "synthetic_native_reader"
            phaseStart = android.os.SystemClock.elapsedRealtime()
            summary += runSyntheticCompactOrtReplay(File(work, "fixtures").toPath())
            summary += "synthetic_phase_ms=${android.os.SystemClock.elapsedRealtime() - phaseStart}"
            stage = "real_model_native_reader"
            phaseStart = android.os.SystemClock.elapsedRealtime()
            summary += runRealCompactOrtReplay(File(work, "models").toPath())
            summary += "real_model_phase_ms=${android.os.SystemClock.elapsedRealtime() - phaseStart}"
            succeeded = true
        } catch (error: Throwable) {
            summary += "RESULT=FAIL stage=$stage error=${error.javaClass.simpleName}"
        } finally {
            if (!runCatching { temp?.deleteRecursively() != false }.getOrDefault(false)) {
                succeeded = false
                summary += "RESULT=FAIL stage=temporary_cleanup"
            }
        }
        if (succeeded) summary += "RESULT=PASS"
        summary += "elapsed_ms=${android.os.SystemClock.elapsedRealtime() - start} (whole diagnostic, not game OCR latency)"
        return summary.joinToString("\n")
    }
}
