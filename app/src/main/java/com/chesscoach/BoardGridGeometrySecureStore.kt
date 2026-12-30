package com.chesscoach

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** Authenticated device-local persistence for 28 board cells and 9 bench slots. */
object BoardGridGeometrySecureStore {
    private const val PREFS = "coach_settings"
    private const val PROFILE = "board_grid_geometry"
    private const val SIGNATURE = "board_grid_geometry_mac"
    private const val KEY_ALIAS = "com.chesscoach.board_grid_geometry.hmac.v1"

    private data class CacheKey(val width: Int, val height: Int, val gameBuild: String)
    @Volatile private var cacheInitialized = false
    @Volatile private var cachedKey: CacheKey? = null
    @Volatile private var cachedProfile: BoardGridGeometryCalibration? = null

    @Synchronized
    fun save(context: Context, profile: BoardGridGeometryCalibration, width: Int, height: Int, gameBuild: String): Boolean {
        if (!profile.verifiedOnDevice || !profile.isValidFor(width, height, gameBuild)) return false
        val json = try { BoardGridGeometryCodec.encode(profile) } catch (_: Exception) { return false }
        val key = getOrCreateKey() ?: return false
        val mac = DeviceProfileMac.sign(json, key) ?: return false
        val committed = try {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(PROFILE, json)
                .putString(SIGNATURE, Base64.encodeToString(mac, Base64.NO_WRAP))
                .commit()
        } catch (_: Exception) { false }
        if (committed) {
            cachedKey = CacheKey(width, height, gameBuild)
            cachedProfile = profile
            cacheInitialized = true
        }
        return committed
    }

    @Synchronized
    fun load(context: Context, width: Int, height: Int, gameBuild: String): BoardGridGeometryCalibration? {
        val requested = CacheKey(width, height, gameBuild)
        if (cacheInitialized && cachedKey == requested) return cachedProfile
        val prefs = try { context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
            catch (_: Exception) { return null }
        val json = prefs.getString(PROFILE, null)
        val encodedMac = prefs.getString(SIGNATURE, null)
        val verified = if (json != null && !encodedMac.isNullOrBlank()) {
            val key = getExistingKey()
            val signature = try { Base64.decode(encodedMac, Base64.NO_WRAP) }
                catch (_: IllegalArgumentException) { null }
            if (key != null && signature != null && DeviceProfileMac.verify(json, signature, key)) {
                BoardGridGeometryCodec.decode(json)?.copy(verifiedOnDevice = true)
                    ?.takeIf { it.isValidFor(width, height, gameBuild) }
            } else null
        } else null
        cachedKey = requested
        cachedProfile = verified
        cacheInitialized = true
        return verified
    }

    @Synchronized
    fun clear(context: Context): Boolean {
        val committed = try {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(PROFILE).remove(SIGNATURE).commit()
        } catch (_: Exception) { false }
        if (committed) {
            cachedKey = null
            cachedProfile = null
            cacheInitialized = true
        }
        return committed
    }

    private fun getExistingKey(): SecretKey? = try {
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            .getKey(KEY_ALIAS, null) as? SecretKey
    } catch (_: Exception) { null }

    private fun getOrCreateKey(): SecretKey? {
        getExistingKey()?.let { return it }
        return try {
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(
                    KEY_ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
                ).setDigests(KeyProperties.DIGEST_SHA256).build())
            }.generateKey()
        } catch (_: Exception) { null }
    }
}
