package com.example.core.ads

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.BuildConfig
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
import com.startapp.sdk.adsbase.Ad
import com.startapp.sdk.adsbase.AutoInterstitialPreferences
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.StartAppSDK
import com.startapp.sdk.adsbase.adlisteners.AdDisplayListener
import com.startapp.sdk.adsbase.adlisteners.AdEventListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thread-safe dual-network manager for Google Mobile Ads Next-Gen SDK + Start.io (`210676642`) + Privacy Consent.
 *
 * - Separates `_isSdkInitialized` (strictly for Google Mobile Ads Next-Gen SDK completion) from
 *   `_isStartIoInitialized` so `AdView` / `AdSize` is never invoked before `MobileAds.initialize` finishes.
 * - Manages a bottom-anchored privacy consent popup state (`showPrivacyConsentPopup`) instead of Start.io's
 *   top-of-screen native dialog.
 * - Preloads and reloads Rewarded Ads across both AdMob and Start.io Rewarded Video with automatic waterfall fallback.
 */
object AdMobManager {
    private const val TAG = "ClipperAds"
    private const val PRIVACY_PREFS_NAME = "clipper_ad_privacy_prefs"
    private const val KEY_PAS_ANSWERED = "startio_pas_consent_answered"
    private const val KEY_PAS_GRANTED = "startio_pas_consent_granted"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val consentFlowStarted = AtomicBoolean(false)
    private val sdkInitStarted = AtomicBoolean(false)
    private val startIoInitStarted = AtomicBoolean(false)
    private val isLoadingRewarded = AtomicBoolean(false)
    private val isLoadingStartIoRewarded = AtomicBoolean(false)

    private val _isSdkInitialized = MutableStateFlow(false)
    val isSdkInitialized: StateFlow<Boolean> = _isSdkInitialized.asStateFlow()

    private val _isStartIoInitialized = MutableStateFlow(false)
    val isStartIoInitialized: StateFlow<Boolean> = _isStartIoInitialized.asStateFlow()

    private val _showPrivacyConsentPopup = MutableStateFlow(false)
    val showPrivacyConsentPopup: StateFlow<Boolean> = _showPrivacyConsentPopup.asStateFlow()

    @Volatile
    private var preloadedRewardedAd: RewardedAd? = null

    @Volatile
    private var preloadedStartIoRewardedAd: StartAppAd? = null

    @Volatile
    private var isStartIoRewardedReady: Boolean = false

    @Volatile
    private var rewardedRetryAttempt: Int = 0

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var activityRef: WeakReference<Activity>? = null

    fun isTestRuntime(): Boolean {
        val fp = Build.FINGERPRINT ?: ""
        return fp.equals("robolectric", ignoreCase = true)
    }

    /**
     * Records the user's choice from the bottom-anchored privacy consent sheet and forwards
     * the GDPR/PAS flag to Start.io (`StartAppSDK.setUserConsent`).
     */
    fun submitPrivacyConsent(context: Context, agreed: Boolean) {
        val appContext = context.applicationContext
        runCatching {
            appContext.getSharedPreferences(PRIVACY_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_PAS_ANSWERED, true)
                .putBoolean(KEY_PAS_GRANTED, agreed)
                .apply()
        }
        _showPrivacyConsentPopup.value = false
        updateStartIoUserConsent(appContext, agreed)
    }

    /**
     * Entry point called from MainActivity.onCreate().
     * Configures Start.io SDK (`210676642`) with GDPR/CCPA flags and requests UMP consent for Google Mobile Ads.
     */
    fun requestConsentAndInitialize(activity: Activity) {
        if (isTestRuntime()) return
        appContextRef = activity.applicationContext
        activityRef = WeakReference(activity)

        val prefs = runCatching {
            activity.applicationContext.getSharedPreferences(PRIVACY_PREFS_NAME, Context.MODE_PRIVATE)
        }.getOrNull()
        val hasAnsweredPas = prefs?.getBoolean(KEY_PAS_ANSWERED, false) ?: false
        val savedPasGranted = prefs?.getBoolean(KEY_PAS_GRANTED, true) ?: true

        if (!hasAnsweredPas) {
            _showPrivacyConsentPopup.value = true
        }

        // Initialize Start.io (StartApp) In-App SDK on main thread
        initializeStartIoSdk(activity.applicationContext, personalizedConsent = savedPasGranted)

        if (_isSdkInitialized.value) {
            preloadRewardedAd()
            preloadStartIoRewardedAd()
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
                        val canRequest = consentInfo.canRequestAds()
                        if (canRequest) {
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
                        consentFlowStarted.set(false)
                    }
                },
            )

            if (consentInfo.canRequestAds()) {
                initializeMobileAdsSdk(activity.applicationContext)
            }
        }.onFailure { err ->
            Log.w(TAG, "UMP initialization skipped: ${err.message}")
            initializeMobileAdsSdk(activity.applicationContext)
        }
    }

    /**
     * Initializes Start.io In-App Ads SDK (`210676642`):
     * - Disables intrusive auto-splash and return ads so Clipper's startup flow is never hijacked.
     * - Enables Start.io test ads automatically in Debug builds (`StartAppSDK.setTestAdsEnabled(BuildConfig.DEBUG)`).
     * - Configures GDPR PAS consent and CCPA `IABUSPrivacy_String` ("1YNN").
     * - NOTE: Never sets `_isSdkInitialized` here — `_isSdkInitialized` belongs strictly to Google Mobile Ads!
     */
    private fun initializeStartIoSdk(appContext: Context, personalizedConsent: Boolean) {
        if (isTestRuntime()) return
        if (!startIoInitStarted.compareAndSet(false, true)) return

        runOnMain {
            runCatching {
                StartAppAd.disableSplash()
                StartAppAd.disableAutoInterstitial()
                StartAppSDK.setTestAdsEnabled(BuildConfig.DEBUG)
                updateStartIoUserConsent(appContext, personalizedConsent)
                StartAppSDK.getExtras(appContext)
                    .edit()
                    .putString("IABUSPrivacy_String", AdMobConfig.STARTIO_US_PRIVACY_STRING)
                    .apply()
                StartAppAd.setAutoInterstitialPreferences(
                    AutoInterstitialPreferences()
                        .setSecondsBetweenAds(120)
                        .setActivitiesBetweenAds(4),
                )
                _isStartIoInitialized.value = true
                preloadStartIoRewardedAd()
            }.onFailure { err ->
                Log.w(TAG, "Start.io SDK init warning: ${err.message}")
                startIoInitStarted.set(false)
            }
        }
    }

    private fun updateStartIoUserConsent(appContext: Context, granted: Boolean) {
        runCatching {
            StartAppSDK.setUserConsent(
                appContext,
                "pas",
                System.currentTimeMillis(),
                granted,
            )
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
                    runOnMain {
                        _isSdkInitialized.value = true
                        preloadRewardedAd()
                        preloadStartIoRewardedAd()
                    }
                }
            }.onFailure { err ->
                Log.w(TAG, "MobileAds.initialize failed: ${err.message}")
                sdkInitStarted.set(false)
            }
        }
    }

    fun isRewardedAdReady(): Boolean = preloadedRewardedAd != null || isStartIoRewardedReady

    /**
     * Silently preloads the next Google AdMob Rewarded Ad in the background once GMA SDK is initialized.
     */
    fun preloadRewardedAd() {
        if (isTestRuntime()) return
        preloadStartIoRewardedAd()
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
                        Log.w(TAG, "AdMob Rewarded ad failed to load (${adError.code}): ${adError.message}")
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

    /**
     * Silently preloads a Start.io Rewarded Video ad (`AdMode.REWARDED_VIDEO`) as primary fallback.
     */
    fun preloadStartIoRewardedAd() {
        if (isTestRuntime()) return
        val ctx = activityRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
            ?: appContextRef
            ?: return
        if (!_isStartIoInitialized.value) return
        if (isStartIoRewardedReady && preloadedStartIoRewardedAd != null) return
        if (!isLoadingStartIoRewarded.compareAndSet(false, true)) return

        runOnMain {
            runCatching {
                val startAppAd = StartAppAd(ctx)
                startAppAd.loadAd(
                    StartAppAd.AdMode.REWARDED_VIDEO,
                    object : AdEventListener {
                        override fun onReceiveAd(ad: Ad) {
                            preloadedStartIoRewardedAd = startAppAd
                            isStartIoRewardedReady = true
                            isLoadingStartIoRewarded.set(false)
                        }

                        override fun onFailedToReceiveAd(ad: Ad?) {
                            Log.w(TAG, "Start.io Rewarded video failed to load: ${ad?.errorMessage}")
                            preloadedStartIoRewardedAd = null
                            isStartIoRewardedReady = false
                            isLoadingStartIoRewarded.set(false)
                        }
                    },
                )
            }.onFailure { err ->
                Log.w(TAG, "Start.io preloadRewarded exception: ${err.message}")
                isLoadingStartIoRewarded.set(false)
            }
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
     * Displays a preloaded Rewarded Ad (Google AdMob first, falling back automatically to Start.io Rewarded Video).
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
        activityRef = WeakReference(activity)

        val admobAd = preloadedRewardedAd
        if (admobAd != null) {
            preloadedRewardedAd = null
            val rewardEarned = AtomicBoolean(false)
            val settled = AtomicBoolean(false)

            admobAd.adEventCallback = object : RewardedAdEventCallback {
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
                    Log.w(TAG, "AdMob Rewarded ad failed to show: ${fullScreenContentError.message}")
                    preloadRewardedAd()
                    if (settled.compareAndSet(false, true)) {
                        showStartIoRewardedFallback(activity, onRewardEarned, onClosedWithoutReward, onUnavailable)
                    }
                }
            }

            runOnMain {
                runCatching {
                    admobAd.show(activity) { _ ->
                        rewardEarned.set(true)
                    }
                }.onFailure { err ->
                    Log.w(TAG, "RewardedAd.show exception: ${err.message}")
                    preloadRewardedAd()
                    if (settled.compareAndSet(false, true)) {
                        showStartIoRewardedFallback(activity, onRewardEarned, onClosedWithoutReward, onUnavailable)
                    }
                }
            }
            return
        }

        showStartIoRewardedFallback(activity, onRewardEarned, onClosedWithoutReward, onUnavailable)
    }

    private fun showStartIoRewardedFallback(
        activity: Activity,
        onRewardEarned: () -> Unit,
        onClosedWithoutReward: () -> Unit,
        onUnavailable: () -> Unit,
    ) {
        val startIoAd = preloadedStartIoRewardedAd
        if (startIoAd == null || !isStartIoRewardedReady) {
            preloadRewardedAd()
            preloadStartIoRewardedAd()
            runOnMain(onUnavailable)
            return
        }

        preloadedStartIoRewardedAd = null
        isStartIoRewardedReady = false
        val rewardEarned = AtomicBoolean(false)
        val settled = AtomicBoolean(false)

        runOnMain {
            runCatching {
                startIoAd.setVideoListener {
                    rewardEarned.set(true)
                }
                val shown = startIoAd.showAd(object : AdDisplayListener {
                    override fun adHidden(ad: Ad?) {
                        preloadStartIoRewardedAd()
                        if (settled.compareAndSet(false, true)) {
                            if (rewardEarned.get()) {
                                runOnMain(onRewardEarned)
                            } else {
                                runOnMain(onClosedWithoutReward)
                            }
                        }
                    }

                    override fun adDisplayed(ad: Ad?) = Unit

                    override fun adClicked(ad: Ad?) = Unit

                    override fun adNotDisplayed(ad: Ad?) {
                        preloadStartIoRewardedAd()
                        if (settled.compareAndSet(false, true)) {
                            runOnMain(onUnavailable)
                        }
                    }
                })
                if (!shown && settled.compareAndSet(false, true)) {
                    preloadStartIoRewardedAd()
                    onUnavailable()
                }
            }.onFailure { err ->
                Log.w(TAG, "Start.io showAd exception: ${err.message}")
                preloadStartIoRewardedAd()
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
