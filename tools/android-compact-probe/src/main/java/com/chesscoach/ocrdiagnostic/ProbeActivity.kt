package com.chesscoach.ocrdiagnostic

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.paddle.ocr.postprocess.runRealCompactOrtReplay
import com.paddle.ocr.postprocess.runSyntheticCompactOrtReplay
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manual, isolated diagnostic UI. Synthetic inputs only. No game, screen capture,
 * file picker, network, device/accounts IDs, gestures, or production integrations.
 */
class ProbeActivity : Activity() {
    companion object {
        // Prevent concurrent probe runs even across Activity recreation.
        private val running = AtomicBoolean(false)
        private val pinnedModels = mapOf(
            "models/inference.onnx" to "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634",
            "models/inference.yml" to "ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1",
            "models/explicit.onnx" to "35175e79de77849c096b1c8cfaffde04aab83c3d0d30548fbba8265899368410",
            "models/sum.onnx" to "19861a765c696e5600d77880d7a1ec339d2f7a53127f2c6c4169a7c00876f7a8",
            "models/alphabet.b64" to "f82a9e7f0e9d294123dcbf8bba5829c2c05642bb8d82fdc14b6d276cf5a4c80e",
        )
        private val entryPattern = Regex("([0-9a-f]{64})  ((models|fixtures)/[A-Za-z0-9_.-]+)")
    }

    private lateinit var reportView: TextView
    private lateinit var runButton: Button
    private lateinit var copyButton: Button
    private var resultText: String? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val dp = (16 * resources.displayMetrics.density).toInt()
            setPadding(dp, dp, dp, dp)
        }
        layout.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
            val dp = (16 * resources.displayMetrics.density).toInt()
            v.setPadding(dp + bars.left, dp + bars.top, dp + bars.right, dp + bars.bottom)
            insets
        }
        layout.addView(TextView(this).apply {
            text = "OCR 独立离线诊断\n仅测试合成数据，不读取游戏或屏幕，不需要任何权限。"
            textSize = 20f
        })
        runButton = Button(this).apply {
            text = "开始诊断"
            setOnClickListener { runProbe() }
        }
        layout.addView(runButton)
        copyButton = Button(this).apply {
            text = "复制匿名报告"
            isEnabled = false
            setOnClickListener {
                resultText?.let {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("OCR offline diagnostic", it))
                }
            }
        }
        layout.addView(copyButton)
        reportView = TextView(this).apply {
            text = "尚未运行。仅在设备上实际运行完成后才可认定通过。"
            setTextIsSelectable(true)
            textSize = 14f
        }
        layout.addView(ScrollView(this).apply { addView(reportView) },
            LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(layout)
    }

    private fun verifyAndCopyAssets(dir: File) {
        val entries = linkedMapOf<String, String>()
        assets.open("files.sha256").bufferedReader(Charsets.US_ASCII).useLines { lines ->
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
            assets.list(folder).orEmpty().map { "$folder/$it" }
        }.toSet())
        for ((name, expected) in entries) {
            val dest = File(dir, name)
            check(dest.parentFile?.mkdirs() == true || dest.parentFile?.isDirectory == true)
            val digest = MessageDigest.getInstance("SHA-256")
            assets.open(name).use { input ->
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
    private fun runProbe() {
        if (!running.compareAndSet(false, true)) {
            reportView.text = "已有离线诊断正在执行，请稍候。"
            return
        }
        runButton.isEnabled = false
        copyButton.isEnabled = false
        resultText = null
        reportView.text = "正在进行离线诊断，请保持此界面。"
        // Hold no Activity-global data except the anonymous result. Never log or
        // display exception messages, paths, raw recognizer outputs, identifiers.
        Thread({
            var stage = "environment"
            var temp: File? = null
            val header = "OCR_ANDROID_DIAGNOSTIC v1 ORT=1.21.1 sdk=${Build.VERSION.SDK_INT}"
            val summary = mutableListOf(header)
            val start = android.os.SystemClock.elapsedRealtime()
            try {
                check(Process.is64Bit() && Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a")
                val permissions = packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
                    .requestedPermissions.orEmpty()
                check(permissions.isEmpty())
                summary += "abi=arm64-v8a permissions=0"
                stage = "asset_integrity"
                val work = java.nio.file.Files.createTempDirectory(cacheDir.toPath(), "compact-probe-").toFile()
                temp = work
                var phaseStart = android.os.SystemClock.elapsedRealtime()
                verifyAndCopyAssets(work)
                summary += "assets_sha256=PASS count=32 verify_ms=${android.os.SystemClock.elapsedRealtime() - phaseStart}"
                stage = "synthetic_native_reader"
                phaseStart = android.os.SystemClock.elapsedRealtime()
                summary += runSyntheticCompactOrtReplay(File(work, "fixtures").toPath())
                summary += "synthetic_phase_ms=${android.os.SystemClock.elapsedRealtime() - phaseStart}"
                stage = "real_model_native_reader"
                phaseStart = android.os.SystemClock.elapsedRealtime()
                summary += runRealCompactOrtReplay(File(work, "models").toPath())
                summary += "real_model_phase_ms=${android.os.SystemClock.elapsedRealtime() - phaseStart}"
                summary += "RESULT=PASS"
            } catch (error: Throwable) {
                summary += "RESULT=FAIL stage=$stage error=${error.javaClass.simpleName}"
            } finally {
                if (!runCatching { temp?.deleteRecursively() != false }.getOrDefault(false)) {
                    summary += "temporary_cleanup=FAIL"
                }
                running.set(false)
            }
            summary += "elapsed_ms=${android.os.SystemClock.elapsedRealtime() - start} (whole diagnostic, not game OCR latency)"
            val report = summary.joinToString("\n")
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    resultText = report
                    reportView.text = report
                    runButton.isEnabled = true
                    copyButton.isEnabled = true
                }
            }
        }, "compact-ocr-offline-probe").start()
    }
}
