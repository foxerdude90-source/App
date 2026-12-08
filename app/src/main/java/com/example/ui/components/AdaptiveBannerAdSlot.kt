package com.example.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    var startIoFailed by remember { mutableStateOf(false) }
    var admobFailed by remember { mutableStateOf(false) }
    var isAdMobLoaded by remember { mutableStateOf(false) }

    val canUseStartIo = isStartIoInitialized && !startIoFailed &&
        activity != null && !activity.isFinishing && !activity.isDestroyed
    val canUseAdMob = isSdkInitialized && !admobFailed && !canUseStartIo

    if (!canUseStartIo && !canUseAdMob) {
        return
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        val availableWidthDp = maxWidth.value.toInt().coerceIn(320, 468)

        if (canUseStartIo && activity != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .wrapContentHeight(),
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { ctx ->
                        runCatching {
                            val container = FrameLayout(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                )
                            }
                            val banner = Banner(
                                activity,
                                object : BannerListener {
                                    override fun onReceiveAd(bannerView: View?) {
                                        bannerView?.post {
                                            (bannerView as? Banner)?.showBanner()
                                            startIoFailed = false
                                        }
                                    }

                                    override fun onFailedToReceiveAd(bannerView: View?) {
                                        bannerView?.post {
                                            startIoFailed = true
                                        }
                                    }

                                    override fun onImpression(bannerView: View?) = Unit

                                    override fun onClick(bannerView: View?) = Unit
                                },
                            )
                            val bannerParams = FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.WRAP_CONTENT,
                                FrameLayout.LayoutParams.WRAP_CONTENT,
                                Gravity.CENTER,
                            )
                            container.addView(banner, bannerParams)
                            banner.loadAd(availableWidthDp, 50)
                            container
                        }.getOrElse {
                            startIoFailed = true
                            View(ctx)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp),
                )
            }
        } else if (canUseAdMob) {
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
                            Modifier.height(50.dp)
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
                                                admobFailed = true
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
        }
    }
}
