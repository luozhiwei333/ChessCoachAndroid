package com.chesscoach

import org.json.JSONObject

data class PatchBalanceChange(
    val category: String,
    val target: String,
    val attribute: String,
    val before: String,
    val after: String,
    val unit: String
)

data class PatchBalanceCatalog(
    val setId: String,
    val gamePatch: String,
    val locale: String,
    val productId: String,
    val region: String,
    val source: String,
    val sourceUrl: String,
    val changes: List<PatchBalanceChange>
) {
    fun changesFor(category: String, target: String): List<PatchBalanceChange> =
        changes.filter { it.category == category && it.target == target }
}

/**
 * Version-pinned change log for JCC CN S19. This is an evidence catalog,
 * not a full champion-stat database or a standalone strategy score.
 */
object PatchBalanceCatalogLoader {
    private const val ASSET_NAME = "s19_19_2d_balance_overrides_zh_cn.json"
    private const val EXPECTED_SCHEMA = 1
    private const val EXPECTED_SET = "19"
    private const val EXPECTED_PATCH = "19.2d"
    private const val EXPECTED_LOCALE = "zh_CN"

    fun load(assets: android.content.res.AssetManager): PatchBalanceCatalog? = try {
        assets.open(ASSET_NAME).bufferedReader(Charsets.UTF_8).use { parse(it.readText()) }
    } catch (_: Exception) {
        null
    }

    internal fun parse(json: String): PatchBalanceCatalog? {
        return try {
        val root = JSONObject(json)
        if (root.optInt("schemaVersion", -1) != EXPECTED_SCHEMA) return null
        val setId = root.optString("setId")
        val patch = root.optString("gamePatch")
        val locale = root.optString("locale")
        val product = root.optString("productId")
        val region = root.optString("region")
        val source = root.optString("source")
        val sourceUrl = root.optString("sourceUrl")
        if (setId != EXPECTED_SET || patch != EXPECTED_PATCH ||
            locale != EXPECTED_LOCALE || product != GameDataIdentity.PRODUCT_JCC_CN ||
            region != GameDataIdentity.REGION_CN || source.isBlank() ||
            !sourceUrl.startsWith("https://")) return null

        val data = root.optJSONArray("changes") ?: return null
        if (data.length() == 0) return null
        val changes = (0 until data.length()).mapNotNull { index ->
            val item = data.optJSONObject(index) ?: return@mapNotNull null
            val category = item.optString("category")
            val target = item.optString("target")
            val attribute = item.optString("attribute")
            val before = item.optString("before")
            val after = item.optString("after")
            val unit = item.optString("unit")
            if (category !in setOf("champion", "trait", "item") ||
                target.isBlank() || attribute.isBlank() || before.isBlank() ||
                after.isBlank() || unit.isBlank() || before == after) null
            else PatchBalanceChange(category, target, attribute, before, after, unit)
        }
        if (changes.size != data.length()) return null
        val keys = changes.map { "${it.category}|${it.target}|${it.attribute}" }
        if (keys.distinct().size != keys.size) return null
        PatchBalanceCatalog(setId, patch, locale, product, region, source, sourceUrl, changes)
        } catch (_: Exception) {
            null
        }
    }
}
