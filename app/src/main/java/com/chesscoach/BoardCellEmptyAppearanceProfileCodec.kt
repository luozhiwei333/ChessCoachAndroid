package com.chesscoach

import org.json.JSONArray
import org.json.JSONObject

/** Strict serialization boundary for 37-cell empty-appearance calibration evidence. */
object BoardCellEmptyAppearanceProfileCodec {
    private const val SCHEMA_VERSION = 1

    fun encode(profile: BoardCellEmptyAppearanceProfile): String {
        require(profile.isValid()) { "Only a trusted, valid profile can be persisted" }
        val refs = JSONArray().apply {
            profile.references.forEach { ref ->
                put(JSONObject()
                    .put("region", ref.region.name)
                    .put("index", ref.index)
                    .put("left", ref.roi.left.toDouble())
                    .put("top", ref.roi.top.toDouble())
                    .put("right", ref.roi.right.toDouble())
                    .put("bottom", ref.roi.bottom.toDouble())
                    .put("descriptor", JSONArray(ref.rgbGridDescriptor.map { it.toDouble() }))
                    .put("maximumMeanDifference", ref.maximumMeanDifference.toDouble()))
            }
        }
        return JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("calibrationId", profile.calibrationId)
            .put("gameBuild", profile.gameBuild)
            .put("frameAspectRatio", profile.frameAspectRatio.toDouble())
            .put("calibrationFrameId", profile.calibrationFrameId)
            .put("references", refs)
            .toString()
    }

    /** Ordinary JSON is always untrusted, regardless of any serialized trust claim. */
    fun decode(json: String): BoardCellEmptyAppearanceProfile? = decodeInternal(json, false)

    /** Only the Keystore-backed store may call this, after authenticating the exact JSON bytes. */
    internal fun decodeAuthenticated(json: String): BoardCellEmptyAppearanceProfile? =
        decodeInternal(json, true)

    private fun decodeInternal(
        json: String,
        authenticated: Boolean
    ): BoardCellEmptyAppearanceProfile? {
        return try {
        val root = JSONObject(json)
        if (root.getInt("schemaVersion") != SCHEMA_VERSION) return null
        val array = root.getJSONArray("references")
        if (array.length() != 37) return null
        val references = (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val descriptor = item.getJSONArray("descriptor")
            if (descriptor.length() != BoardCellPixelClassifier.DESCRIPTOR_SIZE) return null
            val region = BoardScanRegion.valueOf(item.getString("region"))
            BoardCellEmptyReference(
                region = region,
                index = item.getInt("index"),
                roi = BoardCellPixelRoi(
                    item.getDouble("left").toFloat(),
                    item.getDouble("top").toFloat(),
                    item.getDouble("right").toFloat(),
                    item.getDouble("bottom").toFloat()
                ),
                rgbGridDescriptor = (0 until descriptor.length()).map {
                    descriptor.getDouble(it).toFloat()
                },
                maximumMeanDifference = item.getDouble("maximumMeanDifference").toFloat()
            )
        }
        val calibrationId = root.getString("calibrationId")
        val gameBuild = root.getString("gameBuild")
        val aspectRatio = root.getDouble("frameAspectRatio").toFloat()
        val frameId = root.getString("calibrationFrameId")
        if (authenticated) BoardCellEmptyAppearanceProfile.fromAuthenticatedStorage(
            calibrationId, gameBuild, aspectRatio, frameId, references
        ) else BoardCellEmptyAppearanceProfile.fromUntrustedStorage(
            calibrationId, gameBuild, aspectRatio, frameId, references
        )
        } catch (_: Exception) {
            null
        }
    }
}
