/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.madhumangal.qr.ui.MadhuQrTheme
import com.madhumangal.qr.ui.QrHomeScreen
import com.madhumangal.qr.ui.QrThemeMode
import com.madhumangal.qr.ui.QrThemePrefs
import com.madhumangal.qr.ui.QrUiState
import dev.madhu.contract.ScreenQrContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/**
 * Main Material 3 Compose screen & IPC entry point for Madhu QR.
 * Handles ACTION_SCAN_SCREEN_QR, ACTION_SEND image shares, ContentProvider PNG pipes,
 * Android Photo Picker / OpenDocument, Quick Settings MediaProjection, optional Shizuku snap,
 * and QS_TILE_PREFERENCES countdown configuration.
 */
class QrScanActivity : ComponentActivity() {

    private lateinit var historyStore: QrScanHistoryStore
    private val snackbarHostState = SnackbarHostState()
    private var uiState by mutableStateOf(QrUiState())
    private var pendingShizukuSnapAfterGrant = false
    private var launchedFromExternalScan = false
    private val backPressTracker = BackPressExitTracker()

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        QrScanActionsHelper.startProjectionFromActivityResult(
            activity = this,
            resultCode = result.resultCode,
            data = result.data,
            onStarted = { uiState = uiState.copy(isDecoding = true, isFlagSecureSuspected = false, statusMessage = "Capturing underlying screen...") },
            onError = { msg -> uiState = uiState.copy(isDecoding = false, statusMessage = msg); showMessage(msg) },
            onCancelled = { uiState = uiState.copy(isDecoding = false, statusMessage = "Screen capture cancelled.") },
        )
    }

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val enabled = Settings.canDrawOverlays(this) && QrFloatingTriggerService.start(this)
        uiState = uiState.copy(isFloatingTriggerActive = enabled)
        showMessage(if (enabled) "Floating QR trigger enabled." else "Overlay permission not granted; floating trigger remains off.")
    }

    private val pickVisualMediaLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) decodeContentUriAsync(uri, sourceLabel = "Screenshot") }

    private val openDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) decodeContentUriAsync(uri, sourceLabel = "Image") }

    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode != ShizukuAvailabilityResolver.DEFAULT_PERMISSION_REQUEST_CODE) return@OnRequestPermissionResultListener
        val granted = grantResult == PackageManager.PERMISSION_GRANTED
        refreshShizukuState()
        val shouldSnap = pendingShizukuSnapAfterGrant
        pendingShizukuSnapAfterGrant = false
        when {
            !granted -> showMessage("Shizuku permission denied.")
            shouldSnap -> executeBackgroundShizukuSnap()
            else -> showMessage("Shizuku permission granted. Ready to snap.")
        }
    }

    private val shizukuBinderListener = Shizuku.OnBinderReceivedListener { refreshShizukuState() }
    private val shizukuBinderDeadListener = Shizuku.OnBinderDeadListener { refreshShizukuState() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        historyStore = QrScanHistoryStore(this)
        uiState = QrScanActionsHelper.buildUiStateSnapshot(this, historyStore, uiState, includeTheme = true)

        setContent {
            MadhuQrTheme(mode = uiState.themeMode) {
                BackHandler { handleBackNavigation() }
                QrHomeScreen(
                    state = uiState,
                    snackbarHostState = snackbarHostState,
                    onPickScreenshot = ::launchScreenshotPicker,
                    onScanScreen = ::launchPrimaryScreenCapture,
                    onContinueMediaProjectionFallback = ::launchScreenCaptureHandoff,
                    onDismissFallbackPrompt = { uiState = uiState.copy(showFallbackPromptDialog = false) },
                    onOpenAccessibilitySettings = { QrScanActionsHelper.openAccessibilitySettings(this, ::showMessage) },
                    onTogglePredefinedTileInstant = ::togglePredefinedTileInstant,
                    onShizukuSnap = ::onShizukuActionClicked,
                    onPinQsTile = ::requestPinQuickSettingsTile,
                    onOpenCountdownSettings = { uiState = uiState.copy(showCountdownDialog = true) },
                    onApplyCountdownPreset = ::applyCountdownPreset,
                    onApplyCustomCountdownMs = ::applyCustomCountdownMs,
                    onDismissCountdownSettings = { uiState = uiState.copy(showCountdownDialog = false) },
                    onToggleFloatingTrigger = ::toggleFloatingTrigger,
                    onOpenShizukuSettings = { refreshShizukuState(); uiState = uiState.copy(showShizukuDialog = true) },
                    onDismissShizukuSettings = { uiState = uiState.copy(showShizukuDialog = false) },
                    onSelectShizukuPackage = { pkg -> ShizukuPackageResolver.selectPackage(this, pkg); refreshShizukuState() },
                    onSaveCustomShizukuPackage = ::saveCustomShizukuPackage,
                    onClearCustomShizukuPackage = ::clearCustomShizukuPackage,
                    onCopyPayload = { text, label, toast -> QrActionDispatcher.copyPayload(this, text, label, toast) },
                    onSharePayload = { text -> QrActionDispatcher.sharePayload(this, text) },
                    onOpenPayload = { parsed -> QrActionDispatcher.openInApp(this, parsed) },
                    onClearActiveResults = { uiState = uiState.copy(activeResults = emptyList(), isFlagSecureSuspected = false) },
                    onReturnToCaller = { finish() },
                    onToggleHistoryPaused = { paused ->
                        historyStore.setPaused(paused)
                        uiState = uiState.copy(isHistoryPaused = paused)
                    },
                    onSelectHistoryEntry = { entry ->
                        uiState = uiState.copy(
                            activeResults = listOf(ScreenQrContract.QrResult(payload = entry.payload, format = entry.format)),
                            isFlagSecureSuspected = false,
                            statusMessage = "Loaded from history (${entry.sourceLabel})",
                        )
                    },
                    onDeleteHistoryEntry = { id -> uiState = uiState.copy(historyEntries = historyStore.deleteEntry(id)) },
                    onClearHistory = {
                        uiState = uiState.copy(historyEntries = historyStore.clearAll())
                        showMessage("Recent scan history cleared.")
                    },
                    onOpenThemePicker = { uiState = uiState.copy(showThemeDialog = true) },
                    onSelectTheme = { mode: QrThemeMode ->
                        QrThemePrefs.save(this, mode)
                        uiState = uiState.copy(themeMode = mode)
                    },
                    onDismissThemePicker = { uiState = uiState.copy(showThemeDialog = false) },
                    onOpenSuggestions = { uiState = uiState.copy(showSuggestionsSheet = true) },
                    onDismissSuggestions = { uiState = uiState.copy(showSuggestionsSheet = false) },
                    onDismissTileGuide = { uiState = uiState.copy(showTileGuideDialog = false) },
                )
            }
        }
        handleIncomingIntent(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                QrFloatingTriggerService.runningState.collect { active ->
                    if (uiState.isFloatingTriggerActive != active) uiState = uiState.copy(isFloatingTriggerActive = active)
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                QrCaptureResultBus.pendingOutcome.collect { pending ->
                    if (pending != null && !isFinishing && !isDestroyed) consumePendingCaptureOutcome()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        runCatching { Shizuku.addRequestPermissionResultListener(shizukuPermissionListener) }
        runCatching { Shizuku.addBinderReceivedListener(shizukuBinderListener) }
        runCatching { Shizuku.addBinderDeadListener(shizukuBinderDeadListener) }
    }

    override fun onResume() {
        super.onResume()
        QrCaptureResultBus.isScanActivityForeground = true
        QrScreenCaptureIntents.cancelResultNotification(this)
        uiState = QrScanActionsHelper.buildUiStateSnapshot(this, historyStore, uiState, includeTheme = false)
        if (!isFinishing && !isDestroyed) consumePendingCaptureOutcome()
    }

    override fun onPause() {
        QrCaptureResultBus.isScanActivityForeground = false
        super.onPause()
    }

    override fun onStop() {
        runCatching { Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener) }
        runCatching { Shizuku.removeBinderReceivedListener(shizukuBinderListener) }
        runCatching { Shizuku.removeBinderDeadListener(shizukuBinderDeadListener) }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun refreshShizukuState() {
        val snapshot = ShizukuAvailabilityResolver.queryDetailedStatus(this)
        uiState = uiState.copy(shizukuState = snapshot.state, shizukuStatus = snapshot)
    }

    private fun toggleFloatingTrigger() {
        QrScanActionsHelper.toggleFloatingTrigger(
            context = this,
            onLaunchPermission = { permIntent ->
                runCatching { overlayPermissionLauncher.launch(permIntent) }.onFailure {
                    showMessage("Overlay permission settings unavailable on this device.")
                }
            },
            onActiveChanged = { active -> uiState = uiState.copy(isFloatingTriggerActive = active) },
            onMessage = ::showMessage,
        )
    }

    private fun launchScreenshotPicker() {
        if (ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(this)) {
            pickVisualMediaLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } else {
            openDocumentLauncher.launch(arrayOf("image/*"))
        }
    }

    private fun applyCountdownPreset(preset: QrCountdownPreset) {
        val updated = QrCaptureCountdownPrefs.savePreset(this, preset)
        QrScanActionsHelper.requestTileRefresh(this)
        uiState = uiState.copy(countdownConfig = updated)
        showMessage("Capture countdown set to ${updated.formatBadge()}.")
    }

    private fun applyCustomCountdownMs(raw: String): CustomDelayValidation =
        QrCaptureCountdownPrefs.saveCustomMs(this, raw).also { validation ->
            if (validation is CustomDelayValidation.Valid) {
                val updated = QrCaptureCountdownPrefs.loadConfig(this)
                QrScanActionsHelper.requestTileRefresh(this)
                uiState = uiState.copy(countdownConfig = updated, customCountdownMs = validation.delayMs)
                showMessage("Capture countdown set to ${updated.formatBadge()}.")
            }
        }

    private fun saveCustomShizukuPackage(raw: String): Result<String> =
        ShizukuPackageResolver.saveCustomPackage(this, raw).onSuccess { saved ->
            refreshShizukuState()
            showMessage("Saved Shizuku package: $saved")
        }

    private fun clearCustomShizukuPackage() {
        ShizukuPackageResolver.clearCustomPackage(this)
        refreshShizukuState()
        showMessage("Reset Shizuku package to auto-detect.")
    }

    private fun togglePredefinedTileInstant(enabled: Boolean) {
        QrCaptureCountdownPrefs.setPredefinedTileInstantCaptureEnabled(this, enabled)
        QrScanActionsHelper.requestTileRefresh(this)
        uiState = uiState.copy(usePredefinedTileInstant = enabled)
        showMessage(
            if (enabled) "QS tile will capture immediately on tap." else "QS tile will show delay dialog on tap.",
        )
    }

    private fun launchPrimaryScreenCapture() {
        when (QrCaptureRouter.resolvePrimaryEngine(this)) {
            PrimaryCaptureEngine.ACCESSIBILITY_SCREENSHOT -> QrScanActionsHelper.launchAccessibilityCapture(
                activity = this,
                onStarting = { uiState = uiState.copy(isDecoding = true, isFlagSecureSuspected = false, statusMessage = "Capturing screen via Accessibility screenshot...") },
                onUnavailable = {
                    uiState = uiState.copy(isDecoding = false, statusMessage = "Accessibility screenshot disconnected; enable it or use fallback.")
                    showMessage("Accessibility screenshot service is unavailable.")
                },
            )
            PrimaryCaptureEngine.SHIZUKU_SCREENCAP -> executeBackgroundShizukuSnap()
            PrimaryCaptureEngine.MEDIA_PROJECTION_FALLBACK -> uiState = uiState.copy(showFallbackPromptDialog = true)
        }
    }

    private fun launchScreenCaptureHandoff() {
        val captureIntent = QrScreenCaptureIntents.buildMediaProjectionConsentIntent(this)
        if (captureIntent == null) {
            uiState = uiState.copy(statusMessage = "Screen capture consent dialog is unavailable on this device.")
            showMessage("Screen capture consent dialog is unavailable on this device.")
            return
        }
        runCatching { screenCaptureLauncher.launch(captureIntent) }.onFailure {
            showMessage("Unable to open screen capture consent.")
        }
    }

    private fun handleBackNavigation() {
        QrScanStateHelper.resolveBackNavigation(
            uiState = uiState,
            launchedFromExternalScan = launchedFromExternalScan,
            nowMs = SystemClock.elapsedRealtime(),
            backPressTracker = backPressTracker,
            onDismissModal = { updated -> uiState = updated },
            onClearResults = { uiState = uiState.copy(activeResults = emptyList(), isFlagSecureSuspected = false, statusMessage = "Offline & ready. Pick a screenshot or scan any app screen.") },
            onShowExitToast = { Toast.makeText(this, "Press back again to exit", Toast.LENGTH_SHORT).show() },
            onExit = { finish() },
        )
    }

    private fun consumePendingCaptureOutcome() {
        val pending = QrCaptureResultBus.consumePending() ?: return
        applyOutcome(pending.outcome, returnToCaller = launchedFromExternalScan, sourceLabel = pending.sourceLabel, recordHistory = false)
    }

    private fun onShizukuActionClicked() {
        QrScanActionsHelper.dispatchShizukuAction(
            context = this,
            snapAfterGrant = true,
            onPendingGrant = { pendingShizukuSnapAfterGrant = it },
            onSnapshotUpdated = { snapshot, msg, openDialog ->
                uiState = uiState.copy(
                    shizukuState = snapshot.state,
                    shizukuStatus = snapshot,
                    statusMessage = msg ?: uiState.statusMessage,
                    showShizukuDialog = openDialog || uiState.showShizukuDialog,
                )
            },
            onExecuteSnap = ::executeBackgroundShizukuSnap,
            onMessage = ::showMessage,
        )
    }

    private fun executeBackgroundShizukuSnap() {
        val returnPi = QrReturnHelper.buildBalSafeReturnPendingIntent(this)
        uiState = uiState.copy(isDecoding = true, isFlagSecureSuspected = false, statusMessage = "Capturing underlying screen via Shizuku...")
        Toast.makeText(this, "Capturing underlying screen...", Toast.LENGTH_SHORT).show()
        moveTaskToBack(true)

        lifecycleScope.launch {
            val outcome = QrScanActionsHelper.runShizukuSnapIO(this@QrScanActivity)
            applyOutcome(outcome, returnToCaller = launchedFromExternalScan, sourceLabel = "Shizuku Snap")
            QrScanActionsHelper.returnAfterBackgroundSnap(this@QrScanActivity, returnPi, outcome)
        }
    }

    private fun requestPinQuickSettingsTile() {
        QrTilePinHelper.requestPinTile(
            context = this,
            onStatusMessage = ::showMessage,
            onShowManualGuide = { uiState = uiState.copy(showTileGuideDialog = true) },
        )
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        if (incoming == null) return
        val externalScan = incoming.action == ScreenQrContract.ACTION_SCAN_SCREEN_QR
        if (externalScan || incoming.action == Intent.ACTION_MAIN) {
            launchedFromExternalScan = externalScan
            uiState = uiState.copy(canReturnToCaller = externalScan)
        }
        val action = QrScanStateHelper.parseIncomingIntent(incoming, getString(R.string.flag_secure_notice))
        uiState = QrScanStateHelper.applyIncomingActionToUiState(uiState, action, historyStore) { uri, returnToCaller ->
            decodeContentUriAsync(uri, "Shared Image", returnToCaller)
        }
    }

    private fun decodeContentUriAsync(uri: Uri, sourceLabel: String, returnToCaller: Boolean = false) {
        uiState = uiState.copy(isDecoding = true, isFlagSecureSuspected = false, statusMessage = "Decoding $sourceLabel offline...")
        lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) { QrPipeReceiver.decodeFromContentUri(contentResolver, uri) }
            applyOutcome(outcome, returnToCaller = returnToCaller, sourceLabel = sourceLabel)
        }
    }

    private fun applyOutcome(outcome: QrPipeOutcome, returnToCaller: Boolean, sourceLabel: String, recordHistory: Boolean = true) {
        if (recordHistory) QrScanStateHelper.recordResultsInHistory(historyStore, outcome.results, sourceLabel)
        uiState = QrScanStateHelper.applyOutcomeToUiState(uiState, outcome, historyStore)
        if (returnToCaller) setResult(Activity.RESULT_OK, QrScanStateHelper.buildCallerReplyIntent(outcome))
    }

    private fun showMessage(message: String) {
        lifecycleScope.launch { snackbarHostState.showSnackbar(message) }
    }
}
