package com.chesscoach

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlin.math.abs

/** Keystore-authenticated device-local persistence for the 37-cell empty appearance profile. */
object BoardCellEmptyAppearanceSecureStore {
    private const val PREFS = "coach_settings"
    private const val PROFILE = "board_cell_empty_appearance"
    private const val SIGNATURE = "board_cell_empty_appearance_mac"
    private const val KEY_ALIAS = "com.chesscoach.board_cell_empty_appearance.hmac.v1"

    private data class CacheKey(
        val width: Int, val height: Int, val gameBuild: String, val calibrationId: String
    )
    @Volatile private var cacheInitialized = false
    @Volatile private var cachedKey: CacheKey? = null
    @Volatile private var cachedProfile: BoardCellEmptyAppearanceProfile? = null

    @Synchronized
    fun save(
        context: Context,
        profile: BoardCellEmptyAppearanceProfile,
        width: Int,
        height: Int,
        gameBuild: String,
        calibration: BoardGridGeometryCalibration
    ): Boolean {
        if (!profile.isValid() || !calibration.isValidFor(width, height, gameBuild) ||
            profile.calibrationId != calibration.calibrationId ||
            profile.gameBuild != gameBuild ||
            abs(width.toFloat() / height - profile.frameAspectRatio) > 0.025f
        ) return false
        val json = try { BoardCellEmptyAppearanceProfileCodec.encode(profile) }
            catch (_: Exception) { return false }
        val key = getOrCreateKey() ?: return false
        val mac = DeviceProfileMac.sign(json, key) ?: return false
        val committed = try {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(PROFILE, json)
                .putString(SIGNATURE, Base64.encodeToString(mac, Base64.NO_WRAP))
                .commit()
        } catch (_: Exception) { false }
        if (committed) {
            cachedKey = CacheKey(width, height, gameBuild, calibration.calibrationId)
            cachedProfile = profile
            cacheInitialized = true
        }
        return committed
    }

    @Synchronized
    fun load(
        context: Context,
        width: Int,
        height: Int,
        gameBuild: String,
        calibration: BoardGridGeometryCalibration
    ): BoardCellEmptyAppearanceProfile? {
        if (!calibration.isValidFor(width, height, gameBuild)) return null
        val requested = CacheKey(width, height, gameBuild, calibration.calibrationId)
        if (cacheInitialized && cachedKey == requested) return cachedProfile
        val prefs = try {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        } catch (_: Exception) { return null }
        val json = prefs.getString(PROFILE, null)
        val encodedMac = prefs.getString(SIGNATURE, null)
        val restored = if (json != null && !encodedMac.isNullOrBlank()) {
            val key = getExistingKey()
            val signature = try { Base64.decode(encodedMac, Base64.NO_WRAP) }
                catch (_: IllegalArgumentException) { null }
            if (key != null && signature != null && DeviceProfileMac.verify(json, signature, key)) {
                BoardCellEmptyAppearanceProfileCodec.decodeAuthenticated(json)?.takeIf {
                    it.calibrationId == calibration.calibrationId &&
                        it.gameBuild == gameBuild &&
                        abs(it.frameAspectRatio - width.toFloat() / height) <= 0.025f &&
                        it.isValid()
                }
            } else null
        } else null
        cachedKey = requested
        cachedProfile = restored
        cacheInitialized = true
        return restored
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
