package com.example.core.ads

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardedAd
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardedAdEventCallback
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thread-safe manager for Google Mobile Ads Next-Gen SDK + UMP Privacy Consent.
 *
 * - Runs UMP consent checks first so EEA/UK GDPR and US state privacy rules are satisfied.
 * - Initializes GMA Next-Gen SDK strictly on a background thread (`Dispatchers.IO`) once per process.
 * - Preloads and reloads Rewarded Ads cleanly with exponential backoff and safe fallback.
 * - Dispatches all UI callbacks back onto the Android Main thread.
 * - Gracefully no-ops inside Robolectric JVM unit tests.
 */
object AdMobManager {
    private const val TAG = "ClipperAds"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val consentFlowStarted = AtomicBoolean(false)
    private val sdkInitStarted = AtomicBoolean(false)
    private val isLoadingRewarded = AtomicBoolean(false)

    private val _isSdkInitialized = MutableStateFlow(false)
    val isSdkInitialized: StateFlow<Boolean> = _isSdkInitialized.asStateFlow()

    @Volatile
    private var preloadedRewardedAd: RewardedAd? = null

    @Volatile
    private var rewardedRetryAttempt: Int = 0

    @Volatile
    private var appContextRef: Context? = null

    fun isTestRuntime(): Boolean {
        val fp = Build.FINGERPRINT ?: ""
        return fp.equals("robolectric", ignoreCase = true)
    }

    /**
     * Entry point called from MainActivity.onCreate().
     * Requests UMP consent (only displays a consent form if required by user region) and then
     * initializes the GMA Next-Gen SDK on a background thread.
     */
    fun requestConsentAndInitialize(activity: Activity) {
        if (isTestRuntime()) return
        appContextRef = activity.applicationContext

        if (_isSdkInitialized.value) {
            preloadRewardedAd()
            return
        }

        if (!consentFlowStarted.compareAndSet(false, true)) {
            return
        }

        val consentParams = ConsentRequestParameters.Builder()
            .setTagForUnderAgeOfConsent(false)
            .build()

        runCatching {
            val consentInfo = UserMessagingPlatform.getConsentInformation(activity)
            consentInfo.requestConsentInfoUpdate(
                activity,
                consentParams,
                {
                    if (activity.isFinishing || activity.isDestroyed) {
                        if (consentInfo.canRequestAds()) {
                            initializeMobileAdsSdk(activity.applicationContext)
                        }
                        return@requestConsentInfoUpdate
                    }
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                        if (formError != null) {
                            Log.w(TAG, "UMP consent form warning: ${formError.message}")
                        }
                        if (consentInfo.canRequestAds()) {
                            initializeMobileAdsSdk(activity.applicationContext)
                        } else {
                            consentFlowStarted.set(false)
                        }
                    }
                },
                { requestError ->
                    Log.w(TAG, "UMP consent info update warning: ${requestError.message}")
                    if (consentInfo.canRequestAds()) {
                        initializeMobileAdsSdk(activity.applicationContext)
                    } else {
                        // Outside EEA or transient network error during consent check: allow retry later
                        consentFlowStarted.set(false)
                    }
                },
            )

            // If user already consented in a previous session, start initializing immediately in parallel
            if (consentInfo.canRequestAds()) {
                initializeMobileAdsSdk(activity.applicationContext)
            }
        }.onFailure { err ->
            Log.w(TAG, "UMP initialization skipped: ${err.message}")
            initializeMobileAdsSdk(activity.applicationContext)
        }
    }

    private fun initializeMobileAdsSdk(appContext: Context) {
        if (isTestRuntime()) return
        if (!sdkInitStarted.compareAndSet(false, true)) return

        scope.launch {
            runCatching {
                MobileAds.initialize(
                    appContext,
                    InitializationConfig.Builder(AdMobConfig.APP_ID).build(),
                ) { _ ->
                    _isSdkInitialized.value = true
                    preloadRewardedAd()
                }
            }.onFailure { err ->
                Log.w(TAG, "MobileAds.initialize failed: ${err.message}")
                sdkInitStarted.set(false)
            }
        }
    }

    fun isRewardedAdReady(): Boolean = preloadedRewardedAd != null

    /**
     * Silently preloads the next Rewarded Ad in the background so it is ready when needed.
     */
    fun preloadRewardedAd() {
        if (isTestRuntime()) return
        if (!_isSdkInitialized.value) return
        if (preloadedRewardedAd != null) return
        if (!isLoadingRewarded.compareAndSet(false, true)) return

        runCatching {
            val request = AdRequest.Builder(AdMobConfig.rewardedAdUnitId()).build()
            RewardedAd.load(
                request,
                object : AdLoadCallback<RewardedAd> {
                    override fun onAdLoaded(ad: RewardedAd) {
                        preloadedRewardedAd = ad
                        rewardedRetryAttempt = 0
                        isLoadingRewarded.set(false)
                    }

                    override fun onAdFailedToLoad(adError: LoadAdError) {
                        Log.w(TAG, "Rewarded ad failed to load (${adError.code}): ${adError.message}")
                        preloadedRewardedAd = null
                        isLoadingRewarded.set(false)
                        scheduleRewardedReloadWithBackoff()
                    }
                },
            )
        }.onFailure { err ->
            Log.w(TAG, "RewardedAd.load exception: ${err.message}")
            isLoadingRewarded.set(false)
        }
    }

    private fun scheduleRewardedReloadWithBackoff() {
        val attempt = (++rewardedRetryAttempt).coerceAtMost(4)
        val delayMs = (15_000L shl (attempt - 1)).coerceAtMost(120_000L)
        scope.launch {
            delay(delayMs)
            preloadRewardedAd()
        }
    }

    /**
     * Displays the preloaded Rewarded Ad if available.
     *
     * All callbacks ([onRewardEarned], [onClosedWithoutReward], [onUnavailable]) are guaranteed
     * to execute on the Android Main thread and at most once per call.
     */
    fun showRewardedAd(
        activity: Activity,
        onRewardEarned: () -> Unit,
        onClosedWithoutReward: () -> Unit,
        onUnavailable: () -> Unit,
    ) {
        if (isTestRuntime() || activity.isFinishing || activity.isDestroyed) {
            runOnMain(onUnavailable)
            return
        }

        val ad = preloadedRewardedAd
        if (ad == null) {
            preloadRewardedAd()
            runOnMain(onUnavailable)
            return
        }

        // Consume this instance immediately so it can never be shown twice
        preloadedRewardedAd = null
        val rewardEarned = AtomicBoolean(false)
        val settled = AtomicBoolean(false)

        ad.adEventCallback = object : RewardedAdEventCallback {
            override fun onAdDismissedFullScreenContent() {
                preloadRewardedAd()
                if (settled.compareAndSet(false, true)) {
                    if (rewardEarned.get()) {
                        runOnMain(onRewardEarned)
                    } else {
                        runOnMain(onClosedWithoutReward)
                    }
                }
            }

            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                Log.w(TAG, "Rewarded ad failed to show: ${fullScreenContentError.message}")
                preloadRewardedAd()
                if (settled.compareAndSet(false, true)) {
                    runOnMain(onUnavailable)
                }
            }
        }

        runOnMain {
            runCatching {
                ad.show(activity) { _ ->
                    rewardEarned.set(true)
                }
            }.onFailure { err ->
                Log.w(TAG, "RewardedAd.show exception: ${err.message}")
                preloadRewardedAd()
                if (settled.compareAndSet(false, true)) {
                    onUnavailable()
                }
            }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
