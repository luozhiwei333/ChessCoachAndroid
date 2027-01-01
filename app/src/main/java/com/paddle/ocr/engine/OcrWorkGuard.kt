package com.paddle.ocr.engine

/** Cooperative only: never interrupts an in-progress native inference. */
internal class OcrWorkAborted(val reasonCode: String, val checkpoint: String) : RuntimeException(reasonCode)
internal class OcrWorkGuard(private val abortReason: () -> String?) {
    fun check(checkpoint: String) { abortReason()?.let { throw OcrWorkAborted(it, checkpoint) } }
}
