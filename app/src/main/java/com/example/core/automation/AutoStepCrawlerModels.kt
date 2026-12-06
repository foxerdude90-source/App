package com.example.core.automation

enum class AutomationRunStatus(val label: String) {
    IDLE("Ready"),
    LOADING("Opening Page"),
    CRAWLING("Auto-Crawling"),
    WAITING_TIMER("Waiting Timer"),
    PAUSED_CAPTCHA("Captcha Tap Needed"),
    COMPLETED("Content Unlocked"),
    STOPPED("Stopped"),
    FAILED("Failed"),
}

enum class WallStepKind(val badge: String) {
    PAGE_LOADED("LOAD"),
    OVERLAY_CLEARED("AD CLEAR"),
    SCROLL_REVEAL("SCROLL"),
    TIMER_WAIT("TIMER"),
    BUTTON_CLICKED("CLICK"),
    FORM_SUBMITTED("FORM"),
    STEP_VERIFIED("VERIFIED"),
    REDIRECT_HOP("REDIRECT"),
    CAPTCHA_PAUSE("CAPTCHA"),
    DOWNLOAD_CAPTURED("DOWNLOAD"),
    CODE_UNLOCKED("CODE"),
    DESTINATION_UNLOCKED("UNLOCKED"),
    ERROR("ERROR"),
}

enum class UnlockedContentKind(val label: String) {
    DIRECT_DOWNLOAD("Direct Download Unlocked"),
    UNLOCKED_CODE_OR_KEY("Unlocked Code / Key Captured"),
    FINAL_DESTINATION_URL("Final Destination Unlocked"),
    EXTRACTED_LINKS("Target Link Captured"),
}

data class KeywordWeightRule(
    val keyword: String,
    val weight: Int,
)

data class AutoStepConfig(
    val maxSteps: Int = 20,
    val maxDurationSec: Int = 180,
    val blockAdsAndPopups: Boolean = true,
    val humanPacedTimers: Boolean = true,
    val turboTimerBoost: Boolean = false,
    val autoScrollPages: Boolean = true,
    val preferDesktopAgent: Boolean = false,
    val customKeywordWeights: List<KeywordWeightRule> = emptyList(),
    val useLocalOllama: Boolean = false,
    val ollamaEndpoint: String = "http://127.0.0.1:11434",
    val ollamaModel: String = "qwen2.5:0.5b",
)

data class DomCandidateAction(
    val index: Int,
    val fingerprint: String,
    val tag: String,
    val label: String,
    val href: String,
    val elementId: String = "",
    val className: String = "",
    val isFormSubmit: Boolean = false,
    val isDisabled: Boolean = false,
    val isVisible: Boolean = true,
    val isInAdContainer: Boolean = false,
    val isExternalHost: Boolean = false,
    val isBlockedAdHost: Boolean = false,
    val rectArea: Int = 0,
    val viewportY: Int = 0,
)

data class RevealedSnippet(
    val kind: String,
    val content: String,
    val sourceHint: String = "",
)

data class DomObservation(
    val currentUrl: String,
    val pageTitle: String = "",
    val readyState: String = "complete",
    val stepBadgeText: String = "",
    val countdownSeconds: Int? = null,
    val hasCaptchaChallenge: Boolean = false,
    val captchaProvider: String = "",
    val overlaysRemovedNow: Int = 0,
    val scrollY: Int = 0,
    val maxScrollY: Int = 0,
    val domSignature: String = "",
    val candidates: List<DomCandidateAction> = emptyList(),
    val downloadLinks: List<String> = emptyList(),
    val xhrCapturedUrls: List<String> = emptyList(),
    val revealedSnippets: List<RevealedSnippet> = emptyList(),
    val visibleBodySample: String = "",
)

data class AutomationStepLog(
    val id: String,
    val stepNumber: Int,
    val timestampMs: Long,
    val url: String,
    val kind: WallStepKind,
    val title: String,
    val detail: String,
    val verifiedProgress: Boolean = false,
)

data class UnlockedContentResult(
    val kind: UnlockedContentKind,
    val primaryUrl: String,
    val pageTitle: String,
    val downloadUrls: List<String> = emptyList(),
    val revealedSnippets: List<RevealedSnippet> = emptyList(),
    val xhrDiscoveredUrls: List<String> = emptyList(),
    val cleanSummary: String = "",
    val stepsAutomated: Int = 0,
    val adsBlockedCount: Int = 0,
    val overlaysClearedCount: Int = 0,
    val elapsedMs: Long = 0L,
)

data class StepVerificationOutcome(
    val progressed: Boolean,
    val reason: String,
)

sealed interface AutoStepDecision {
    data class WaitForTimer(val seconds: Int, val reason: String) : AutoStepDecision
    data class ScrollToReveal(val targetScrollY: Int, val reason: String) : AutoStepDecision
    data class ClickCandidate(val candidate: DomCandidateAction, val score: Int, val reason: String) : AutoStepDecision
    data class PauseForCaptcha(val provider: String, val reason: String) : AutoStepDecision
    data class CompleteUnlock(
        val kind: UnlockedContentKind,
        val primaryUrl: String,
        val downloadUrls: List<String>,
        val snippets: List<RevealedSnippet>,
        val reason: String,
    ) : AutoStepDecision
    data class IdleWait(val reason: String) : AutoStepDecision
}
