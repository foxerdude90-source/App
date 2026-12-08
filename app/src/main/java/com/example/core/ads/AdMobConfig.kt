package com.example.core.ads

import com.example.BuildConfig

/**
 * Central AdMob + Start.io dual-network monetization configuration for Clipper.
 *
 * - Debug builds automatically use Google's official Next-Gen test ad units and
 *   `StartAppSDK.setTestAdsEnabled(true)` to prevent invalid-traffic policy violations while developing/testing.
 * - Release builds serve Clipper's live production AdMob & Start.io (`210676642`) ad inventory.
 */
object AdMobConfig {
    const val APP_ID: String = "ca-app-pub-4337805257173857~7317144311"

    // Live production Ad Unit IDs registered in Google AdMob for Clipper
    const val PROD_BANNER_AD_UNIT_ID: String = "ca-app-pub-4337805257173857/8085807211"
    const val PROD_REWARDED_AD_UNIT_ID: String = "ca-app-pub-4337805257173857/9945683791"

    // Official Google Mobile Ads Next-Gen SDK sample test Ad Unit IDs
    const val TEST_BANNER_AD_UNIT_ID: String = "ca-app-pub-3940256099942544/9214589741"
    const val TEST_REWARDED_AD_UNIT_ID: String = "ca-app-pub-3940256099942544/5224354917"

    // Live production Start.io (StartApp) In-App SDK credentials registered for Clipper
    const val STARTIO_APP_ID: String = "210676642"
    const val STARTIO_ACCOUNT_ID: String = "128202053"
    const val STARTIO_RETURN_ADS_ENABLED: Boolean = false
    const val STARTIO_SPLASH_ADS_ENABLED: Boolean = false
    const val STARTIO_IS_CHILD_DIRECTED: Boolean = false
    const val STARTIO_US_PRIVACY_STRING: String = "1YNN"

    /** Number of completed downloads before the Smart Link / interstitial ad break plays. */
    const val DOWNLOADS_PER_REWARDED_AD: Int = 3

    /** Smart Link ad URL displayed in between every 3 completed downloads. */
    const val SMART_LINK_AD_URL: String = "https://auctionr.org/4/24bd977b76d20b881f5e7a4470213c59"

    /** Authorized seller lines from Start.io portal (`app-ads.txt`). */
    val STARTIO_APP_ADS_TXT_LINES: List<String> = listOf(
        "start.io, 128202053, DIRECT",
        "pubnative.net, 1007349, RESELLER, d641df8625486a7b",
        "pubmatic.com, 166063, RESELLER, 5d62403b186f2ace",
        "conversantmedia.com, 100339, RESELLER, 03113cd04947736d",
        "opera.com, pub5925993551616, RESELLER, 55a0c5fd61378de3",
        "rubiconproject.com, 24400, DIRECT, 0bfd66d529a55807",
        "target.my.com, 13033031, RESELLER",
        "acexchange.co.kr, 1746357004, RESELLER",
        "outbrain.com, 0023749a2264ea0429a71b54ac9ca0de9a, RESELLER",
        "appnexus.com, 7597, RESELLER, f5ab79cb980f11d1",
        "zmaticoo.com, 114122, RESELLER",
        "pubmatic.com, 160145, RESELLER, 5d62403b186f2ace",
        "webeyemob.com, 80067, RESELLER",
    )

    fun bannerAdUnitId(): String =
        if (BuildConfig.DEBUG) TEST_BANNER_AD_UNIT_ID else PROD_BANNER_AD_UNIT_ID

    fun rewardedAdUnitId(): String =
        if (BuildConfig.DEBUG) TEST_REWARDED_AD_UNIT_ID else PROD_REWARDED_AD_UNIT_ID
}

