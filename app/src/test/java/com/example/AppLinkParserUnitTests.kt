package com.example

import android.content.Intent
import android.net.Uri
import com.example.core.deeplink.AppLinkParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppLinkParserUnitTests {

    @Test
    fun applicationId_isCleanBrandedPackageWithoutAistudio() {
        assertEquals("com.clipper.videodownloader", BuildConfig.APPLICATION_ID)
        assertFalse(BuildConfig.APPLICATION_ID.contains("aistudio", ignoreCase = true))
    }

    @Test
    fun parse_acceptsVerifiedSubdomainAndClipperCustomScheme() {
        val webIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://videodownloader.docscraftpro.online/"),
        )
        val webPayload = AppLinkParser.parse(webIntent)
        assertNotNull(webPayload)
        assertNull(webPayload!!.prefillUrl)

        val webWithUrl = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://videodownloader.docscraftpro.online/?url=https%3A%2F%2Fexample.com%2Fwatch%3Fv%3D123"),
        )
        val prefillPayload = AppLinkParser.parse(webWithUrl)
        assertNotNull(prefillPayload)
        assertEquals("https://example.com/watch?v=123", prefillPayload!!.prefillUrl)

        val customIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("clipper://open?url=https%3A%2F%2Fexample.org%2Fclip.mp4"),
        )
        val customPayload = AppLinkParser.parse(customIntent)
        assertNotNull(customPayload)
        assertEquals("https://example.org/clip.mp4", customPayload!!.prefillUrl)
    }

    @Test
    fun parse_rejectsUntrustedHostsUnsafeSchemesAndNonViewIntents() {
        assertNull(AppLinkParser.parse(Intent(Intent.ACTION_VIEW, Uri.parse("https://evil.example.com/"))))
        assertNull(AppLinkParser.parse(Intent(Intent.ACTION_VIEW, Uri.parse("javascript:alert(1)"))))
        assertNull(AppLinkParser.parse(Intent(Intent.ACTION_VIEW, Uri.parse("file:///etc/passwd"))))
        assertNull(AppLinkParser.parse(Intent(Intent.ACTION_MAIN, Uri.parse("https://videodownloader.docscraftpro.online/"))))

        // Unsafe ?url= parameter must be dropped while keeping the valid app launch
        val injectedParamIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://videodownloader.docscraftpro.online/?url=javascript%3Aalert(1)"),
        )
        val sanitized = AppLinkParser.parse(injectedParamIntent)
        assertNotNull(sanitized)
        assertNull(sanitized!!.prefillUrl)
    }
}
