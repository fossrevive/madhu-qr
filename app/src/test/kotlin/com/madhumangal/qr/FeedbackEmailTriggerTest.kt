/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import dev.madhu.contract.ScreenQrContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FeedbackEmailTriggerTest {

    @Test
    fun `uses single BuildConfig FEEDBACK_EMAIL variable across intents`() {
        val intent = FeedbackEmailTrigger.buildEmailIntent(
            category = FeedbackCategory.BUG,
            message = "QR bounding box clipped on tablet.",
            includeDeviceInfo = true,
        )
        assertEquals("android.intent.action.SENDTO", intent.action)
        val dataString = intent.dataString.orEmpty()
        assertTrue(dataString.startsWith("mailto:${BuildConfig.FEEDBACK_EMAIL}?"))
        assertTrue(dataString.contains("Bug%20Report"))
    }

    @Test
    fun `mailto uri builder preserves at-sign and encodes query parameters`() {
        val uriString = FeedbackEmailTrigger.buildMailtoUriString(
            subject = "Bug Report",
            body = "Line 1\nLine 2",
        )
        assertTrue(BuildConfig.FEEDBACK_EMAIL.contains("@"))
        assertTrue(uriString.startsWith("mailto:${BuildConfig.FEEDBACK_EMAIL}?subject=Bug%20Report&body=Line%201%0ALine%202"))
    }

    @Test
    fun `non-PII device info excludes user identifiers`() {
        val body = FeedbackEmailTrigger.buildFormattedBody(
            category = FeedbackCategory.FEATURE,
            message = "Support Aztec codes.",
            includeDeviceInfo = true,
        )
        assertTrue(body.contains(BuildConfig.APPLICATION_ID))
        assertTrue(body.contains("Android API:"))
        assertFalse(body.contains("IMEI", ignoreCase = true))
        assertFalse(body.contains("android_id", ignoreCase = true))
    }

    @Test
    fun `screen qr contract binder cap constant matches 256 KB`() {
        assertEquals(262_144, ScreenQrContract.MAX_SAFE_BINDER_BYTES)
    }

    @Test
    fun `feedback github url points to fossrevive madhu-qr repository`() {
        assertEquals(
            "https://github.com/fossrevive/madhu-qr/issues/new/choose",
            BuildConfig.FEEDBACK_GITHUB_URL,
        )
    }
}
