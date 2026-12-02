package com.example.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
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

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Quiet, crash-proof dual-network Banner container (Google AdMob + Start.io `210676642` fallback) for Jetpack Compose.
 *
 * - Strictly waits for `isSdkInitialized` before invoking Google Mobile Ads Next-Gen `AdView`/`AdSize`,
 *   and wraps all native SDK view creation in `runCatching` so an ad SDK error can never crash the UI.
 * - Automatically falls back to Start.io `Banner` when AdMob is not yet initialized or fails to fill.
 * - Collapses to 0.dp whenever an ad is not loaded.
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
    val activity = remember(context) { context.findActivity() }
    var isAdMobLoaded by remember { mutableStateOf(false) }
    var admobFailed by remember { mutableStateOf(false) }
    var isStartIoLoaded by remember { mutableStateOf(false) }

    val shouldUseAdMob = isSdkInitialized && !admobFailed

    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        val availableWidthDp = maxWidth.value.toInt().coerceIn(320, 468)

        if (shouldUseAdMob) {
            var activeAdView by remember { mutableStateOf<AdView?>(null) }

            DisposableEffect(availableWidthDp) {
                onDispose {
                    runCatching { activeAdView?.destroy() }
                    activeAdView = null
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
                    factory = { ctx ->
                        runCatching {
                            AdView(ctx).apply {
                                activeAdView = this
                                val adSize = AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(
                                    ctx,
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
                                                    admobFailed = true
                                                }
                                            }
                                        }
                                    },
                                )
                            }
                        }.getOrElse {
                            admobFailed = true
                            View(ctx)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else if (isStartIoInitialized && activity != null && !activity.isFinishing && !activity.isDestroyed) {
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
                    factory = { ctx ->
                        runCatching {
                            Banner(
                                activity,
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
                        }.getOrElse {
                            View(ctx)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
