package com.example

import com.example.core.automation.AutoStepConfig
import com.example.core.automation.AutoStepCrawlerEngine
import com.example.core.automation.AutoStepCrawlerJs
import com.example.core.automation.AutoStepDecision
import com.example.core.automation.DomCandidateAction
import com.example.core.automation.DomObservation
import com.example.core.automation.RevealedSnippet
import com.example.core.automation.UnlockedContentKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AutoStepCrawlerUnitTests {

    @Test
    fun normalizeSafeHttpUrl_allowsHttpHttpsAndBlocksUnsafeSchemes() {
        assertEquals("https://example.com/step1", AutoStepCrawlerEngine.normalizeSafeHttpUrl("example.com/step1"))
        assertEquals("http://test.org/go", AutoStepCrawlerEngine.normalizeSafeHttpUrl("http://test.org/go"))
        assertNull(AutoStepCrawlerEngine.normalizeSafeHttpUrl("javascript:alert(1)"))
        assertNull(AutoStepCrawlerEngine.normalizeSafeHttpUrl("file:///etc/passwd"))
        assertNull(AutoStepCrawlerEngine.normalizeSafeHttpUrl("content://media/external/images/1"))
        assertNull(AutoStepCrawlerEngine.normalizeSafeHttpUrl("intent://evil#Intent;end"))
        assertNull(AutoStepCrawlerEngine.normalizeSafeHttpUrl("   "))
    }

    @Test
    fun scoreCandidate_prefersRealProgressionButtonOverAdDecoysAndHoneypots() {
        val pageUrl = "https://wall.shortlink.example/step1"
        val adDecoy = DomCandidateAction(
            index = 0,
            fingerprint = "a|ad1|download now|https://cdn.propellerads.com/go",
            tag = "a",
            label = "Download Now",
            href = "https://cdn.propellerads.com/go",
            isInAdContainer = false,
            isExternalHost = true,
            isBlockedAdHost = true,
            rectArea = 24000,
        )
        val hiddenHoneypot = DomCandidateAction(
            index = 1,
            fingerprint = "a|hp|get link|",
            tag = "a",
            label = "Get Link",
            href = "",
            isVisible = true,
            rectArea = 4, // 2x2 invisible pixel honeypot
        )
        val spamBanner = DomCandidateAction(
            index = 2,
            fingerprint = "a|sp|install app|https://spam.biz/app",
            tag = "a",
            label = "Install App",
            href = "https://spam.biz/app",
            isExternalHost = true,
            rectArea = 15000,
        )
        val realVerifyButton = DomCandidateAction(
            index = 3,
            fingerprint = "button|verify-btn|click here to continue|",
            tag = "button",
            label = "Click Here to Continue",
            href = "",
            elementId = "verify-btn",
            isFormSubmit = true,
            isExternalHost = false,
            rectArea = 12000,
        )

        assertEquals(Int.MIN_VALUE, AutoStepCrawlerEngine.scoreCandidate(adDecoy, pageUrl, emptyMap()))
        assertEquals(Int.MIN_VALUE, AutoStepCrawlerEngine.scoreCandidate(hiddenHoneypot, pageUrl, emptyMap()))
        assertEquals(Int.MIN_VALUE, AutoStepCrawlerEngine.scoreCandidate(spamBanner, pageUrl, emptyMap()))

        val realScore = AutoStepCrawlerEngine.scoreCandidate(realVerifyButton, pageUrl, emptyMap())
        assertTrue("Expected high score for real verify button, got $realScore", realScore >= 100)

        // Repeatedly clicked element is blocked from infinite looping after 2 clicks
        val blockedAfterLoops = AutoStepCrawlerEngine.scoreCandidate(
            realVerifyButton,
            pageUrl,
            mapOf(realVerifyButton.fingerprint to 2),
        )
        assertEquals(Int.MIN_VALUE, blockedAfterLoops)
    }

    @Test
    fun chooseNextDecision_waitsOutCountdownTimerBeforeClicking() {
        val obs = DomObservation(
            currentUrl = "https://receb.net/lv-verify?id=abc123",
            pageTitle = "Step 1 of 3 - Please wait",
            stepBadgeText = "Step 1 of 3",
            countdownSeconds = 7,
            candidates = listOf(
                DomCandidateAction(
                    index = 0,
                    fingerprint = "button|btn|continue|",
                    tag = "button",
                    label = "Continue",
                    href = "",
                    isFormSubmit = true,
                    rectArea = 9000,
                ),
            ),
        )
        val decision = AutoStepCrawlerEngine.chooseNextDecision(
            observation = obs,
            originUrl = "https://receb.net/lv-verify?id=abc123",
            stepsCompleted = 0,
            clickHistory = emptyMap(),
            scrollAttemptsOnUrl = 0,
            config = AutoStepConfig(humanPacedTimers = true, turboTimerBoost = false),
        )
        assertTrue(decision is AutoStepDecision.WaitForTimer)
        assertEquals(7, (decision as AutoStepDecision.WaitForTimer).seconds)
    }

    @Test
    fun chooseNextDecision_pausesCleanlyForCaptchaChallenge() {
        val obs = DomObservation(
            currentUrl = "https://ouo.io/abc123",
            pageTitle = "Human Verification",
            hasCaptchaChallenge = true,
            captchaProvider = "reCAPTCHA",
            candidates = emptyList(),
        )
        val decision = AutoStepCrawlerEngine.chooseNextDecision(
            observation = obs,
            originUrl = "https://ouo.io/abc123",
            stepsCompleted = 1,
            clickHistory = emptyMap(),
            scrollAttemptsOnUrl = 0,
            config = AutoStepConfig(),
        )
        assertTrue(decision is AutoStepDecision.PauseForCaptcha)
        assertEquals("reCAPTCHA", (decision as AutoStepDecision.PauseForCaptcha).provider)
    }

    @Test
    fun chooseNextDecision_scrollsLongRantPageWhenNoButtonVisibleYet() {
        val obs = DomObservation(
            currentUrl = "https://rantwall.example/article-step-2",
            pageTitle = "Step 2 of 3 - Scroll down to verify",
            stepBadgeText = "Step 2 of 3",
            scrollY = 0,
            maxScrollY = 3200,
            candidates = emptyList(),
        )
        val decision = AutoStepCrawlerEngine.chooseNextDecision(
            observation = obs,
            originUrl = "https://rantwall.example/article-step-1",
            stepsCompleted = 1,
            clickHistory = emptyMap(),
            scrollAttemptsOnUrl = 0,
            config = AutoStepConfig(autoScrollPages = true),
        )
        assertTrue(decision is AutoStepDecision.ScrollToReveal)
        assertTrue((decision as AutoStepDecision.ScrollToReveal).targetScrollY > 0)
    }

    @Test
    fun chooseNextDecision_completesWhenUnlockedCodeOrDirectDownloadAppears() {
        val codeObs = DomObservation(
            currentUrl = "https://unlocked-paste.example/final",
            pageTitle = "Your Unlocked Script",
            revealedSnippets = listOf(
                RevealedSnippet(kind = "code", content = "KEY-9942-ABCD-7710-UNLOCKED", sourceHint = "textarea#key"),
            ),
            visibleBodySample = "Copy your license key below.",
        )
        val codeDecision = AutoStepCrawlerEngine.chooseNextDecision(
            observation = codeObs,
            originUrl = "https://linkvertise.com/12345/script",
            stepsCompleted = 3,
            clickHistory = emptyMap(),
            scrollAttemptsOnUrl = 0,
            config = AutoStepConfig(),
        )
        assertTrue(codeDecision is AutoStepDecision.CompleteUnlock)
        assertEquals(UnlockedContentKind.UNLOCKED_CODE_OR_KEY, (codeDecision as AutoStepDecision.CompleteUnlock).kind)
        assertEquals("KEY-9942-ABCD-7710-UNLOCKED", codeDecision.snippets.first().content)

        val dlObs = DomObservation(
            currentUrl = "https://cdn.fileserver.example/release/modpack_v4.zip",
            pageTitle = "Download",
        )
        val dlDecision = AutoStepCrawlerEngine.chooseNextDecision(
            observation = dlObs,
            originUrl = "https://shrinkme.io/mod4",
            stepsCompleted = 2,
            clickHistory = emptyMap(),
            scrollAttemptsOnUrl = 0,
            config = AutoStepConfig(),
        )
        assertTrue(dlDecision is AutoStepDecision.CompleteUnlock)
        assertEquals(UnlockedContentKind.DIRECT_DOWNLOAD, (dlDecision as AutoStepDecision.CompleteUnlock).kind)
    }

    @Test
    fun verifyStepProgression_detectsUrlStepBadgeAndDomTransitions() {
        val step1 = DomObservation(
            currentUrl = "https://locker.example/step?n=1",
            stepBadgeText = "Step 1 of 3",
            domSignature = "3:Continue|Home",
        )
        val step2 = DomObservation(
            currentUrl = "https://locker.example/step?n=1",
            stepBadgeText = "Step 2 of 3",
            domSignature = "4:Verify|Home",
        )
        val outcome = AutoStepCrawlerEngine.verifyStepProgression(step1, step2)
        assertTrue(outcome.progressed)
        assertTrue(outcome.reason.contains("Step 1 of 3 -> Step 2 of 3"))

        val same = AutoStepCrawlerEngine.verifyStepProgression(step2, step2)
        assertFalse(same.progressed)
    }

    @Test
    fun parseObservationJson_parsesDoubleEncodedWebViewEvaluateResult() {
        val rawInner = """{"url":"https://locker.example/s2","title":"Step 2","readyState":"complete","stepBadge":"Step 2 of 3","countdown":5,"captcha":false,"captchaProvider":"","overlaysRemoved":2,"scrollY":400,"maxScrollY":1800,"domSig":"2:Verify","candidates":[{"idx":0,"fp":"button|v1|verify|","tag":"button","label":"Verify","href":"","id":"v1","cls":"btn","submit":true,"disabled":false,"visible":true,"inAd":false,"ext":false,"area":8000,"vy":300}],"downloads":["https://mediafire.com/file/abc/archive.zip"],"xhrUrls":["https://pixeldrain.com/u/xyz999"],"snippets":[{"kind":"key","content":"UNLOCK-7788-9900","hint":"code"}],"bodySample":"Step 2 of 3 please wait 5 seconds"}"""
        val doubleEncoded = org.json.JSONObject.quote(rawInner)
        val parsed = AutoStepCrawlerEngine.parseObservationJson(doubleEncoded)

        assertNotNull(parsed)
        assertEquals("https://locker.example/s2", parsed!!.currentUrl)
        assertEquals("Step 2 of 3", parsed.stepBadgeText)
        assertEquals(5, parsed.countdownSeconds)
        assertEquals(2, parsed.overlaysRemovedNow)
        assertEquals(1, parsed.candidates.size)
        assertEquals("Verify", parsed.candidates.first().label)
        assertEquals("https://mediafire.com/file/abc/archive.zip", parsed.downloadLinks.first())
        assertEquals("UNLOCK-7788-9900", parsed.revealedSnippets.first().content)

        // Verify JS generator clamps negative indices safely
        assertTrue(AutoStepCrawlerJs.buildClickCandidateJs(-5).contains("data-clipper-idx=\"0\""))
        assertTrue(AutoStepCrawlerJs.buildScrollJs(999_999).contains("200000"))
    }

    @Test
    fun scoreCandidate_appliesCustomKeywordWeightsBoostAndNegativeBlocks() {
        val pageUrl = "https://customwall.example/step1"
        val customBtn = DomCandidateAction(
            index = 0,
            fingerprint = "div|x|lanjut step|",
            tag = "div",
            label = "Lanjut Step",
            href = "",
            rectArea = 8000,
        )
        val decoyContinue = DomCandidateAction(
            index = 1,
            fingerprint = "a|y|sponsored continue|https://customwall.example/next",
            tag = "a",
            label = "Sponsored Continue",
            href = "https://customwall.example/next",
            rectArea = 9000,
        )
        val rules = listOf(
            com.example.core.automation.KeywordWeightRule("lanjut step", 120),
            com.example.core.automation.KeywordWeightRule("sponsored continue", -150),
        )

        val boosted = AutoStepCrawlerEngine.scoreCandidate(customBtn, pageUrl, emptyMap(), customWeights = rules)
        val blocked = AutoStepCrawlerEngine.scoreCandidate(decoyContinue, pageUrl, emptyMap(), customWeights = rules)
        assertTrue("Expected positive custom weight to boost custom button above 120, got $boosted", boosted >= 120)
        assertEquals(Int.MIN_VALUE, blocked)
    }

    @Test
    fun localOllamaClient_enforcesLocalEndpointsAndParsesTagsAndCrawlerDecisions() {
        assertTrue(com.example.core.llm.LocalOllamaClient.isAllowedLocalEndpoint("http://127.0.0.1:11434"))
        assertTrue(com.example.core.llm.LocalOllamaClient.isAllowedLocalEndpoint("http://localhost:11434"))
        assertTrue(com.example.core.llm.LocalOllamaClient.isAllowedLocalEndpoint("http://192.168.1.42:11434"))
        assertFalse(com.example.core.llm.LocalOllamaClient.isAllowedLocalEndpoint("https://api.evil.com"))
        assertFalse(com.example.core.llm.LocalOllamaClient.isAllowedLocalEndpoint("file:///etc/passwd"))

        val models = com.example.core.llm.LocalOllamaClient.parseTagsModels(
            """{"models":[{"name":"qwen2.5:0.5b","size":397000000},{"name":"llama3.2:1b","size":1300000000}]}""",
        )
        assertEquals(2, models.size)
        assertEquals("qwen2.5:0.5b", models[0].name)

        val decision = com.example.core.llm.LocalOllamaClient.parseOllamaCrawlerDecision(
            """```json
                {"action":"click","candidateIndex":4,"reason":"Dual tap unlock button"}
            ```""".trimIndent(),
        )
        assertNotNull(decision)
        assertEquals("click", decision!!.action)
        assertEquals(4, decision.candidateIndex)
        assertEquals("Dual tap unlock button", decision.reason)

        assertNull(com.example.core.llm.LocalOllamaClient.parseOllamaCrawlerDecision("""{"action":"exec_shell"}"""))
    }
}
