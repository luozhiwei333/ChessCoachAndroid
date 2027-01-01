package com.chesscoach

import kotlin.math.abs

/** Local display only. No Offer, Sample, AgentFrame or tap coordinates leave this object. */
internal object ShopReadOnlyProbe {
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int)
    data class Feedback(val message: String, val code: String)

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

    fun mayStart(requested: Long, captured: Long, now: Long): Boolean =
        requested >= 0 && captured > requested && now >= captured &&
            now-requested < 6000L && now-captured <= 1150L

    fun fresh(requested: Long, captured: Long, now: Long): Boolean =
        requested >= 0 && captured > requested && now >= captured &&
            now-requested < 6000L && now-captured <= 1500L

    fun summarize(catalog: ChampionCatalog, readings: List<Pair<String,Float>?>): Feedback {
        if (readings.size !in 2..6) return Feedback("未及时读到首格", "shop_probe_incomplete")
        val names = readings.filterIndexed { i, _ -> i != 1 }.map {
            ShopTargetedNameRetry.exactCandidate(catalog, it)
        }
        val count = names.count { it != null }
        val bitmap = names.joinToString("") { if (it == null) "n" else "e" }.padEnd(5, 'x')
        fun result(message: String, state: String) =
            Feedback("局部读字 $count/5 · $message", "shop_probe_${bitmap}_$state")
        val first = names.first() ?: return result("首格名称未确认", "no_name")
        val price = ShopTrialPriceReader.fromCrop(readings[1])
            ?: return result("首格价格未读清", "no_price")
        if (price != first.cost) return result("首格标价不一致", "conflict")
        val entry = catalog.entries.singleOrNull { it.id == first.championId }
            ?: return result("首格身份有冲突", "ambiguous")
        return result("首格候选 ${entry.name} $price 金币，仅供核对", "match")
    }
}
