package com.chesscoach

import kotlin.math.abs

/** Local display only. No Offer, Sample, AgentFrame or tap coordinates leave this object. */
internal object ShopReadOnlyProbe {
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int)
    data class Feedback(
        val message: String, val code: String, val detail: String? = null,
        val row: List<ShopNameCoverage.Key> = emptyList(), val firstPrice: Int? = null,
        val sample: ShopProbePair.Sample? = null
    )

    // Only after an unreadable digit. Never ask the catalogue which digit to choose.
    fun priceRetries(box: Box, w: Int, h: Int, original: Pair<String, Float>?): List<Box> {
        if (ShopTrialPriceReader.fromCrop(original) != null || w !in 1000..4096 || h !in 1..w ||
            box.left !in 0 until box.right || box.right > w ||
            box.top !in 0 until box.bottom || box.bottom > h) return emptyList()
        val dx = (w * 6 + 800) / 1600
        return listOf(dx, -dx).map { box.copy(left = box.left + it, right = box.right + it) }
            .filter { it.left >= 0 && it.right <= w }
    }

    fun goldStatus(pixels: MobileHudEvidence, lines: List<OcrLine>): String {
        val w = pixels.width
        val h = pixels.height
        if (pixels.gold == null) return "pixels_missing"
        if (!MobileHudConsensus.hasLine(MobileHudCrop.Field.PURCHASE, lines, w, h)) return "anchor_missing"
        if (!MobileHudConsensus.hasLine(MobileHudCrop.Field.GOLD, lines, w, h)) return "ocr_missing"
        return if (MobileHudConsensus.confirm(lines,w,h,pixels)?.gold != null) "agree" else "disagree"
    }

    // Upper half contains the shop. Leave both lower corners free for XP and gold.
    fun clearOfShopAndHud(w: Int, h: Int, x: Int, y: Int, width: Int, height: Int): Boolean =
        w > h && h > 0 && width > 0 && height > 0 &&
            x >= .17 * w && x.toLong() + width <= .84 * w &&
            y >= .52 * h && y.toLong() + height <= h

    // Independent diagnostic for the recording layout in tools/shop/score_shop_holdout.py.
    // Calibration confirms row/slot vicinity. These ratios never replace calibrated targets.
    fun crops(profile: ShopRegionCalibration, build: String, w: Int, h: Int): List<Box> {
        if (!profile.verifiedOnDevice || profile.calibrationId.isBlank() ||
            build.isBlank() || profile.gameBuild != build || w !in 1000..4096 || h !in 1..w ||
            abs(w.toDouble()/h - 1600.0/720) > .015 ||
            !profile.screenAspectRatio.isFinite() || abs(profile.screenAspectRatio-w.toFloat()/h) > .04f ||
            profile.slotCenterY !in .12f.. .49f || profile.slotCentersX.size != 5 ||
            profile.slotCentersX.withIndex().any { (i, x) ->
                !x.isFinite() || x !in (284f+257*i)/1600f..(527f+257*i)/1600f
            }) return emptyList()
        fun box(l: Int, r: Int) = Box(l*w/1600, 288*h/720, (r*w+1599)/1600, (332*h+719)/720)
        // Read first name and its independent displayed digit before other names.
        return listOf(box(284,474), box(492,519)) +
            (1..4).map { box(284+257*it,474+257*it) }
    }

    // Open-shop round badge observed in the pinned recording. Closed shop or
    // unverified layout is never an eligible read: callers must also check
    // visual quality and five independently recognized names.
    private val roundPattern = Regex("[1-9]-[1-7]")
    private val roundOcrPattern = Regex("[1-9]\\s*[-－.]\\s*[1-7]")

    fun isCanonicalRound(value: String): Boolean = roundPattern.matches(value)

    fun roundBox(profile: ShopRegionCalibration, build: String, w: Int, h: Int): Box? {
        if (crops(profile,build,w,h).isEmpty()) return null
        return Box(574*w/1600, 3*h/720, (619*w+1599)/1600, (27*h+719)/720)
    }

    fun readRound(reading: Pair<String,Float>?): String? {
        if (reading == null || reading.second !in .90f..1f) return null
        val text = reading.first.trim()
        if (!roundOcrPattern.matches(text)) return null
        return text.filterNot(Char::isWhitespace).replace('－','-').replace('.','-')
    }

    fun mayStart(requested: Long, captured: Long, now: Long): Boolean =
        requested >= 0 && captured > requested && now >= captured &&
            now-requested < 6000L && now-captured <= 1150L

    fun fresh(requested: Long, captured: Long, now: Long): Boolean =
        requested >= 0 && captured > requested && now >= captured &&
            now-requested < 6000L && now-captured <= 1500L

    fun summarize(catalog: ChampionCatalog, readings: List<Pair<String,Float>?>,
                  retries: List<Pair<String,Float>?> = emptyList()): Feedback {
        if (readings.size !in 2..6) return Feedback("未及时读到首格", "shop_probe_incomplete")
        val names = readings.filterIndexed { i, _ -> i != 1 }.map {
            ShopTargetedNameRetry.exactCandidate(catalog, it)
        }
        val count = names.count { it != null }
        val bitmap = names.joinToString("") { if (it == null) "n" else "e" }.padEnd(5, 'x')
        fun result(message: String, state: String) =
            Feedback("局部读字 $count/5 · $message", "shop_probe_${bitmap}_$state")
        val first = names.first() ?: return result("首格名称未确认", "no_name")
        val original = ShopTrialPriceReader.fromCrop(readings[1])
        val alternatives = retries.mapNotNull { ShopTrialPriceReader.fromCrop(it) }.distinct()
        if (original == null && alternatives.size > 1) return result("首格标价读数冲突", "conflict")
        val price = original ?: alternatives.singleOrNull()
            ?: return result("首格价格未读清", "no_price")
        if (price != first.cost) return result("首格标价不一致", "conflict")
        val entry = catalog.entries.singleOrNull { it.id == first.championId }
            ?: return result("首格身份有冲突", "ambiguous")
        val matched = result("首格候选 ${entry.name} $price 金币，仅供核对", "match")
        return if (count == 5) matched.copy(row = names.filterNotNull(), firstPrice = price) else matched
    }
}
