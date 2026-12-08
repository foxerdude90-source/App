package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.ads.AdMobConfig
import com.example.core.ads.AdMobManager
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperIndigoSoft
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite
import kotlinx.coroutines.delay

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SmartLinkAdDialog(
    adUrl: String = AdMobConfig.SMART_LINK_AD_URL,
    completedDownloads: Int,
    onContinue: () -> Unit,
) {
    val context = LocalContext.current
    var remainingSeconds by remember(adUrl) { mutableIntStateOf(5) }
    var loadProgress by remember(adUrl) { mutableIntStateOf(10) }
    var isPageLoading by remember(adUrl) { mutableStateOf(true) }
    var currentUrl by remember(adUrl) { mutableStateOf(adUrl) }
    var activeWebView by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(adUrl) {
        for (sec in 5 downTo 1) {
            remainingSeconds = sec
            delay(1_000L)
        }
        remainingSeconds = 0
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                activeWebView?.stopLoading()
                activeWebView?.destroy()
            }
            activeWebView = null
        }
    }

    Dialog(
        onDismissRequest = {
            if (remainingSeconds <= 0) {
                onContinue()
            }
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = remainingSeconds <= 0,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(
            color = StudioSnow,
            modifier = Modifier
                .fillMaxSize()
                .testTag("smart_link_ad_dialog"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
            ) {
                Surface(
                    color = StudioWhite,
                    shadowElevation = 2.dp,
                    border = BorderStroke(0.75.dp, StudioBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            color = ClipperIndigoSoft,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Campaign,
                                contentDescription = "Sponsored ad",
                                tint = ClipperIndigo,
                                modifier = Modifier
                                    .padding(8.dp)
                                    .size(20.dp),
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sponsored Ad Break",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = InkObsidian,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "$completedDownloads downloads completed • Supports free Clipper downloads",
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSlate,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        IconButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            },
                            modifier = Modifier.testTag("smart_link_open_browser_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = "Open ad in browser",
                                tint = InkSlate,
                            )
                        }

                        Button(
                            onClick = onContinue,
                            enabled = remainingSeconds <= 0,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ClipperIndigo,
                                contentColor = Color.White,
                                disabledContainerColor = StudioBorder,
                                disabledContentColor = InkSlate,
                            ),
                            modifier = Modifier.testTag("smart_link_ad_continue_button"),
                        ) {
                            if (remainingSeconds > 0) {
                                Text(
                                    text = "${remainingSeconds}s",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = " Continue",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                )
                            }
                        }
                    }
                }

                if (isPageLoading) {
                    LinearProgressIndicator(
                        progress = { (loadProgress / 100f).coerceIn(0.05f, 1f) },
                        color = ClipperIndigo,
                        trackColor = ClipperIndigoSoft,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp),
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(StudioWhite),
                ) {
                    if (!AdMobManager.isTestRuntime()) {
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    activeWebView = this
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                    settings.apply {
                                        javaScriptEnabled = true
                                        domStorageEnabled = true
                                        loadsImagesAutomatically = true
                                        javaScriptCanOpenWindowsAutomatically = false
                                        setSupportMultipleWindows(false)
                                        useWideViewPort = true
                                        loadWithOverviewMode = true
                                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                        cacheMode = WebSettings.LOAD_DEFAULT
                                    }
                                    runCatching {
                                        CookieManager.getInstance().setAcceptCookie(true)
                                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                    }
                                    webChromeClient = object : WebChromeClient() {
                                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                            loadProgress = newProgress
                                            isPageLoading = newProgress < 100
                                        }
                                    }
                                    webViewClient = object : WebViewClient() {
                                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                            isPageLoading = true
                                            if (!url.isNullOrBlank()) {
                                                currentUrl = url
                                            }
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            isPageLoading = false
                                            loadProgress = 100
                                            if (!url.isNullOrBlank()) {
                                                currentUrl = url
                                            }
                                        }

                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                        ): Boolean {
                                            val targetUri = request?.url ?: return false
                                            val scheme = targetUri.scheme?.lowercase().orEmpty()
                                            return if (scheme == "http" || scheme == "https") {
                                                currentUrl = targetUri.toString()
                                                false
                                            } else {
                                                runCatching {
                                                    ctx.startActivity(
                                                        Intent(Intent.ACTION_VIEW, targetUri)
                                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                                    )
                                                }
                                                true
                                            }
                                        }
                                    }
                                    loadUrl(adUrl)
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Smart Link Ad: $adUrl",
                                style = MaterialTheme.typography.bodyMedium,
                                color = InkSlate,
                            )
                        }
                    }
                }
            }
        }
    }
}
