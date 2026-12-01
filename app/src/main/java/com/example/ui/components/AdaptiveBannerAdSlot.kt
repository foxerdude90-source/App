package com.example.ui.components

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.ads.AdMobConfig
import com.example.core.ads.AdMobManager
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.google.android.libraries.ads.mobile.sdk.banner.AdView
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAd
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.startapp.sdk.ads.banner.Banner
import com.startapp.sdk.ads.banner.BannerListener

/**
 * Quiet, adaptive dual-network Banner container (Google AdMob + Start.io `210676642` fallback) for Jetpack Compose.
 *
 * - Attempts Google AdMob anchored adaptive banner first, and automatically falls back to
 *   Start.io `Banner` (`com.startapp.sdk.ads.banner.Banner`) if AdMob fails to fill.
 * - Displays zero debug text, zero placeholder boxes, and collapses to 0.dp whenever an ad
 *   is not loaded (offline, no fill, preview, or unit tests).
 * - Automatically releases native AdView resources on disposal to prevent memory leaks.
 */
@Composable
fun AdaptiveBannerAdSlot(
    modifier: Modifier = Modifier,
) {
    val isPreview = LocalInspectionMode.current
    val isSdkInitialized by AdMobManager.isSdkInitialized.collectAsStateWithLifecycle()
    val isStartIoInitialized by AdMobManager.isStartIoInitialized.collectAsStateWithLifecycle()

    if (isPreview || AdMobManager.isTestRuntime() || (!isSdkInitialized && !isStartIoInitialized)) {
        return
    }

    val context = LocalContext.current
    var isAdMobLoaded by remember { mutableStateOf(false) }
    var useStartIoFallback by remember { mutableStateOf(false) }
    var isStartIoLoaded by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        val availableWidthDp = maxWidth.value.toInt().coerceIn(320, 468)

        if (!useStartIoFallback) {
            val adView = remember(availableWidthDp) {
                AdView(context).apply {
                    val adSize = AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(
                        context,
                        availableWidthDp,
                    )
                    val adRequest = BannerAdRequest.Builder(
                        AdMobConfig.bannerAdUnitId(),
                        adSize,
                    ).build()
                    loadAd(
                        adRequest,
                        object : AdLoadCallback<BannerAd> {
                            override fun onAdLoaded(ad: BannerAd) {
                                post { isAdMobLoaded = true }
                            }

                            override fun onAdFailedToLoad(adError: LoadAdError) {
                                post {
                                    isAdMobLoaded = false
                                    if (isStartIoInitialized) {
                                        useStartIoFallback = true
                                    }
                                }
                            }
                        },
                    )
                }
            }

            DisposableEffect(adView) {
                onDispose {
                    runCatching { adView.destroy() }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isAdMobLoaded) {
                            Modifier.wrapContentHeight()
                        } else {
                            Modifier
                                .height(0.dp)
                                .alpha(0f)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { adView },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            val startIoBanner = remember(availableWidthDp) {
                Banner(
                    context,
                    object : BannerListener {
                        override fun onReceiveAd(banner: View?) {
                            banner?.post { isStartIoLoaded = true }
                        }

                        override fun onFailedToReceiveAd(banner: View?) {
                            banner?.post { isStartIoLoaded = false }
                        }

                        override fun onImpression(banner: View?) = Unit

                        override fun onClick(banner: View?) = Unit
                    },
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isStartIoLoaded) {
                            Modifier.wrapContentHeight()
                        } else {
                            Modifier
                                .height(0.dp)
                                .alpha(0f)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { startIoBanner },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

