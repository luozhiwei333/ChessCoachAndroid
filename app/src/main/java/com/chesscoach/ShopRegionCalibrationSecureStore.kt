package com.chesscoach

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

/** Device-local authenticated persistence for user-confirmed shop geometry. */
object ShopRegionCalibrationSecureStore {
    private const val PREFS = "coach_settings"
    private const val PROFILE = "shop_region_calibration"
    private const val SIGNATURE = "shop_region_calibration_mac"
    private const val KEY_ALIAS = "com.chesscoach.shop_region_calibration.hmac.v1"
    @Volatile private var cacheInitialized = false
    @Volatile private var cached: ShopRegionCalibration? = null

    @Synchronized fun save(context: Context, profile: ShopRegionCalibration): Boolean {
        if (!profile.verifiedOnDevice || !ShopRegionCalibrationFactory.isGeometricallyValid(profile)) return false
        val json = try { ShopRegionCalibrationCodec.encode(profile) } catch (_: Exception) { return false }
        val key = getOrCreateKey() ?: return false
        val mac = ShopRegionCalibrationMac.sign(json, key) ?: return false
        val ok = try {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(PROFILE, json).putString(SIGNATURE, Base64.encodeToString(mac, Base64.NO_WRAP)).commit()
        } catch (_: Exception) { false }
        if (ok) { cached = profile; cacheInitialized = true }
        return ok
    }

    @Synchronized fun load(context: Context): ShopRegionCalibration? {
        if (cacheInitialized) return cached
        val prefs = try { context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
            catch (_: Exception) { return null }
        val json = prefs.getString(PROFILE, null)
        val encoded = prefs.getString(SIGNATURE, null)
        val result = if (json != null && !encoded.isNullOrBlank()) {
            val key = existingKey()
            val signature = try { Base64.decode(encoded, Base64.NO_WRAP) } catch (_: IllegalArgumentException) { null }
            if (key != null && signature != null && ShopRegionCalibrationMac.verify(json, signature, key))
                ShopRegionCalibrationCodec.decodeAuthenticated(json)?.takeIf { it.verifiedOnDevice }
            else null
        } else null
        cached = result; cacheInitialized = true
        return result
    }

    @Synchronized fun clear(context: Context): Boolean {
        val ok = try {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(PROFILE).remove(SIGNATURE).commit()
        } catch (_: Exception) { false }
        if (ok) { cached = null; cacheInitialized = true }
        return ok
    }

    private fun existingKey(): SecretKey? = try {
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(KEY_ALIAS, null) as? SecretKey
    } catch (_: Exception) { null }

    private fun getOrCreateKey(): SecretKey? {
        existingKey()?.let { return it }
        return try {
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(KEY_ALIAS,
                    KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setDigests(KeyProperties.DIGEST_SHA256).build())
            }.generateKey()
        } catch (_: Exception) { null }
    }
}

/** Pure HMAC helper for tamper tests without Android Keystore. */
internal object ShopRegionCalibrationMac {
    fun sign(payload: String, key: SecretKey): ByteArray? = try {
        Mac.getInstance("HmacSHA256").run { init(key); doFinal(payload.toByteArray(Charsets.UTF_8)) }
    } catch (_: Exception) { null }

    fun verify(payload: String, signature: ByteArray, key: SecretKey): Boolean {
        val expected = sign(payload, key) ?: return false
        return signature.size == expected.size && MessageDigest.isEqual(expected, signature)
    }
}
