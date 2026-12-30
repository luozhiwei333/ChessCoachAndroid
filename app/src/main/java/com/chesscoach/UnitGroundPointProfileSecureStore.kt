package com.chesscoach

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlin.math.abs

/** Keystore-HMAC authenticated, device-local persistence for unit ground-point calibration. */
object UnitGroundPointProfileSecureStore {
    private const val PREFS = "coach_settings"
    private const val PROFILE = "unit_ground_point_profile"
    private const val SIGNATURE = "unit_ground_point_profile_mac"
    private const val KEY_ALIAS = "com.chesscoach.unit_ground_point_profile.hmac.v1"

    private data class CacheKey(
        val width: Int,
        val height: Int,
        val gameBuild: String,
        val geometryCalibrationId: String
    )

    @Volatile private var cacheInitialized = false
    @Volatile private var cachedKey: CacheKey? = null
    @Volatile private var cachedProfile: UnitGroundPointProfile? = null

    @Synchronized
    fun save(
        context: Context,
        profile: UnitGroundPointProfile,
        width: Int,
        height: Int,
        gameBuild: String,
        geometry: BoardGridGeometryCalibration
    ): Boolean {
        if (!profile.verifiedOnDevice ||
            !profile.isValidFor(width, height, gameBuild) ||
            !geometry.isValidFor(width, height, gameBuild) ||
            profile.calibrationId != geometry.calibrationId ||
            abs(profile.frameAspectRatio - width.toFloat() / height) > 0.025f
        ) return false
        val json = try { UnitGroundPointProfileCodec.encode(profile) }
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
            cachedKey = CacheKey(width, height, gameBuild, geometry.calibrationId)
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
        geometry: BoardGridGeometryCalibration
    ): UnitGroundPointProfile? {
        if (!geometry.isValidFor(width, height, gameBuild)) return null
        val requested = CacheKey(width, height, gameBuild, geometry.calibrationId)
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
                UnitGroundPointProfileCodec.decodeAuthenticated(json)?.takeIf {
                    it.calibrationId == geometry.calibrationId &&
                        it.gameBuild == gameBuild &&
                        abs(it.frameAspectRatio - width.toFloat() / height) <= 0.025f &&
                        it.isValidFor(width, height, gameBuild)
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
