package com.chesscoach

import android.content.res.AssetManager
import org.json.JSONObject

data class TraitMember(
    val championId: String,
    val championName: String,
    val cost: Int
)

data class TraitTier(
    val countLabel: String,
    val effect: String
)

data class TraitCatalogEntry(
    val id: String,
    val name: String,
    val category: String,
    val breakpoints: List<Int>,
    val unique: Boolean,
    val hasEmblem: Boolean,
    val members: List<TraitMember>,
    val tiers: List<TraitTier>
)

data class TraitCatalog(
    val setId: String,
    val gamePatch: String,
    val locale: String,
    val source: String,
    val entries: List<TraitCatalogEntry>
) {
    fun byName(): Map<String, TraitCatalogEntry> = entries.associateBy { it.name }
}

/** Strict S19 JCC CN trait catalog loader. Unknown patches and inconsistent cross-links are rejected. */
object TraitCatalogLoader {
    private const val ASSET_NAME = "s19_traits_zh_cn.json"

    fun load(assets: AssetManager, champions: ChampionCatalog): TraitCatalog? = try {
        assets.open(ASSET_NAME).bufferedReader(Charsets.UTF_8).use {
            parse(it.readText(), champions)
        }
    } catch (_: Exception) {
        null
    }

    internal fun parse(json: String, champions: ChampionCatalog? = null): TraitCatalog? {
        return try {
        val root = JSONObject(json)
        if (root.optInt("schemaVersion", -1) != 1 ||
            root.optString("setId") != "19" ||
            root.optString("gamePatch") != "19.2d" ||
            root.optString("locale") != "zh_CN" ||
            root.optString("productId") != GameDataIdentity.PRODUCT_JCC_CN ||
            root.optString("region") != GameDataIdentity.REGION_CN ||
            root.optString("source").isBlank() ||
            !root.optString("sourceUrl").startsWith("https://")
        ) return null

        val rows = root.optJSONArray("data") ?: return null
        if (rows.length() != 49) return null
        val entries = (0 until rows.length()).map { index ->
            val item = rows.optJSONObject(index) ?: return null
            val id = item.optString("id")
            val name = item.optString("name")
            val category = item.optString("category")
            if (id.isBlank() || name.isBlank() || category !in setOf("种族羁绊", "职业羁绊")) return null

            val bpJson = item.optJSONArray("breakpoints") ?: return null
            val breakpoints = (0 until bpJson.length()).map { bpJson.optInt(it, -1) }
            if (breakpoints.isEmpty() || breakpoints.any { it !in 1..15 } ||
                breakpoints != breakpoints.distinct().sorted()
            ) return null

            val memberJson = item.optJSONArray("members") ?: return null
            val members = (0 until memberJson.length()).map { memberIndex ->
                val member = memberJson.optJSONObject(memberIndex) ?: return null
                val championId = member.optString("championId")
                val championName = member.optString("name")
                val cost = member.optInt("cost", -1)
                if (championId.isBlank() || championName.isBlank() || cost !in 1..7) return null
                TraitMember(championId, championName, cost)
            }
            if (members.map { it.championId }.distinct().size != members.size) return null
            if (!item.has("unique") || !item.has("hasEmblem")) return null
            val unique = item.optBoolean("unique")
            val hasEmblem = item.optBoolean("hasEmblem")
            // A small number of S19 unlock-only traits have no ordinary champion members.
            if (members.isEmpty() && (!unique || hasEmblem)) return null

            val tierJson = item.optJSONArray("tiers")
            val tiers = if (tierJson == null) emptyList() else (0 until tierJson.length()).map { tierIndex ->
                val tier = tierJson.optJSONObject(tierIndex) ?: return null
                val label = tier.optString("countLabel")
                val effect = tier.optString("effect")
                if (label.isBlank() || effect.isBlank()) return null
                TraitTier(label, effect)
            }
            TraitCatalogEntry(
                id, name, category, breakpoints,
                unique, hasEmblem,
                members, tiers
            )
        }
        if (entries.map { it.id }.distinct().size != entries.size ||
            entries.map { it.name }.distinct().size != entries.size
        ) return null

        if (champions != null) {
            val championsById = champions.entries.associateBy { it.id }
            for (trait in entries) {
                for (member in trait.members) {
                    val champion = championsById[member.championId] ?: return null
                    if (champion.name != member.championName || champion.cost != member.cost ||
                        trait.name !in champion.traits
                    ) return null
                }
            }
            for (champion in champions.entries) {
                if (champion.traits.any { traitName -> entries.none { it.name == traitName && champion.id in it.members.map(TraitMember::championId) } }) {
                    return null
                }
            }
        }
        TraitCatalog("19", "19.2d", "zh_CN", root.optString("source"), entries)
        } catch (_: Exception) {
            null
        }
    }
}
