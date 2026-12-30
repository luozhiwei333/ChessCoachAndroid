package com.chesscoach

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.SecretKey

/** Shared constant-time HMAC-SHA256 helper for authenticated local calibration profiles. */
internal object DeviceProfileMac {
    fun sign(payload: String, key: SecretKey): ByteArray? = try {
        Mac.getInstance("HmacSHA256").run {
            init(key)
            doFinal(payload.toByteArray(Charsets.UTF_8))
        }
    } catch (_: Exception) { null }

    fun verify(payload: String, signature: ByteArray, key: SecretKey): Boolean {
        val expected = sign(payload, key) ?: return false
        return signature.size == expected.size && MessageDigest.isEqual(expected, signature)
    }
}
