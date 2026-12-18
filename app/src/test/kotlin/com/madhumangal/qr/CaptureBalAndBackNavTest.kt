/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.app.Activity
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.service.quicksettings.TileService
import com.madhumangal.qr.ui.QrUiState
import dev.madhu.contract.ScreenQrContract
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CaptureBalAndBackNavTest {

    @After
    fun tearDown() {
        QrCaptureResultBus.clearForTest()
    }

    @Test
    fun `QrProjectionService never calls startActivity from background and QrScanActivity avoids pre-consent moveTaskToBack`() {
        val sourceRoot = listOf(
            File("app/src/main/kotlin/com/madhumangal/qr"),
            File("src/main/kotlin/com/madhumangal/qr"),
        ).firstOrNull { it.isDirectory } ?: error("Could not locate Kotlin source directory")

        val serviceSource = File(sourceRoot, "QrProjectionService.kt").readText()
        assertFalse(
            "QrProjectionService must not call startActivity() from background (Android 15 BAL_BLOCK 102)",
            serviceSource.contains("startActivity("),
        )

        val scanActivitySource = File(sourceRoot, "QrScanActivity.kt").readText()
        val handoffStart = scanActivitySource.indexOf("private fun launchScreenCaptureHandoff()")
        val handoffEnd = scanActivitySource.indexOf("private fun handleBackNavigation()", startIndex = handoffStart)
        val handoffBody = scanActivitySource.substring(handoffStart, handoffEnd)
        assertFalse(
            "launchScreenCaptureHandoff must never call moveTaskToBack(true) before consent",
            handoffBody.contains("moveTaskToBack("),
        )
    }

    @Test(timeout = 30_000)
    fun `QrMediaProjectionActivity exits gracefully without crash when MediaProjection consent is unresolved`() {
        val controller = Robolectric.buildActivity(QrMediaProjectionActivity::class.java).setup()
        try {
            val activity = controller.get()
            assertTrue(activity.isFinishing)
            val pending = QrCaptureResultBus.consumePending()
            assertNotNull(pending)
            assertEquals(ScreenQrContract.ERROR_PIPE_READ_FAILED, pending?.outcome?.errorCode)
            assertTrue(ShadowToast.getTextOfLatestToast()?.contains("unavailable", ignoreCase = true) == true)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `canResolveActivity checks PackageManager even for explicit component intents`() {
        val ctx = RuntimeEnvironment.getApplication()
        assertTrue(QrScreenCaptureIntents.canResolveActivity(ctx, QrScreenCaptureIntents.buildTileProjectionIntent(ctx)))
        val missingExplicit = Intent().setComponent(
            ComponentName("com.android.systemui", "com.android.systemui.media.MediaProjectionPermissionActivity")
        )
        assertFalse(QrScreenCaptureIntents.canResolveActivity(ctx, missingExplicit))
        assertNull(QrScreenCaptureIntents.buildMediaProjectionConsentIntent(ctx))
    }

    @Test
    fun `QrTileService resolves explicit QrMediaProjectionActivity intent`() {
        val ctx = RuntimeEnvironment.getApplication()
        val intent = QrScreenCaptureIntents.buildTileProjectionIntent(ctx)
        assertEquals(ctx.packageName, intent.`package`)
        assertEquals(QrMediaProjectionActivity::class.java.name, intent.component?.className)
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
    }

    @Test
    fun `QrCaptureResultBus stores outcome and records history cleanly once consumed`() {
        val ctx = RuntimeEnvironment.getApplication()
        QrScanHistoryStore(ctx).clearAll()
        val outcome = QrPipeOutcome(
            results = listOf(ScreenQrContract.QrResult(payload = "https://fossrevive.org", format = "QR_CODE")),
            errorCode = ScreenQrContract.ERROR_NONE,
            detail = "Decoded 1 symbol(s).",
        )
        QrCaptureResultBus.publishOutcome(ctx, outcome, "Screen Scan")

        val consumed = QrCaptureResultBus.consumePending()
        assertNotNull(consumed)
        assertEquals("https://fossrevive.org", consumed?.outcome?.results?.firstOrNull()?.payload)
        assertNull(QrCaptureResultBus.consumePending())
        assertEquals(1, QrScanHistoryStore(ctx).getEntries().size)
    }

    @Test
    fun `BackPressExitTracker requires double back within 2s window`() {
        val tracker = BackPressExitTracker(windowMs = 2_000L)
        assertFalse(tracker.onBackPressed(1_000L))
        assertFalse("After >2s must reset and warn again", tracker.onBackPressed(3_500L))
        assertTrue("Within 2s must confirm exit", tracker.onBackPressed(5_000L))
        assertFalse("Subsequent press after exit resets", tracker.onBackPressed(5_500L))
    }

    @Test
    fun `resolveBackNavigation dismisses modals, clears results, then requires double back at root`() {
        val tracker = BackPressExitTracker(2_000L)
        var dismissedState: QrUiState? = null
        var cleared = false
        var toastCount = 0
        var exitCount = 0

        QrScanStateHelper.resolveBackNavigation(
            uiState = QrUiState(showThemeDialog = true),
            launchedFromExternalScan = false,
            nowMs = 100L,
            backPressTracker = tracker,
            onDismissModal = { dismissedState = it },
            onClearResults = { cleared = true },
            onShowExitToast = { toastCount++ },
            onExit = { exitCount++ },
        )
        assertFalse(dismissedState?.showThemeDialog ?: true)
        assertEquals(0, exitCount)

        QrScanStateHelper.resolveBackNavigation(
            uiState = QrUiState(activeResults = listOf(ScreenQrContract.QrResult("abc", "QR_CODE"))),
            launchedFromExternalScan = false,
            nowMs = 200L,
            backPressTracker = tracker,
            onDismissModal = {},
            onClearResults = { cleared = true },
            onShowExitToast = { toastCount++ },
            onExit = { exitCount++ },
        )
        assertTrue(cleared)
        assertEquals(0, exitCount)

        QrScanStateHelper.resolveBackNavigation(
            uiState = QrUiState(),
            launchedFromExternalScan = false,
            nowMs = 1_000L,
            backPressTracker = tracker,
            onDismissModal = {},
            onClearResults = {},
            onShowExitToast = { toastCount++ },
            onExit = { exitCount++ },
        )
        assertEquals(1, toastCount)
        assertEquals(0, exitCount)

        QrScanStateHelper.resolveBackNavigation(
            uiState = QrUiState(),
            launchedFromExternalScan = false,
            nowMs = 2_200L,
            backPressTracker = tracker,
            onDismissModal = {},
            onClearResults = {},
            onShowExitToast = { toastCount++ },
            onExit = { exitCount++ },
        )
        assertEquals(1, exitCount)
    }

    @Test(timeout = 30_000)
    fun `QrScanActivity root back press shows toast first and exits on second back`() {
        val controller = Robolectric.buildActivity(QrScanActivity::class.java).setup()
        try {
            val activity = controller.get()
            Shadows.shadowOf(activity.mainLooper).idle()

            activity.onBackPressedDispatcher.onBackPressed()
            Shadows.shadowOf(activity.mainLooper).idle()
            assertFalse(activity.isFinishing)
            assertEquals("Press back again to exit", ShadowToast.getTextOfLatestToast())

            activity.onBackPressedDispatcher.onBackPressed()
            Shadows.shadowOf(activity.mainLooper).idle()
            assertTrue(activity.isFinishing)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `hasValidProjectionGrant accepts Activity RESULT_OK (-1) and rejects canceled or null data`() {
        assertEquals(-1, Activity.RESULT_OK)
        assertTrue(QrProjectionService.hasValidProjectionGrant(Activity.RESULT_OK, Intent()))
        assertFalse(QrProjectionService.hasValidProjectionGrant(Activity.RESULT_CANCELED, Intent()))
        assertFalse(QrProjectionService.hasValidProjectionGrant(Activity.RESULT_OK, null))
    }

    @Test(timeout = 30_000)
    fun `QrProjectionService does not treat Activity RESULT_OK (-1) as MediaProjection cancelled`() {
        val ctx = RuntimeEnvironment.getApplication()
        val okIntent = Intent(ctx, QrProjectionService::class.java).apply {
            putExtra(QrProjectionService.EXTRA_RESULT_CODE, Activity.RESULT_OK)
            putExtra(QrProjectionService.EXTRA_DATA_INTENT, Intent())
        }
        val okController = Robolectric.buildService(QrProjectionService::class.java, okIntent).create().startCommand(0, 0)
        try {
            Shadows.shadowOf(ctx.mainLooper).idle()
            val pending = QrCaptureResultBus.consumePending()
            assertNotNull(pending)
            assertFalse(
                "RESULT_OK (-1) must never fail with MediaProjection cancelled.",
                pending?.outcome?.detail == "MediaProjection cancelled.",
            )
            assertEquals(ScreenQrContract.ERROR_PIPE_READ_FAILED, pending?.outcome?.errorCode)
        } finally {
            okController.destroy()
        }

        val cancelIntent = Intent(ctx, QrProjectionService::class.java).apply {
            putExtra(QrProjectionService.EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        }
        val cancelController = Robolectric.buildService(QrProjectionService::class.java, cancelIntent).create().startCommand(0, 0)
        try {
            Shadows.shadowOf(ctx.mainLooper).idle()
            val pending = QrCaptureResultBus.consumePending()
            assertNotNull(pending)
            assertEquals(ScreenQrContract.ERROR_CANCELLED, pending?.outcome?.errorCode)
            assertEquals("MediaProjection cancelled.", pending?.outcome?.detail)
        } finally {
            cancelController.destroy()
        }
    }

    @Test
    fun `QrPipeReceiver extracts content URIs from pipe extra, stream extra, ClipData, and data`() {
        val uri = Uri.parse("content://io.github.fossrevive.assistant.dev.madhu.qr.pipe/frame/test-1")
        val pipeIntent = Intent(ScreenQrContract.ACTION_SCAN_SCREEN_QR).putExtra(ScreenQrContract.EXTRA_PIPE_URI, uri.toString())
        assertEquals(uri, QrPipeReceiver.extractStreamUri(pipeIntent))

        val streamIntent = Intent(ScreenQrContract.ACTION_SCAN_SCREEN_QR).putExtra(Intent.EXTRA_STREAM, uri)
        assertEquals(uri, QrPipeReceiver.extractStreamUri(streamIntent))

        val clipIntent = Intent(ScreenQrContract.ACTION_SCAN_SCREEN_QR).apply {
            clipData = ClipData.newRawUri("screen_qr", uri)
        }
        assertEquals(uri, QrPipeReceiver.extractStreamUri(clipIntent))

        val dataIntent = Intent(ScreenQrContract.ACTION_SCAN_SCREEN_QR).setDataAndType(uri, ScreenQrContract.MIME_TYPE_PNG)
        assertEquals(uri, QrPipeReceiver.extractStreamUri(dataIntent))
    }

    @Test
    fun `QrReturnHelper builds BAL-safe return intent and PendingIntent targeting QrScanActivity`() {
        val ctx = RuntimeEnvironment.getApplication()
        val intent = QrReturnHelper.buildReturnToAppIntent(ctx)
        assertEquals(ctx.packageName, intent.`package`)
        assertEquals(QrScanActivity::class.java.name, intent.component?.className)
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0)
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0)
        assertTrue(intent.getBooleanExtra(QrReturnHelper.EXTRA_CAPTURE_RETURN, false))

        val pi = QrReturnHelper.buildBalSafeReturnPendingIntent(ctx)
        assertNotNull(pi)
        assertNotNull(QrReturnHelper.buildCreatorOptionsBundle())
        assertNotNull(QrReturnHelper.buildSenderOptionsBundle())
    }

    @Test
    fun `parseIncomingIntent opens tile countdown settings on ACTION_QS_TILE_PREFERENCES`() {
        val intent = Intent(TileService.ACTION_QS_TILE_PREFERENCES)
        val parsed = QrScanStateHelper.parseIncomingIntent(intent, "flag secure")
        assertEquals(IncomingQrIntentAction.OpenTileCountdownSettings, parsed)
    }

    @Test
    fun `resolveBackNavigation dismisses countdown and shizuku dialogs before exiting`() {
        val tracker = BackPressExitTracker(2_000L)
        var updated: QrUiState? = null
        QrScanStateHelper.resolveBackNavigation(
            uiState = QrUiState(showCountdownDialog = true),
            launchedFromExternalScan = false,
            nowMs = 100L,
            backPressTracker = tracker,
            onDismissModal = { updated = it },
            onClearResults = {},
            onShowExitToast = {},
            onExit = {},
        )
        assertFalse(updated?.showCountdownDialog ?: true)

        updated = null
        QrScanStateHelper.resolveBackNavigation(
            uiState = QrUiState(showShizukuDialog = true),
            launchedFromExternalScan = false,
            nowMs = 200L,
            backPressTracker = tracker,
            onDismissModal = { updated = it },
            onClearResults = {},
            onShowExitToast = {},
            onExit = {},
        )
        assertFalse(updated?.showShizukuDialog ?: true)

        updated = null
        QrScanStateHelper.resolveBackNavigation(
            uiState = QrUiState(showFallbackPromptDialog = true),
            launchedFromExternalScan = false,
            nowMs = 300L,
            backPressTracker = tracker,
            onDismissModal = { updated = it },
            onClearResults = {},
            onShowExitToast = {},
            onExit = {},
        )
        assertFalse(updated?.showFallbackPromptDialog ?: true)
    }
}
