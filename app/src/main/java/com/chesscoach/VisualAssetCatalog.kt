package com.chesscoach

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.security.MessageDigest
import org.json.JSONObject

enum class VisualAssetKind { EQUIPMENT, AUGMENT, CHAMPION_PORTRAIT }

data class VisualAssetEntry(
    val id: String,
    val name: String,
    val kind: VisualAssetKind,
    val assetPath: String,
    val sha256: String,
    val sourceUrl: String,
    val rightsNote: String,
    val redistributionAllowed: Boolean,
    val templateMode: String,
    val championId: String? = null,
    val starLevel: Int? = null
)

data class VisualAssetCatalog(
    val identity: GameDataIdentity,
    val entries: List<VisualAssetEntry>
) {
    fun entries(kind: VisualAssetKind): List<VisualAssetEntry> = entries.filter { it.kind == kind }
}

/**
 * Strict loader for image templates sourced from the exact JCC CN patch.
 * It validates provenance and SHA-256 before exposing any image bytes.
 * A TFT or stale-patch asset must never enter either visual matcher.
 */
object VisualAssetCatalogLoader {
    private const val ASSET_NAME = "s19_visual_assets_zh_cn.json"
    private val HASH_REGEX = Regex("^[0-9a-f]{64}$")

    fun load(assets: AssetManager): VisualAssetCatalog? = try {
        val json = assets.open(ASSET_NAME).bufferedReader(Charsets.UTF_8).use { it.readText() }
        parse(json)
    } catch (_: Exception) {
        null
    }

    internal fun parse(json: String): VisualAssetCatalog? {
        return try {
        val root = JSONObject(json)
        if (root.optInt("schemaVersion", -1) != 1) return null
        val product = root.optString("productId")
        val region = root.optString("region")
        val setId = root.optString("setId")
        val patch = root.optString("gamePatch")
        val locale = root.optString("locale")
        val source = root.optString("source")
        if (product != GameDataIdentity.PRODUCT_JCC_CN ||
            region != GameDataIdentity.REGION_CN ||
            setId != "19" || patch != "19.2d" ||
            locale != GameDataIdentity.LOCALE_ZH_CN || source.isBlank()) return null

        val data = root.optJSONArray("assets") ?: return null
        val entries = (0 until data.length()).mapNotNull { i ->
            val item = data.optJSONObject(i) ?: return@mapNotNull null
            val id = item.optString("id")
            val name = item.optString("name")
            val kind = runCatching { VisualAssetKind.valueOf(item.optString("kind")) }.getOrNull()
            val path = item.optString("assetPath")
            val hash = item.optString("sha256")
            val url = item.optString("sourceUrl")
            val rights = item.optString("rightsNote")
            val redistributionAllowed = item.optBoolean("redistributionAllowed", false)
            val templateMode = item.optString("templateMode", "TRANSPARENT_ALPHA")
            val championId = item.optString("championId").takeIf { it.isNotBlank() && it != "null" }
            val starLevel = if (item.has("starLevel") && !item.isNull("starLevel"))
                item.optInt("starLevel", -1) else null
            val validTemplateMode = templateMode in setOf("TRANSPARENT_ALPHA", "IN_GAME_GOLD")
            val validChampionMetadata = if (kind == VisualAssetKind.CHAMPION_PORTRAIT)
                championId != null && (starLevel == null || starLevel in 1..3)
            else championId == null && starLevel == null
            if (id.isBlank() || name.isBlank() || kind == null || !validTemplateMode ||
                !validChampionMetadata ||
                !path.startsWith("s19_visual/") || path.contains("..") ||
                !HASH_REGEX.matches(hash) || url.isBlank() || rights.isBlank()
            ) null else VisualAssetEntry(
                id, name, kind, path, hash, url, rights, redistributionAllowed,
                templateMode, championId, starLevel
            )
        }
        if (entries.size != data.length() ||
            entries.map { it.id }.distinct().size != entries.size ||
            entries.map { it.assetPath }.distinct().size != entries.size
        ) return null
        VisualAssetCatalog(
            GameDataIdentity(product, region, setId, patch, locale, source),
            entries
        )
        } catch (_: Exception) {
            null
        }
    }

    fun loadEquipmentTemplates(
        assets: AssetManager,
        catalog: VisualAssetCatalog
    ): List<EquipmentIconMatcher.Template> {
        return catalog.entries(VisualAssetKind.EQUIPMENT).filter { it.redistributionAllowed }.mapNotNull { entry ->
            val pixels = verifiedBitmapPixels(assets, entry) ?: return@mapNotNull null
            EquipmentIconMatcher.createTemplate(
                entry.id, entry.name,
                EquipmentIconMatcher.ImageData(pixels.first, pixels.second, pixels.third)
            )
        }
    }

    /**
     * Loads only explicitly redistributable, hash-pinned portraits for the exact
     * JCC CN S19 champion catalog. Missing or unlicensed templates remain absent.
     */
    fun loadChampionPortraitTemplates(
        assets: AssetManager,
        catalog: VisualAssetCatalog,
        champions: ChampionCatalog
    ): List<ChampionPortraitMatcher.Template> {
        if (catalog.identity.productId != GameDataIdentity.PRODUCT_JCC_CN ||
            catalog.identity.region != GameDataIdentity.REGION_CN ||
            catalog.identity.setId != "19" || catalog.identity.gamePatch != "19.2d" ||
            catalog.identity.locale != GameDataIdentity.LOCALE_ZH_CN ||
            champions.productId != GameDataIdentity.PRODUCT_JCC_CN ||
            champions.region != GameDataIdentity.REGION_CN ||
            champions.setId != "19" || champions.gamePatch != "19.2d" ||
            champions.locale != GameDataIdentity.LOCALE_ZH_CN
        ) return emptyList()
        val byId = champions.entries.associateBy { it.id }
        return catalog.entries(VisualAssetKind.CHAMPION_PORTRAIT)
            .filter { it.redistributionAllowed }
            .mapNotNull { entry ->
                val champion = byId[entry.championId] ?: return@mapNotNull null
                val pixels = verifiedBitmapPixels(assets, entry) ?: return@mapNotNull null
                ChampionPortraitMatcher.createTemplate(
                    champion.id, champion.name,
                    ChampionPortraitMatcher.ImageData(pixels.first, pixels.second, pixels.third),
                    entry.starLevel
                )
            }
    }

    fun loadAugmentTemplates(
        assets: AssetManager,
        catalog: VisualAssetCatalog
    ): List<AugmentIconMatcher.Template> {
        return catalog.entries(VisualAssetKind.AUGMENT).filter { it.redistributionAllowed }.mapNotNull { entry ->
            val pixels = verifiedBitmapPixels(assets, entry) ?: return@mapNotNull null
            val mask = AugmentIconMatcher.referenceMask(
                pixels.first, pixels.second, pixels.third,
                runCatching { AugmentIconMatcher.ReferenceKind.valueOf(entry.templateMode) }
                    .getOrNull() ?: return@mapNotNull null
            ) ?: return@mapNotNull null
            AugmentIconMatcher.Template(entry.id, entry.name, mask)
        }
    }

    private fun verifiedBitmapPixels(
        assets: AssetManager,
        entry: VisualAssetEntry
    ): Triple<Int, Int, IntArray>? {
        return try {
            val bytes = assets.open(entry.assetPath).use { it.readBytes() }
            if (bytes.isEmpty() || bytes.size > 8 * 1024 * 1024 ||
                sha256(bytes) != entry.sha256
            ) return null

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth !in 1..2048 || bounds.outHeight !in 1..2048) return null

            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val safe = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap
                else bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: run {
                    bitmap.recycle()
                    return null
                }
            try {
                val pixels = IntArray(safe.width * safe.height)
                safe.getPixels(pixels, 0, safe.width, 0, 0, safe.width, safe.height)
                Triple(safe.width, safe.height, pixels)
            } finally {
                if (safe !== bitmap) safe.recycle()
                bitmap.recycle()
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
