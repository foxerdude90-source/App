package com.example.core.ads

import com.example.BuildConfig

/**
 * Central AdMob configuration for Clipper.
 *
 * - Debug builds automatically use Google's official Next-Gen test ad units to prevent
 *   invalid-traffic policy violations while developing/testing.
 * - Release builds automatically serve Clipper's live production Banner and Rewarded ad units.
 */
object AdMobConfig {
    const val APP_ID: String = "ca-app-pub-4337805257173857~7317144311"

    // Live production Ad Unit IDs registered in Google AdMob for Clipper
    const val PROD_BANNER_AD_UNIT_ID: String = "ca-app-pub-4337805257173857/8085807211"
    const val PROD_REWARDED_AD_UNIT_ID: String = "ca-app-pub-4337805257173857/9945683791"

    // Official Google Mobile Ads Next-Gen SDK sample test Ad Unit IDs
    const val TEST_BANNER_AD_UNIT_ID: String = "ca-app-pub-3940256099942544/9214589741"
    const val TEST_REWARDED_AD_UNIT_ID: String = "ca-app-pub-3940256099942544/5224354917"

    /** Number of distinct social media video URLs a user can download before the Rewarded Ad gate triggers. */
    const val DOWNLOADS_PER_REWARDED_AD: Int = 2

    fun bannerAdUnitId(): String =
        if (BuildConfig.DEBUG) TEST_BANNER_AD_UNIT_ID else PROD_BANNER_AD_UNIT_ID

    fun rewardedAdUnitId(): String =
        if (BuildConfig.DEBUG) TEST_REWARDED_AD_UNIT_ID else PROD_REWARDED_AD_UNIT_ID
}
