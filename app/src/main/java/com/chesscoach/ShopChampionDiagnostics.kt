package com.chesscoach

/**
 * Screen-wide diagnostic only: finds OCR lines that resemble known S19 CN
 * champion names and records normalized coordinates. It deliberately does
 * not classify a line as a shop slot; board/bench/opponent text can match too.
 */
object ShopChampionDiagnostics {
    data class Candidate(
        val championId: String,
        val championName: String,
        val cost: Int,
        val normalizedCenterX: Float,
        val normalizedCenterY: Float,
        val confidence: Float,
        val text: String
    )

    fun findCandidates(
        lines: List<OcrLine>,
        imageWidth: Int,
        imageHeight: Int,
        catalog: ChampionCatalog,
        minConfidence: Float = 0.70f
    ): List<Candidate> {
        if (imageWidth <= 0 || imageHeight <= 0 || minConfidence !in 0f..1f) return emptyList()
        val aliases = catalog.nameToEntry().entries
            .sortedByDescending { normalize(it.key).length }
            .filter { normalize(it.key).length >= 2 }
        return lines.mapNotNull { line ->
            if (line.confidence < minConfidence) return@mapNotNull null
            val text = normalize(line.text)
            val match = aliases.firstOrNull { (alias, _) ->
                val key = normalize(alias)
                key.isNotEmpty() && text.contains(key)
            } ?: return@mapNotNull null
            val entry = match.value
            Candidate(
                championId = entry.id,
                championName = entry.name,
                cost = entry.cost,
                normalizedCenterX = ((line.left + line.right) / 2f / imageWidth).coerceIn(0f, 1f),
                normalizedCenterY = ((line.top + line.bottom) / 2f / imageHeight).coerceIn(0f, 1f),
                confidence = line.confidence,
                text = line.text
            )
        }
    }

    private fun normalize(value: String): String =
        value.lowercase().replace(Regex("[\\s\\p{Punct}，。！？、；：‘’“”【】（）《》·]+"), "")
}
