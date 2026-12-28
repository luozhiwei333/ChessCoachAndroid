package com.chesscoach

import android.content.res.AssetManager
import org.json.JSONObject

data class ChampionCatalogEntry(
    val id: String,
    val name: String,
    val cost: Int,
    val aliases: List<String>,
    val traits: List<String> = emptyList(),
    val requiresUnlock: Boolean = false
)

data class ChampionCatalog(
    val setId: String,
    val gamePatch: String,
    val locale: String,
    val source: String,
    val entries: List<ChampionCatalogEntry>,
    val productId: String,
    val region: String
) {
    fun nameToEntry(): Map<String, ChampionCatalogEntry> =
        entries.flatMap { entry -> (entry.aliases + entry.name).distinct().map { it to entry } }.toMap()
}

/**
 * Strictly loads the CN JCC S19 champion dictionary.
 * No TFT locale fallback and no stale patch fallback are allowed.
 */
object ChampionCatalogLoader {
    private const val ASSET_NAME = "s19_champions_zh_cn.json"
    private const val EXPECTED_SCHEMA = 1
    private const val EXPECTED_SET = "19"
    private const val EXPECTED_PATCH = "19.2d"
    private const val EXPECTED_LOCALE = "zh_CN"

    fun load(assets: AssetManager): ChampionCatalog? = try {
        val json = assets.open(ASSET_NAME).bufferedReader(Charsets.UTF_8).use { it.readText() }
        parse(json)
    } catch (_: Exception) {
        null
    }

    internal fun parse(json: String): ChampionCatalog? {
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
                productId != GameDataIdentity.PRODUCT_JCC_CN || region != GameDataIdentity.REGION_CN
            ) return null

            val data = root.optJSONArray("data") ?: return null
            if (data.length() == 0) return null
            val entries = (0 until data.length()).mapNotNull { index ->
                val item = data.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optString("id")
                val name = item.optString("name")
                val cost = item.optInt("cost", -1)
                val aliasesJson = item.optJSONArray("aliases")
                val aliases = if (aliasesJson == null) emptyList() else
                    (0 until aliasesJson.length()).mapNotNull { aliasesJson.optString(it).takeIf(String::isNotBlank) }
                val traitsJson = item.optJSONArray("traits")
                val traits = if (traitsJson == null) emptyList() else
                    (0 until traitsJson.length()).mapNotNull { traitsJson.optString(it).takeIf(String::isNotBlank) }
                val requiresUnlock = item.optBoolean("requiresUnlock", false)
                if (id.isBlank() || name.isBlank() || cost !in 1..7 ||
                    traits.distinct().size != traits.size
                ) null
                else ChampionCatalogEntry(id, name, cost, aliases, traits, requiresUnlock)
            }
            if (entries.size != data.length() ||
                entries.map { it.id }.distinct().size != entries.size ||
                entries.map { it.name }.distinct().size != entries.size
            ) return null
            val allNames = entries.flatMap { it.aliases + it.name }
            if (allNames.size != allNames.distinct().size) return null
            ChampionCatalog(setId, patch, locale, source, entries, productId, region)
        } catch (_: Exception) {
            null
        }
    }
}
