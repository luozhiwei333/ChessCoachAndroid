package com.chesscoach

/**
 * Joins board geometry with the independent portrait/equipment matchers.
 * All input boxes are normalized to the captured frame.
 */
object BoardVisionAnalyzer {
    data class PixelCrop(val width: Int, val height: Int, val argb: IntArray) {
        init { require(width > 0 && height > 0 && argb.size.toLong() == width.toLong() * height) }
        fun championImage() = ChampionPortraitMatcher.ImageData(width, height, argb)
        fun equipmentImage() = EquipmentIconMatcher.ImageData(width, height, argb)
    }

    data class EquipmentRecognition(
        val box: BoardUnitVision.EquipmentBoxCandidate,
        val result: EquipmentIconMatcher.Result
    )

    data class UnitRecognition(
        val geometry: BoardUnitVision.UnitCandidate,
        val champion: ChampionPortraitMatcher.Result,
        val equipment: List<EquipmentRecognition>
    )

    fun crop(width: Int, height: Int, pixels: IntArray, box: BoardUnitVision.NormalizedBox): PixelCrop? {
        if (width <= 0 || height <= 0 || pixels.size.toLong() != width.toLong() * height) return null
        if (box.left !in 0f..1f || box.top !in 0f..1f ||
            box.right !in 0f..1f || box.bottom !in 0f..1f ||
            box.right <= box.left || box.bottom <= box.top) return null
        val left = (box.left * width).toInt().coerceIn(0, width - 1)
        val top = (box.top * height).toInt().coerceIn(0, height - 1)
        val right = kotlin.math.ceil(box.right * width).toInt().coerceIn(left + 1, width)
        val bottom = kotlin.math.ceil(box.bottom * height).toInt().coerceIn(top + 1, height)
        val cropWidth = right - left
        val cropHeight = bottom - top
        val output = IntArray(cropWidth * cropHeight)
        for (y in 0 until cropHeight) {
            System.arraycopy(pixels, (top + y) * width + left, output, y * cropWidth, cropWidth)
        }
        return PixelCrop(cropWidth, cropHeight, output)
    }

    fun analyze(
        width: Int,
        height: Int,
        pixels: IntArray,
        candidates: List<BoardUnitVision.UnitCandidate>,
        championTemplates: List<ChampionPortraitMatcher.Template>,
        equipmentTemplates: List<EquipmentIconMatcher.Template>
    ): List<UnitRecognition> {
        if (width <= 0 || height <= 0 || pixels.size.toLong() != width.toLong() * height) return emptyList()
        return candidates.map { unit ->
            val portraitBounds = BoardUnitVision.portraitCropBounds(unit, width, height)
            val championResult = when {
                portraitBounds == null ->
                    ChampionPortraitMatcher.Result(emptyList(), false, "无法生成有效棋子本体裁剪")
                championTemplates.isEmpty() ->
                    ChampionPortraitMatcher.Result(emptyList(), false, "缺少当前国服赛季棋子模板")
                else -> crop(width, height, pixels, portraitBounds)?.let {
                    ChampionPortraitMatcher.match(it.championImage(), championTemplates,
                        expectedStarLevel = unit.starLevel)
                } ?: ChampionPortraitMatcher.Result(emptyList(), false, "无法生成有效棋子本体裁剪")
            }
            val equipmentResults = unit.equipmentBoxes.map { box ->
                val normalized = BoardUnitVision.NormalizedBox(box.left, box.top, box.right, box.bottom)
                val itemCrop = crop(width, height, pixels, normalized)
                val result = if (itemCrop == null) {
                    EquipmentIconMatcher.Result(emptyList(), false, "装备区域裁剪无效")
                } else {
                    EquipmentIconMatcher.match(itemCrop.equipmentImage(), equipmentTemplates)
                }
                EquipmentRecognition(box, result)
            }
            UnitRecognition(unit, championResult, equipmentResults)
        }
    }
}
