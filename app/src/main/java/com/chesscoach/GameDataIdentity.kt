package com.chesscoach

/**
 * Product/region/patch identity for game data.
 * JCC CN and TFT CN are intentionally different products.
 */
data class GameDataIdentity(
    val productId: String,
    val region: String,
    val setId: String,
    val gamePatch: String,
    val locale: String,
    val source: String
) {
    init {
        require(productId == PRODUCT_JCC_CN) { "Only 金铲铲国服 data is accepted" }
        require(region == REGION_CN) { "Only CN region data is accepted" }
        require(setId.isNotBlank() && gamePatch.isNotBlank())
        require(locale == LOCALE_ZH_CN)
        require(source.isNotBlank())
    }

    companion object {
        const val PRODUCT_JCC_CN = "jcc_cn"
        const val PRODUCT_TFT_CN = "tft_cn"
        const val REGION_CN = "CN"
        const val LOCALE_ZH_CN = "zh_CN"
    }
}
