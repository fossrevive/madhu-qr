/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.accessibilityservice.AccessibilityService
import android.app.AlertDialog
import android.view.Gravity
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import dev.madhu.contract.ScreenQrContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ZeroPopupCaptureAndOverlayTest {

    @Test
    fun `QrCaptureRouter prioritizes Accessibility then Shizuku then MediaProjection fallback`() {
        assertEquals(
            PrimaryCaptureEngine.ACCESSIBILITY_SCREENSHOT,
            QrCaptureRouter.resolvePrimaryEngine(isAccessibilityReady = true, isShizukuReady = true),
        )
        assertEquals(
            PrimaryCaptureEngine.ACCESSIBILITY_SCREENSHOT,
            QrCaptureRouter.resolvePrimaryEngine(isAccessibilityReady = true, isShizukuReady = false),
        )
        assertEquals(
            PrimaryCaptureEngine.SHIZUKU_SCREENCAP,
            QrCaptureRouter.resolvePrimaryEngine(isAccessibilityReady = false, isShizukuReady = true),
        )
        assertEquals(
            PrimaryCaptureEngine.MEDIA_PROJECTION_FALLBACK,
            QrCaptureRouter.resolvePrimaryEngine(isAccessibilityReady = false, isShizukuReady = false),
        )
    }

    @Test
    fun `QrScreenshotAccessibilityService maps FLAG_SECURE and throttle errors accurately`() {
        val secure = QrScreenshotAccessibilityService.mapScreenshotFailure(
            errorCode = AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW,
            flagSecureNotice = "Protected by FLAG_SECURE",
        )
        assertEquals(ScreenQrContract.ERROR_FLAG_SECURE, secure.errorCode)
        assertTrue(secure.isFlagSecureSuspected)
        assertEquals("Protected by FLAG_SECURE", secure.detail)

        val throttled = QrScreenshotAccessibilityService.mapScreenshotFailure(
            errorCode = AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT,
            flagSecureNotice = "Protected by FLAG_SECURE",
        )
        assertEquals(ScreenQrContract.ERROR_PIPE_READ_FAILED, throttled.errorCode)
        assertFalse(throttled.isFlagSecureSuspected)

        val denied = QrScreenshotAccessibilityService.mapScreenshotFailure(
            errorCode = AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS,
            flagSecureNotice = "Protected by FLAG_SECURE",
        )
        assertEquals(ScreenQrContract.ERROR_CANCELLED, denied.errorCode)
    }

    @Test
    fun `QrFloatingOverlayHelper anchors at bottom-right with safe margins, close button, and dismiss zone`() {
        val ctx = RuntimeEnvironment.getApplication()
        val params = QrFloatingOverlayHelper.createDefaultLayoutParams(
            containerSizePx = 192,
            density = 3f,
            bottomInsetPx = 72,
        )
        assertEquals(Gravity.BOTTOM or Gravity.END, params.gravity)
        assertEquals(48, params.x)
        assertEquals(144, params.y)

        var closed = false
        val views = QrFloatingOverlayHelper.buildOverlayViews(
            context = ctx,
            bottomInsetPx = 72,
            onCloseClick = { closed = true },
        )
        assertEquals("Close floating QR trigger", views.closeButton.contentDescription)
        views.closeButton.performClick()
        assertTrue("Visible close button must dismiss floating overlay", closed)

        assertTrue(QrFloatingOverlayHelper.isInDismissZone(rawX = 540f, rawY = 2300f, screenW = 1080, screenH = 2400, density = 3f))
        assertFalse(QrFloatingOverlayHelper.isInDismissZone(rawX = 950f, rawY = 1800f, screenW = 1080, screenH = 2400, density = 3f))
    }

    @Test(timeout = 30_000)
    fun `QrTileDialogHelper persists selected delay on Scan Now and keeps invalid custom delay open`() {
        val controller = Robolectric.buildActivity(QrScanActivity::class.java).setup()
        try {
            val activity = controller.get()
            var scanDelayMs: Long? = null
            val dialog = QrTileDialogHelper.buildQuickCaptureDialog(
                context = activity,
                engine = PrimaryCaptureEngine.ACCESSIBILITY_SCREENSHOT,
                initialConfig = QrCountdownConfig(QrCountdownPreset.MS_500, 500L),
                initialCustomMs = 1500L,
                onScanNow = { scanDelayMs = it },
            )
            dialog.show()
            Shadows.shadowOf(activity.mainLooper).idle()
            assertTrue(dialog.isShowing)

            val decor = dialog.window!!.decorView
            val radioGroup = findViewOfType(decor, RadioGroup::class.java)!!
            val editText = findViewOfType(decor, EditText::class.java)!!
            val customRadio = radioGroup.getChildAt(2) as RadioButton
            customRadio.isChecked = true
            editText.setText("999999")

            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            Shadows.shadowOf(activity.mainLooper).idle()
            assertTrue("Out-of-range custom delay must keep dialog open with error", dialog.isShowing)
            assertNull(scanDelayMs)

            val offRadio = radioGroup.getChildAt(0) as RadioButton
            offRadio.isChecked = true
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            Shadows.shadowOf(activity.mainLooper).idle()
            assertFalse(dialog.isShowing)
            assertEquals(0L, scanDelayMs)
            assertEquals(QrCountdownPreset.OFF, QrCaptureCountdownPrefs.loadConfig(activity).preset)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test(timeout = 30_000)
    fun `QrTileDialogHelper cancel invokes onCancel without scanning`() {
        val controller = Robolectric.buildActivity(QrScanActivity::class.java).setup()
        try {
            val activity = controller.get()
            var scanned = false
            var cancelled = false
            val dialog = QrTileDialogHelper.buildQuickCaptureDialog(
                context = activity,
                engine = PrimaryCaptureEngine.MEDIA_PROJECTION_FALLBACK,
                initialConfig = QrCountdownConfig(QrCountdownPreset.MS_500, 500L),
                initialCustomMs = 1500L,
                onScanNow = { scanned = true },
                onCancel = { cancelled = true },
            )
            dialog.show()
            Shadows.shadowOf(activity.mainLooper).idle()
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            Shadows.shadowOf(activity.mainLooper).idle()
            assertFalse(dialog.isShowing)
            assertFalse(scanned)
            assertTrue(cancelled)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `QrCaptureRouter buildTileHandoffIntent carries engine, delay, and source`() {
        val ctx = RuntimeEnvironment.getApplication()
        val intent = QrCaptureRouter.buildTileHandoffIntent(
            context = ctx,
            engine = PrimaryCaptureEngine.SHIZUKU_SCREENCAP,
            delayMs = 750L,
            sourceLabel = "Quick Settings Tile",
        )
        assertEquals(ctx.packageName, intent.`package`)
        assertEquals(QrCaptureHandoffActivity::class.java.name, intent.component?.className)
        assertEquals(PrimaryCaptureEngine.SHIZUKU_SCREENCAP.name, intent.getStringExtra(QrCaptureHandoffActivity.EXTRA_CAPTURE_ENGINE))
        assertEquals(750L, intent.getLongExtra(QrCaptureHandoffActivity.EXTRA_DELAY_MS, -1L))
        assertEquals("Quick Settings Tile", intent.getStringExtra(QrCaptureHandoffActivity.EXTRA_SOURCE_LABEL))
    }

    private fun <T : android.view.View> findViewOfType(root: android.view.View, clazz: Class<T>): T? {
        if (clazz.isInstance(root)) return clazz.cast(root)
        if (root is android.view.ViewGroup) {
            for (i in 0 until root.childCount) {
                findViewOfType(root.getChildAt(i), clazz)?.let { return it }
            }
        }
        return null
    }
}
