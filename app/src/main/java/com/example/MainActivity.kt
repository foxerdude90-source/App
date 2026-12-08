package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.core.ads.AdMobManager
import com.example.core.deeplink.AppLinkParser
import com.example.core.deeplink.AppLinkPayload
import com.example.ui.ClipperApp
import com.example.ui.theme.ClipperTheme

class MainActivity : ComponentActivity() {

    private var pendingDeepLink by mutableStateOf<AppLinkPayload?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        pendingDeepLink = AppLinkParser.parse(intent)
        AdMobManager.requestConsentAndInitialize(this)
        setContent {
            ClipperTheme {
                ClipperApp(
                    incomingDeepLink = pendingDeepLink,
                    onDeepLinkConsumed = { pendingDeepLink = null },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        AdMobManager.onActivityResumed(this)
    }

    override fun onPause() {
        AdMobManager.onActivityPaused(this)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        AppLinkParser.parse(intent)?.let { payload ->
            pendingDeepLink = payload
        }
    }
}
