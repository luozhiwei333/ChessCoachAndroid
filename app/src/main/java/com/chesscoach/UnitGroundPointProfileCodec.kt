package com.chesscoach

import org.json.JSONObject

/** Strict schema boundary for a Keystore-authenticated health-bar ground-point profile. */
object UnitGroundPointProfileCodec {
    private const val SCHEMA_VERSION = 1

    fun encode(profile: UnitGroundPointProfile): String {
        require(profile.verifiedOnDevice) { "Only verified calibration profiles may be persisted" }
        require(profile.calibrationId.isNotBlank() && profile.gameBuild.isNotBlank())
        require(profile.frameAspectRatio.isFinite() && profile.frameAspectRatio > 1f)
        require(profile.boardOffsetY.isFinite() && profile.boardOffsetY in 0f..0.35f)
        require(profile.benchOffsetY.isFinite() && profile.benchOffsetY in 0f..0.20f)
        require(profile.toleranceX.isFinite() && profile.toleranceX in 0.001f..0.08f)
        require(profile.toleranceY.isFinite() && profile.toleranceY in 0.001f..0.08f)
        return JSONObject().apply {
            put("schemaVersion", SCHEMA_VERSION)
            put("calibrationId", profile.calibrationId)
            put("gameBuild", profile.gameBuild)
            put("frameAspectRatio", profile.frameAspectRatio.toDouble())
            put("boardOffsetY", profile.boardOffsetY.toDouble())
            put("benchOffsetY", profile.benchOffsetY.toDouble())
            put("toleranceX", profile.toleranceX.toDouble())
            put("toleranceY", profile.toleranceY.toDouble())
        }.toString()
    }

    /** Trust is restored only after the caller has successfully verified the Keystore MAC. */
    fun decodeAuthenticated(json: String): UnitGroundPointProfile? {
        return try {
            val value = JSONObject(json)
            if (value.getInt("schemaVersion") != SCHEMA_VERSION) return null
            val profile = UnitGroundPointProfile(
            calibrationId = value.getString("calibrationId"),
            gameBuild = value.getString("gameBuild"),
            frameAspectRatio = value.getDouble("frameAspectRatio").toFloat(),
            boardOffsetY = value.getDouble("boardOffsetY").toFloat(),
            benchOffsetY = value.getDouble("benchOffsetY").toFloat(),
            toleranceX = value.getDouble("toleranceX").toFloat(),
            toleranceY = value.getDouble("toleranceY").toFloat(),
            verifiedOnDevice = true
        )
            profile.takeIf {
                it.calibrationId.isNotBlank() && it.gameBuild.isNotBlank() &&
                    it.frameAspectRatio.isFinite() && it.frameAspectRatio > 1f &&
                    it.boardOffsetY.isFinite() && it.boardOffsetY in 0f..0.35f &&
                    it.benchOffsetY.isFinite() && it.benchOffsetY in 0f..0.20f &&
                    it.toleranceX.isFinite() && it.toleranceX in 0.001f..0.08f &&
                    it.toleranceY.isFinite() && it.toleranceY in 0.001f..0.08f
            }
        } catch (_: Exception) {
            null
        }
    }
}
