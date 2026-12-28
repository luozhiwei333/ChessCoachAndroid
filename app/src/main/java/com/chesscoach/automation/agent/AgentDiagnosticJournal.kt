package com.chesscoach.automation.agent

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets

/**
 * Bounded, local-only JSONL journal for allowlisted agent diagnostics.
 * It never records screenshots, OCR text, account identifiers, or model prose.
 * Export is explicit and performed by the caller.
 */
class AgentDiagnosticJournal(
    private val directory: File,
    private val maxBytesPerFile: Long = DEFAULT_MAX_BYTES,
    private val backupCount: Int = DEFAULT_BACKUP_COUNT
) {
    private val file = File(directory, FILE_NAME)

    init {
        require(maxBytesPerFile >= MIN_MAX_BYTES)
        require(backupCount in 0..MAX_BACKUP_COUNT)
    }

    @Synchronized
    fun record(event: AgentDiagnosticEvent) {
        val bytes = (event.toJsonLine() + "\n").toByteArray(StandardCharsets.UTF_8)
        require(bytes.size.toLong() <= maxBytesPerFile) { "Diagnostic event exceeds journal size limit" }
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Unable to create diagnostic directory")
        }
        if (file.exists() && file.length() + bytes.size > maxBytesPerFile) rotate()
        FileOutputStream(file, true).use { output ->
            output.write(bytes)
        }
    }

    @Synchronized
    fun hasEvents(): Boolean =
        file.exists() && file.length() > 0L ||
            (1..backupCount).any { backup(it).exists() && backup(it).length() > 0L }

    /** Returns the newest whole events that fit, preserving valid JSONL line boundaries. */
    @Synchronized
    fun exportJsonLines(maxChars: Int = DEFAULT_EXPORT_MAX_CHARS): String {
        require(maxChars >= MIN_EXPORT_CHARS)
        val header = "{\"schemaVersion\":1,\"kind\":\"header\"}\n"
        val ordered = (backupCount downTo 1).map { backup(it) }.filter { it.exists() } +
            listOf(file).filter { it.exists() }
        val allLines = ordered.flatMap { source ->
            source.readLines(StandardCharsets.UTF_8).filter { it.isNotBlank() }
        }
        val retained = ArrayDeque<String>()
        var usedChars = header.length
        for (line in allLines.asReversed()) {
            val lineChars = line.length + 1
            if (usedChars + lineChars > maxChars) break
            retained.addFirst(line)
            usedChars += lineChars
        }
        return buildString(usedChars) {
            append(header)
            retained.forEach { append(it).append('\n') }
        }
    }

    @Synchronized
    fun clear() {
        file.delete()
        (1..backupCount).forEach { backup(it).delete() }
    }

    private fun rotate() {
        if (backupCount == 0) {
            file.delete()
            return
        }
        for (index in backupCount downTo 1) {
            val source = if (index == 1) file else backup(index - 1)
            val target = backup(index)
            if (target.exists() && !target.delete()) {
                throw IOException("Unable to remove old diagnostic backup")
            }
            if (source.exists() && !source.renameTo(target)) {
                throw IOException("Unable to rotate diagnostic journal")
            }
        }
    }

    private fun backup(index: Int) = File(directory, "$FILE_NAME.$index")

    companion object {
        const val FILE_NAME = "agent-diagnostics.jsonl"
        const val DEFAULT_MAX_BYTES = 256L * 1024L
        const val DEFAULT_BACKUP_COUNT = 2
        const val DEFAULT_EXPORT_MAX_CHARS = 24_000
        const val MIN_EXPORT_CHARS = 64
        const val MAX_BACKUP_COUNT = 5
        const val MIN_MAX_BYTES = 128L
    }
}
