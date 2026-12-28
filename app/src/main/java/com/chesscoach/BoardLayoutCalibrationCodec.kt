package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.json.JSONArray
import org.json.JSONObject

/**
 * Strict JSON boundary for device-measured JCC CN board layouts.
 *
 * A profile's verified flag is not trusted by default. Callers must explicitly
 * opt in after a user has completed the on-device calibration/confirmation flow.
 */
object BoardLayoutCalibrationCodec {
    private const val SCHEMA_VERSION = 1

    fun decode(json: String, allowVerifiedProfile: Boolean = false): BoardLayoutCalibration? {
        return try {
            val root = JSONObject(json)
            if (root.getInt("schemaVersion") != SCHEMA_VERSION) return null
            val calibrationId = root.getString("calibrationId")
            val gameBuild = root.getString("gameBuild")
            val ratio = root.getDouble("frameAspectRatio").toFloat()
            val toleranceX = root.getDouble("detectionToleranceX").toFloat()
            val toleranceY = root.getDouble("detectionToleranceY").toFloat()
            val requestedVerified = root.getBoolean("verifiedOnDevice")
            val boardJson = root.getJSONArray("boardAnchors")
            val benchJson = root.getJSONArray("benchAnchors")
            if (boardJson.length() !in 1..28 || benchJson.length() > 9) return null

            val board = (0 until boardJson.length()).map { index ->
                val item = boardJson.getJSONObject(index)
                BoardLayoutCalibration.BoardAnchor(
                    point(item.getJSONObject("detectionCenter")),
                    point(item.getJSONObject("boardPosition"))
                )
            }
            val bench = (0 until benchJson.length()).map { index ->
                val item = benchJson.getJSONObject(index)
                BoardLayoutCalibration.BenchAnchor(
                    point(item.getJSONObject("detectionCenter")),
                    item.getInt("benchIndex")
                )
            }
            val calibration = BoardLayoutCalibration(
                calibrationId = calibrationId,
                gameBuild = gameBuild,
                frameAspectRatio = ratio,
                detectionToleranceX = toleranceX,
                detectionToleranceY = toleranceY,
                boardAnchors = board,
                benchAnchors = bench,
                verifiedOnDevice = requestedVerified && allowVerifiedProfile
            )
            if (!calibration.hasValidGeometry()) null else calibration
        } catch (_: Exception) {
            null
        }
    }

    fun encode(calibration: BoardLayoutCalibration): String {
        val root = JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("calibrationId", calibration.calibrationId)
            .put("gameBuild", calibration.gameBuild)
            .put("frameAspectRatio", calibration.frameAspectRatio.toDouble())
            .put("detectionToleranceX", calibration.detectionToleranceX.toDouble())
            .put("detectionToleranceY", calibration.detectionToleranceY.toDouble())
            .put("verifiedOnDevice", calibration.verifiedOnDevice)
        val board = JSONArray()
        calibration.boardAnchors.forEach { anchor ->
            board.put(JSONObject()
                .put("detectionCenter", encodePoint(anchor.detectionCenter))
                .put("boardPosition", encodePoint(anchor.boardPosition)))
        }
        val bench = JSONArray()
        calibration.benchAnchors.forEach { anchor ->
            bench.put(JSONObject()
                .put("detectionCenter", encodePoint(anchor.detectionCenter))
                .put("benchIndex", anchor.benchIndex))
        }
        root.put("boardAnchors", board).put("benchAnchors", bench)
        return root.toString()
    }

    private fun point(json: JSONObject): NormalizedPoint {
        val x = json.getDouble("x").toFloat()
        val y = json.getDouble("y").toFloat()
        require(x.isFinite() && y.isFinite() && x in 0f..1f && y in 0f..1f)
        return NormalizedPoint(x, y)
    }

    private fun encodePoint(point: NormalizedPoint): JSONObject =
        JSONObject().put("x", point.x.toDouble()).put("y", point.y.toDouble())

    private fun BoardLayoutCalibration.hasValidGeometry(): Boolean {
        if (calibrationId.isBlank() || gameBuild.isBlank() ||
            !frameAspectRatio.isFinite() || frameAspectRatio <= 1f ||
            !detectionToleranceX.isFinite() || detectionToleranceX !in 0.001f..0.12f ||
            !detectionToleranceY.isFinite() || detectionToleranceY !in 0.001f..0.12f ||
            boardAnchors.isEmpty() || boardAnchors.size > 28 || benchAnchors.size > 9
        ) return false
        val detection = boardAnchors.map { it.detectionCenter } + benchAnchors.map { it.detectionCenter }
        val targets = boardAnchors.map { it.boardPosition }
        fun valid(p: NormalizedPoint) = p.x.isFinite() && p.y.isFinite() && p.x in 0f..1f && p.y in 0f..1f
        return detection.all(::valid) && targets.all(::valid) &&
            detection.distinct().size == detection.size &&
            targets.distinct().size == targets.size &&
            benchAnchors.map { it.benchIndex }.distinct().size == benchAnchors.size &&
            benchAnchors.all { it.benchIndex in 0..8 }
    }
}
