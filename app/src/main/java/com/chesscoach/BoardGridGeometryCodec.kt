package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.json.JSONArray
import org.json.JSONObject

/** Strict JSON boundary for static board-cell and bench-slot geometry. */
object BoardGridGeometryCodec {
    private const val SCHEMA_VERSION = 1

    fun decode(json: String, allowVerifiedProfile: Boolean = false): BoardGridGeometryCalibration? {
        return try {
            val root = JSONObject(json)
            if (root.getInt("schemaVersion") != SCHEMA_VERSION) return null
            val boardJson = root.getJSONArray("boardCellCenters")
            val benchJson = root.getJSONArray("benchSlotCenters")
            if (boardJson.length() != 28 || benchJson.length() != 9) return null
            val board = (0 until boardJson.length()).map { point(boardJson.getJSONObject(it)) }
            val bench = (0 until benchJson.length()).map { point(benchJson.getJSONObject(it)) }
            val requestedVerified = root.getBoolean("verifiedOnDevice")
            val calibration = BoardGridGeometryCalibration(
                calibrationId = root.getString("calibrationId"),
                gameBuild = root.getString("gameBuild"),
                frameAspectRatio = root.getDouble("frameAspectRatio").toFloat(),
                detectionToleranceX = root.getDouble("detectionToleranceX").toFloat(),
                detectionToleranceY = root.getDouble("detectionToleranceY").toFloat(),
                boardCellCenters = board,
                benchSlotCenters = bench,
                verifiedOnDevice = requestedVerified && allowVerifiedProfile
            )
            if (calibration.hasValidGeometry()) calibration else null
        } catch (_: Exception) {
            null
        }
    }

    fun encode(calibration: BoardGridGeometryCalibration): String {
        val board = JSONArray().apply {
            calibration.boardCellCenters.forEach { put(encodePoint(it)) }
        }
        val bench = JSONArray().apply {
            calibration.benchSlotCenters.forEach { put(encodePoint(it)) }
        }
        return JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("calibrationId", calibration.calibrationId)
            .put("gameBuild", calibration.gameBuild)
            .put("frameAspectRatio", calibration.frameAspectRatio.toDouble())
            .put("detectionToleranceX", calibration.detectionToleranceX.toDouble())
            .put("detectionToleranceY", calibration.detectionToleranceY.toDouble())
            .put("verifiedOnDevice", calibration.verifiedOnDevice)
            .put("boardCellCenters", board)
            .put("benchSlotCenters", bench)
            .toString()
    }

    private fun point(json: JSONObject): NormalizedPoint {
        val x = json.getDouble("x").toFloat()
        val y = json.getDouble("y").toFloat()
        require(x.isFinite() && y.isFinite() && x in 0f..1f && y in 0f..1f)
        return NormalizedPoint(x, y)
    }

    private fun encodePoint(point: NormalizedPoint) =
        JSONObject().put("x", point.x.toDouble()).put("y", point.y.toDouble())

    private fun BoardGridGeometryCalibration.hasValidGeometry(): Boolean {
        if (calibrationId.isBlank() || gameBuild.isBlank() ||
            !frameAspectRatio.isFinite() || frameAspectRatio <= 1f ||
            !detectionToleranceX.isFinite() || detectionToleranceX !in 0.001f..0.12f ||
            !detectionToleranceY.isFinite() || detectionToleranceY !in 0.001f..0.12f ||
            boardCellCenters.size != 28 || benchSlotCenters.size != 9
        ) return false
        val all = boardCellCenters + benchSlotCenters
        return all.all { it.x.isFinite() && it.y.isFinite() && it.x in 0f..1f && it.y in 0f..1f } &&
            all.distinct().size == 37
    }
}
