package com.chesscoach

import android.content.res.AssetManager
import org.json.JSONObject

data class AugmentCatalogEntry(
    val id: String,
    val name: String,
    val description: String
)

data class AugmentCatalog(
    val setId: String,
    val gamePatch: String,
    val locale: String,
    val source: String,
    val entries: List<AugmentCatalogEntry>,
    val productId: String,
    val region: String
) {
    fun aliases(): Map<String, String> = entries.associate { it.name to it.id }
}

/**
 * Loads only a pinned Simplified Chinese catalog for the current CN patch.
 * Missing or stale data is a hard failure; the coach must not guess.
 */
object AugmentCatalogLoader {
    private const val ASSET_NAME = "s19_augments_zh_cn.json"
    private const val EXPECTED_SCHEMA = 1
    private const val EXPECTED_SET = "19"
    private const val EXPECTED_PATCH = "19.2d"
    private const val EXPECTED_LOCALE = "zh_CN"

    fun load(assets: AssetManager): AugmentCatalog? = try {
        val json = assets.open(ASSET_NAME).bufferedReader(Charsets.UTF_8).use { it.readText() }
        parse(json)
    } catch (_: Exception) {
        null
    }

    internal fun parse(json: String): AugmentCatalog? {
        return try {
            val root = JSONObject(json)
            if (root.optInt("schemaVersion", -1) != EXPECTED_SCHEMA) return null

            val setId = root.optString("setId")
            val patch = root.optString("gamePatch")
            val locale = root.optString("locale")
            val source = root.optString("source")
            val productId = root.optString("productId")
            val region = root.optString("region")
            if (setId != EXPECTED_SET || patch != EXPECTED_PATCH ||
                locale != EXPECTED_LOCALE || source.isBlank() ||
                productId != GameDataIdentity.PRODUCT_JCC_CN || region != GameDataIdentity.REGION_CN) return null

            val data = root.optJSONArray("data") ?: return null
            if (data.length() == 0) return null

            val entries = (0 until data.length()).mapNotNull { index ->
                val item = data.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optString("id")
                val name = item.optString("name")
                val description = item.optString("description")
                if (id.isBlank() || name.isBlank() || description.isBlank()) null
                else AugmentCatalogEntry(id, name, description)
            }

            if (entries.size != data.length() ||
                entries.map { it.id }.distinct().size != entries.size ||
                entries.map { it.name }.distinct().size != entries.size
            ) return null

            AugmentCatalog(setId, patch, locale, source, entries, productId, region)
        } catch (_: Exception) {
            null
        }
    }
}
