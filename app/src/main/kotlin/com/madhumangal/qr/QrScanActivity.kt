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
import androidx.core.content.ContextCompat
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/**
 * Main Material 3 Compose screen & IPC entry point for Madhu QR.
 * Handles ACTION_SCAN_SCREEN_QR, ACTION_SEND image shares, ContentProvider PNG pipes,
 * Android Photo Picker / OpenDocument, Quick Settings MediaProjection, and Shizuku snap.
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
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(this, QrProjectionService::class.java).apply {
                putExtra(QrProjectionService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(QrProjectionService.EXTRA_DATA_INTENT, result.data)
            }
            val started = runCatching { ContextCompat.startForegroundService(this, serviceIntent) }.isSuccess
            if (started) {
                uiState = uiState.copy(isDecoding = true, isFlagSecureSuspected = false, statusMessage = "Capturing underlying screen...")
                // Only background after foreground consent & service handoff succeeded.
                moveTaskToBack(true)
            } else {
                uiState = uiState.copy(isDecoding = false, statusMessage = "Unable to start screen capture service.")
                showMessage("Unable to start screen capture service.")
            }
        } else {
            uiState = uiState.copy(isDecoding = false, statusMessage = "Screen capture cancelled.")
        }
    }

    private val pickVisualMediaLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) decodeContentUriAsync(uri, sourceLabel = "Screenshot")
    }

    private val openDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) decodeContentUriAsync(uri, sourceLabel = "Image")
    }

    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == ShizukuAvailabilityResolver.DEFAULT_PERMISSION_REQUEST_CODE) {
            val granted = grantResult == PackageManager.PERMISSION_GRANTED
            refreshShizukuState()
            if (granted) {
                val shouldSnap = pendingShizukuSnapAfterGrant
                pendingShizukuSnapAfterGrant = false
                if (shouldSnap) executeBackgroundShizukuSnap()
                else showMessage("Shizuku permission granted. Ready to snap.")
            } else {
                pendingShizukuSnapAfterGrant = false
                showMessage("Shizuku permission denied.")
            }
        }
    }

    private val shizukuBinderListener = Shizuku.OnBinderReceivedListener { refreshShizukuState() }
    private val shizukuBinderDeadListener = Shizuku.OnBinderDeadListener { refreshShizukuState() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        historyStore = QrScanHistoryStore(this)
        uiState = uiState.copy(
            historyEntries = historyStore.getEntries(),
            isHistoryPaused = historyStore.isPaused(),
            shizukuState = ShizukuAvailabilityResolver.queryCurrentState(this),
            themeMode = QrThemePrefs.load(this),
        )

        setContent {
            MadhuQrTheme(mode = uiState.themeMode) {
                BackHandler { handleBackNavigation() }
                QrHomeScreen(
                    state = uiState,
                    snackbarHostState = snackbarHostState,
                    onPickScreenshot = ::launchScreenshotPicker,
                    onScanScreen = ::launchScreenCaptureHandoff,
                    onShizukuSnap = { dispatchShizukuAction(snapAfterGrant = true) },
                    onPinQsTile = ::requestPinQuickSettingsTile,
                    onShizukuCardClick = { dispatchShizukuAction(snapAfterGrant = false) },
                    onCopyPayload = { text, label, toast -> QrActionDispatcher.copyPayload(this, text, label, toast) },
                    onSharePayload = { text -> QrActionDispatcher.sharePayload(this, text) },
                    onOpenPayload = { parsed -> QrActionDispatcher.openInApp(this, parsed) },
                    onClearActiveResults = {
                        uiState = uiState.copy(activeResults = emptyList(), isFlagSecureSuspected = false)
                    },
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
                    onDeleteHistoryEntry = { id ->
                        uiState = uiState.copy(historyEntries = historyStore.deleteEntry(id))
                    },
                    onClearHistory = {
                        uiState = uiState.copy(historyEntries = historyStore.clearAll())
                        showMessage("Recent scan history cleared.")
                    },
                    onOpenThemePicker = { uiState = uiState.copy(showThemeDialog = true) },
                    onSelectTheme = { mode: QrThemeMode ->
                        QrThemePrefs.save(this, mode)
                        uiState = uiState.copy(themeMode = mode, showThemeDialog = false)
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
        refreshShizukuState()
        uiState = uiState.copy(
            historyEntries = historyStore.getEntries(),
            isHistoryPaused = historyStore.isPaused(),
        )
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
        uiState = uiState.copy(shizukuState = ShizukuAvailabilityResolver.queryCurrentState(this))
    }

    private fun launchScreenshotPicker() {
        if (ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(this)) {
            pickVisualMediaLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } else {
            openDocumentLauncher.launch(arrayOf("image/*"))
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
            onClearResults = {
                uiState = uiState.copy(
                    activeResults = emptyList(),
                    isFlagSecureSuspected = false,
                    statusMessage = "Offline & ready. Pick a screenshot or scan any app screen.",
                )
            },
            onShowExitToast = { Toast.makeText(this, "Press back again to exit", Toast.LENGTH_SHORT).show() },
            onExit = { finish() },
        )
    }

    private fun consumePendingCaptureOutcome() {
        val pending = QrCaptureResultBus.consumePending() ?: return
        applyOutcome(
            outcome = pending.outcome,
            returnToCaller = launchedFromExternalScan,
            sourceLabel = pending.sourceLabel,
            recordHistory = false,
        )
    }

    private fun dispatchShizukuAction(snapAfterGrant: Boolean) {
        when (val state = ShizukuAvailabilityResolver.queryCurrentState(this)) {
            ShizukuAvailabilityState.INSTALLED_ALIVE_GRANTED -> {
                uiState = uiState.copy(shizukuState = state)
                executeBackgroundShizukuSnap()
            }
            ShizukuAvailabilityState.INSTALLED_ALIVE_UNGRANTED -> {
                pendingShizukuSnapAfterGrant = snapAfterGrant
                uiState = uiState.copy(
                    shizukuState = state,
                    statusMessage = if (snapAfterGrant) "Requesting Shizuku permission..." else uiState.statusMessage,
                )
                ShizukuAvailabilityResolver.requestPermissionIfNeeded(this)
            }
            ShizukuAvailabilityState.INSTALLED_STOPPED -> {
                uiState = uiState.copy(shizukuState = state, statusMessage = ShizukuAvailabilityResolver.MSG_INSTALLED_STOPPED)
                if (snapAfterGrant) Toast.makeText(this, ShizukuAvailabilityResolver.MSG_INSTALLED_STOPPED, Toast.LENGTH_LONG).show()
                else showMessage(ShizukuAvailabilityResolver.MSG_INSTALLED_STOPPED)
            }
            ShizukuAvailabilityState.NOT_INSTALLED -> {
                uiState = uiState.copy(shizukuState = state, statusMessage = ShizukuAvailabilityResolver.MSG_NOT_INSTALLED)
                if (snapAfterGrant) Toast.makeText(this, ShizukuAvailabilityResolver.MSG_NOT_INSTALLED, Toast.LENGTH_LONG).show()
                else showMessage(ShizukuAvailabilityResolver.MSG_NOT_INSTALLED)
            }
        }
    }

    private fun executeBackgroundShizukuSnap() {
        uiState = uiState.copy(
            isDecoding = true,
            isFlagSecureSuspected = false,
            statusMessage = "Capturing underlying screen via Shizuku...",
        )
        Toast.makeText(this, "Capturing underlying screen...", Toast.LENGTH_SHORT).show()
        moveTaskToBack(true)

        lifecycleScope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    delay(SHIZUKU_BACKGROUND_DELAY_MS)
                    ShizukuScreencapHook.tryCaptureAndDecode()
                }
            }.getOrElse { err ->
                QrPipeOutcome(emptyList(), ScreenQrContract.ERROR_PIPE_READ_FAILED, err.message ?: "Shizuku capture interrupted.")
            }
            applyOutcome(outcome, returnToCaller = launchedFromExternalScan, sourceLabel = "Shizuku Snap")
            if (!QrCaptureResultBus.isScanActivityForeground) {
                QrScreenCaptureIntents.postResultNotification(this@QrScanActivity, outcome, "Shizuku Snap")
                Toast.makeText(this@QrScanActivity, QrScreenCaptureIntents.buildOutcomeSummaryText(outcome), Toast.LENGTH_LONG).show()
            }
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
        when (val action = QrScanStateHelper.parseIncomingIntent(incoming, getString(R.string.flag_secure_notice))) {
            is IncomingQrIntentAction.FlagSecure -> {
                uiState = uiState.copy(isDecoding = false, isFlagSecureSuspected = true, statusMessage = action.message)
            }
            is IncomingQrIntentAction.PreDecoded -> {
                QrScanStateHelper.recordResultsInHistory(historyStore, action.results, action.sourceLabel)
                uiState = uiState.copy(
                    isDecoding = false,
                    isFlagSecureSuspected = false,
                    activeResults = action.results,
                    historyEntries = historyStore.getEntries(),
                    statusMessage = action.detail,
                )
            }
            is IncomingQrIntentAction.DecodeUri -> {
                decodeContentUriAsync(action.uri, sourceLabel = "Shared Image", returnToCaller = action.returnToCaller)
            }
            is IncomingQrIntentAction.StatusOnly -> {
                uiState = uiState.copy(isDecoding = false, isFlagSecureSuspected = false, statusMessage = action.message)
            }
            IncomingQrIntentAction.None -> Unit
        }
    }

    private fun decodeContentUriAsync(
        uri: Uri,
        sourceLabel: String,
        returnToCaller: Boolean = false,
    ) {
        uiState = uiState.copy(
            isDecoding = true,
            isFlagSecureSuspected = false,
            statusMessage = "Decoding $sourceLabel offline...",
        )
        lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                QrPipeReceiver.decodeFromContentUri(contentResolver, uri)
            }
            applyOutcome(outcome, returnToCaller = returnToCaller, sourceLabel = sourceLabel)
        }
    }

    private fun applyOutcome(
        outcome: QrPipeOutcome,
        returnToCaller: Boolean,
        sourceLabel: String,
        recordHistory: Boolean = true,
    ) {
        if (recordHistory) {
            QrScanStateHelper.recordResultsInHistory(historyStore, outcome.results, sourceLabel)
        }
        uiState = QrScanStateHelper.applyOutcomeToUiState(uiState, outcome, historyStore)
        if (returnToCaller) {
            setResult(Activity.RESULT_OK, QrScanStateHelper.buildCallerReplyIntent(outcome))
        }
    }

    private fun showMessage(message: String) {
        lifecycleScope.launch { snackbarHostState.showSnackbar(message) }
    }

    companion object {
        private const val SHIZUKU_BACKGROUND_DELAY_MS = 550L
    }
}
