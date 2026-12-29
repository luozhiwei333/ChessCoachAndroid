package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** Builds a shop calibration only from five user-marked name-label centers on a captured frame. */
object ShopRegionCalibrationFactory {
    fun fromTapPoints(
        points: List<NormalizedPoint>,
        gameBuild: String,
        frameWidth: Int,
        frameHeight: Int,
        calibrationId: String
    ): ShopRegionCalibration? {
        if (points.size != 5 || gameBuild.isBlank() || calibrationId.isBlank() ||
            frameWidth <= frameHeight || frameWidth <= 0 || frameHeight <= 0
        ) return null
        val ordered = points.sortedBy { it.x }
        if (ordered.any { !it.x.isFinite() || !it.y.isFinite() }) return null
        val gaps = ordered.zipWithNext { a, b -> b.x - a.x }
        if (gaps.any { it < 0.055f } || gaps.maxOrNull()!! / gaps.minOrNull()!! > 1.8f) return null
        val yValues = ordered.map { it.y }
        if (yValues.maxOrNull()!! - yValues.minOrNull()!! > 0.035f) return null
        val centerY = yValues.average().toFloat()
        val halfWidth = (gaps.minOrNull()!! * 0.42f).coerceAtMost(0.12f)
        val halfHeight = 0.045f
        val roiTop = (centerY - 0.055f).coerceAtLeast(0f)
        val roiBottom = (centerY + 0.055f).coerceAtMost(1f)
        if (centerY - halfHeight < roiTop || centerY + halfHeight > roiBottom) return null
        val calibration = ShopRegionCalibration(
            calibrationId = calibrationId,
            gameBuild = gameBuild,
            screenAspectRatio = frameWidth.toFloat() / frameHeight,
            roiLeft = (ordered.first().x - halfWidth).coerceAtLeast(0f),
            roiTop = roiTop,
            roiRight = (ordered.last().x + halfWidth).coerceAtMost(1f),
            roiBottom = roiBottom,
            slotCentersX = ordered.map { it.x },
            slotCenterY = centerY,
            slotHalfWidth = halfWidth,
            slotHalfHeight = halfHeight,
            verifiedOnDevice = true
        )
        return calibration.takeIf { isGeometricallyValid(it) }
    }

    internal fun isGeometricallyValid(value: ShopRegionCalibration): Boolean {
        if (value.calibrationId.isBlank() || value.gameBuild.isBlank() ||
            !value.screenAspectRatio.isFinite() || value.screenAspectRatio <= 1f ||
            listOf(value.roiLeft, value.roiTop, value.roiRight, value.roiBottom,
                value.slotCenterY, value.slotHalfWidth, value.slotHalfHeight).any { !it.isFinite() } ||
            value.roiLeft !in 0f..1f || value.roiTop !in 0f..1f ||
            value.roiRight !in 0f..1f || value.roiBottom !in 0f..1f ||
            value.roiLeft >= value.roiRight || value.roiTop >= value.roiBottom ||
            value.slotCentersX.size != 5 ||
            value.slotCentersX.any { !it.isFinite() || it !in value.roiLeft..value.roiRight } ||
            value.slotCentersX != value.slotCentersX.sorted() ||
            value.slotCentersX.zipWithNext().any { (a, b) -> b - a < 2f * value.slotHalfWidth } ||
            value.slotCenterY - value.slotHalfHeight < value.roiTop ||
            value.slotCenterY + value.slotHalfHeight > value.roiBottom ||
            value.slotHalfWidth !in 0.001f..0.2f ||
            value.slotHalfHeight !in 0.001f..0.2f
        ) return false
        return true
    }
}

/** Strict JSON codec for the device-local, explicitly user-confirmed shop calibration. */
object ShopRegionCalibrationCodec {
    private const val SCHEMA_VERSION = 1

    fun encode(value: ShopRegionCalibration): String {
        require(ShopRegionCalibrationFactory.isGeometricallyValid(value))
        return JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("calibrationId", value.calibrationId)
            .put("gameBuild", value.gameBuild)
            .put("screenAspectRatio", value.screenAspectRatio.toDouble())
            .put("roiLeft", value.roiLeft.toDouble())
            .put("roiTop", value.roiTop.toDouble())
            .put("roiRight", value.roiRight.toDouble())
            .put("roiBottom", value.roiBottom.toDouble())
            .put("slotCentersX", JSONArray(value.slotCentersX.map { it.toDouble() }))
            .put("slotCenterY", value.slotCenterY.toDouble())
            .put("slotHalfWidth", value.slotHalfWidth.toDouble())
            .put("slotHalfHeight", value.slotHalfHeight.toDouble())
            .put("verifiedOnDevice", value.verifiedOnDevice)
            .toString()
    }

    fun decode(json: String, allowVerifiedProfile: Boolean = false): ShopRegionCalibration? {
        return try {
            val root = JSONObject(json)
            if (root.getInt("schemaVersion") != SCHEMA_VERSION) {
                null
            } else {
                val centers = root.getJSONArray("slotCentersX")
                if (centers.length() != 5) {
                    null
                } else {
                    val value = ShopRegionCalibration(
                        calibrationId = root.getString("calibrationId"),
                        gameBuild = root.getString("gameBuild"),
                        screenAspectRatio = root.getDouble("screenAspectRatio").toFloat(),
                        roiLeft = root.getDouble("roiLeft").toFloat(),
                        roiTop = root.getDouble("roiTop").toFloat(),
                        roiRight = root.getDouble("roiRight").toFloat(),
                        roiBottom = root.getDouble("roiBottom").toFloat(),
                        slotCentersX = (0 until centers.length()).map { centers.getDouble(it).toFloat() },
                        slotCenterY = root.getDouble("slotCenterY").toFloat(),
                        slotHalfWidth = root.getDouble("slotHalfWidth").toFloat(),
                        slotHalfHeight = root.getDouble("slotHalfHeight").toFloat(),
                        verifiedOnDevice = root.getBoolean("verifiedOnDevice") && allowVerifiedProfile
                    )
                    value.takeIf { ShopRegionCalibrationFactory.isGeometricallyValid(it) }
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}
