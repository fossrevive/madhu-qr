/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.app.Activity
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.madhumangal.qr.ui.QrThemePrefs
import com.madhumangal.qr.ui.QrUiState
import dev.madhu.contract.ScreenQrContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal object QrScanActionsHelper {

    private const val SHIZUKU_MIN_BACKGROUND_DELAY_MS = 350L
    private const val ACCESSIBILITY_BACKGROUND_SETTLE_MS = 350L

    fun buildUiStateSnapshot(
        context: Context,
        historyStore: QrScanHistoryStore,
        current: QrUiState,
        includeTheme: Boolean,
    ): QrUiState {
        val snapshot = ShizukuAvailabilityResolver.queryDetailedStatus(context)
        val a11yReady = QrScreenshotAccessibilityService.isReady()
        val a11yEnabled = a11yReady || QrScreenshotAccessibilityService.isEnabledInSettings(context)
        val primaryEngine = QrCaptureRouter.resolvePrimaryEngine(
            isAccessibilityReady = a11yReady,
            isShizukuReady = snapshot.state == ShizukuAvailabilityState.INSTALLED_ALIVE_GRANTED,
        )
        return current.copy(
            historyEntries = historyStore.getEntries(),
            isHistoryPaused = historyStore.isPaused(),
            primaryCaptureEngine = primaryEngine,
            isAccessibilitySupported = QrScreenshotAccessibilityService.isSupported(),
            isAccessibilityEnabled = a11yEnabled,
            usePredefinedTileInstant = QrCaptureCountdownPrefs.isPredefinedTileInstantCaptureEnabled(context),
            shizukuState = snapshot.state,
            shizukuStatus = snapshot,
            countdownConfig = QrCaptureCountdownPrefs.loadConfig(context),
            customCountdownMs = QrCaptureCountdownPrefs.loadCustomMs(context),
            isFloatingTriggerActive = QrFloatingTriggerService.isRunning,
            themeMode = if (includeTheme) QrThemePrefs.load(context) else current.themeMode,
        )
    }

    fun toggleFloatingTrigger(
        context: Context,
        onLaunchPermission: (Intent) -> Unit,
        onActiveChanged: (Boolean) -> Unit,
        onMessage: (String) -> Unit,
    ) {
        if (QrFloatingTriggerService.isRunning) {
            QrFloatingTriggerService.stop(context)
            onActiveChanged(false)
            onMessage("Floating QR trigger turned off.")
            return
        }
        if (Settings.canDrawOverlays(context)) {
            val started = QrFloatingTriggerService.start(context)
            onActiveChanged(started)
            onMessage(if (started) "Floating QR trigger enabled." else "Unable to start floating QR trigger.")
        } else {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            )
            onLaunchPermission(permIntent)
        }
    }

    fun dispatchShizukuAction(
        context: Context,
        snapAfterGrant: Boolean,
        onPendingGrant: (Boolean) -> Unit,
        onSnapshotUpdated: (ShizukuStatusSnapshot, String?, Boolean) -> Unit,
        onExecuteSnap: () -> Unit,
        onMessage: (String) -> Unit,
    ) {
        val snapshot = ShizukuAvailabilityResolver.queryDetailedStatus(context)
        when (snapshot.state) {
            ShizukuAvailabilityState.INSTALLED_ALIVE_GRANTED -> {
                onSnapshotUpdated(snapshot, null, false)
                onExecuteSnap()
            }
            ShizukuAvailabilityState.INSTALLED_ALIVE_UNGRANTED -> {
                onPendingGrant(snapAfterGrant)
                val msg = if (snapAfterGrant) "Requesting Shizuku permission..." else null
                onSnapshotUpdated(snapshot, msg, false)
                ShizukuAvailabilityResolver.requestPermissionIfNeeded(context)
            }
            ShizukuAvailabilityState.INSTALLED_STOPPED -> {
                onSnapshotUpdated(snapshot, ShizukuAvailabilityResolver.MSG_INSTALLED_STOPPED, false)
                if (snapAfterGrant) {
                    Toast.makeText(context, ShizukuAvailabilityResolver.MSG_INSTALLED_STOPPED, Toast.LENGTH_LONG).show()
                } else {
                    onMessage(ShizukuAvailabilityResolver.MSG_INSTALLED_STOPPED)
                }
            }
            ShizukuAvailabilityState.NOT_INSTALLED -> {
                onSnapshotUpdated(snapshot, ShizukuAvailabilityResolver.MSG_NOT_INSTALLED, true)
            }
        }
    }

    suspend fun runShizukuSnapIO(context: Context): QrPipeOutcome {
        val waitMs = maxOf(SHIZUKU_MIN_BACKGROUND_DELAY_MS, QrCaptureCountdownPrefs.loadEffectiveDelayMs(context))
        return runCatching {
            withContext(Dispatchers.IO) {
                delay(waitMs)
                ShizukuScreencapHook.tryCaptureAndDecode()
            }
        }.getOrElse { err ->
            QrPipeOutcome(
                results = emptyList(),
                errorCode = ScreenQrContract.ERROR_PIPE_READ_FAILED,
                detail = err.message ?: "Shizuku capture interrupted.",
            )
        }
    }

    fun returnAfterBackgroundSnap(
        activity: Activity,
        returnPendingIntent: PendingIntent,
        outcome: QrPipeOutcome,
    ) {
        if (QrCaptureResultBus.isScanActivityForeground) return
        val dispatched = QrReturnHelper.dispatchReturnToQrApp(activity, returnPendingIntent)
        if (!dispatched) {
            runCatching { activity.startActivity(QrReturnHelper.buildReturnToAppIntent(activity)) }
        }
        QrReturnHelper.scheduleFallbackNotificationIfBackground(activity, outcome, "Shizuku Snap")
    }

    fun requestTileRefresh(context: Context) {
        runCatching {
            TileService.requestListeningState(context, ComponentName(context, QrTileService::class.java))
        }
    }

    fun openAccessibilitySettings(context: Context, onMessage: (String) -> Unit) {
        if (!QrScreenshotAccessibilityService.isSupported()) {
            onMessage("Accessibility screenshot requires Android 11 or newer.")
            return
        }
        val targeted = QrScreenshotAccessibilityService.buildAccessibilitySettingsIntent(context)
        val launched = runCatching { context.startActivity(targeted) }.isSuccess
        if (!launched) {
            runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }.onFailure {
                onMessage("Unable to open Accessibility Settings on this device.")
            }
        }
    }

    fun launchAccessibilityCapture(
        activity: Activity,
        onStarting: () -> Unit,
        onUnavailable: () -> Unit,
    ) {
        if (!QrScreenshotAccessibilityService.isReady()) {
            onUnavailable()
            return
        }
        val returnPi = QrReturnHelper.buildBalSafeReturnPendingIntent(activity)
        val delayMs = maxOf(
            ACCESSIBILITY_BACKGROUND_SETTLE_MS,
            QrCaptureCountdownPrefs.loadEffectiveDelayMs(activity),
        )
        onStarting()
        Toast.makeText(activity, "Capturing underlying screen...", Toast.LENGTH_SHORT).show()
        activity.moveTaskToBack(true)
        val started = QrScreenshotAccessibilityService.captureSingleFrame(
            delayMs = delayMs,
            collapseShadeFirst = false,
            returnPendingIntent = returnPi,
            sourceLabel = "Accessibility Screenshot",
        )
        if (!started) {
            onUnavailable()
        }
    }

    fun startProjectionFromActivityResult(
        activity: Activity,
        resultCode: Int,
        data: Intent?,
        onStarted: () -> Unit,
        onError: (String) -> Unit,
        onCancelled: () -> Unit,
    ) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            onCancelled()
            return
        }
        val returnPi = QrReturnHelper.buildBalSafeReturnPendingIntent(activity)
        val delayMs = QrCaptureCountdownPrefs.loadEffectiveDelayMs(activity)
        val serviceIntent = Intent(activity, QrProjectionService::class.java).apply {
            putExtra(QrProjectionService.EXTRA_RESULT_CODE, resultCode)
            putExtra(QrProjectionService.EXTRA_DATA_INTENT, data)
            putExtra(QrProjectionService.EXTRA_RETURN_PENDING_INTENT, returnPi)
            putExtra(QrProjectionService.EXTRA_COUNTDOWN_DELAY_MS, delayMs)
        }
        if (runCatching { ContextCompat.startForegroundService(activity, serviceIntent) }.isSuccess) {
            onStarted()
            activity.moveTaskToBack(true)
        } else {
            onError("Unable to start screen capture service.")
        }
    }
}
