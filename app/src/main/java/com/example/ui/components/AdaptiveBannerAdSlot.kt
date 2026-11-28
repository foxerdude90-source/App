package com.example.ui.components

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

/**
 * Quiet, adaptive Google AdMob Banner container for Jetpack Compose.
 *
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

    if (isPreview || AdMobManager.isTestRuntime() || !isSdkInitialized) {
        return
    }

    val context = LocalContext.current
    var isAdLoaded by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        val availableWidthDp = maxWidth.value.toInt().coerceIn(320, 468)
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
                            post { isAdLoaded = true }
                        }

                        override fun onAdFailedToLoad(adError: LoadAdError) {
                            post { isAdLoaded = false }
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

        // Collapse to 0.dp until an actual ad loads so there is never an empty box or visual disturbance
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isAdLoaded) {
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
    }
}
