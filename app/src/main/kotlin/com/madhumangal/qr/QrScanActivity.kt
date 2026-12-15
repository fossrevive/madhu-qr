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
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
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
                QrHomeScreen(
                    state = uiState,
                    snackbarHostState = snackbarHostState,
                    onPickScreenshot = ::launchScreenshotPicker,
                    onScanScreen = ::launchScreenCaptureHandoff,
                    onShizukuSnap = ::triggerShizukuSnap,
                    onPinQsTile = ::requestPinQuickSettingsTile,
                    onShizukuCardClick = ::handleShizukuCardClick,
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
    }

    override fun onStart() {
        super.onStart()
        runCatching { Shizuku.addRequestPermissionResultListener(shizukuPermissionListener) }
        runCatching { Shizuku.addBinderReceivedListener(shizukuBinderListener) }
        runCatching { Shizuku.addBinderDeadListener(shizukuBinderDeadListener) }
    }

    override fun onResume() {
        super.onResume()
        refreshShizukuState()
        uiState = uiState.copy(
            historyEntries = historyStore.getEntries(),
            isHistoryPaused = historyStore.isPaused(),
        )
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
        moveTaskToBack(true)
        startActivity(
            Intent(this, QrMediaProjectionActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }

    private fun triggerShizukuSnap() {
        when (val state = ShizukuAvailabilityResolver.queryCurrentState(this)) {
            ShizukuAvailabilityState.INSTALLED_ALIVE_GRANTED -> {
                uiState = uiState.copy(shizukuState = state)
                executeBackgroundShizukuSnap()
            }
            ShizukuAvailabilityState.INSTALLED_ALIVE_UNGRANTED -> {
                pendingShizukuSnapAfterGrant = true
                uiState = uiState.copy(shizukuState = state, statusMessage = "Requesting Shizuku permission...")
                ShizukuAvailabilityResolver.requestPermissionIfNeeded(this)
            }
            ShizukuAvailabilityState.INSTALLED_STOPPED -> {
                uiState = uiState.copy(shizukuState = state, statusMessage = ShizukuAvailabilityResolver.MSG_INSTALLED_STOPPED)
                Toast.makeText(this, ShizukuAvailabilityResolver.MSG_INSTALLED_STOPPED, Toast.LENGTH_LONG).show()
            }
            ShizukuAvailabilityState.NOT_INSTALLED -> {
                uiState = uiState.copy(shizukuState = state, statusMessage = ShizukuAvailabilityResolver.MSG_NOT_INSTALLED)
                Toast.makeText(this, ShizukuAvailabilityResolver.MSG_NOT_INSTALLED, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun handleShizukuCardClick() {
        when (val state = ShizukuAvailabilityResolver.queryCurrentState(this)) {
            ShizukuAvailabilityState.INSTALLED_ALIVE_GRANTED -> executeBackgroundShizukuSnap()
            ShizukuAvailabilityState.INSTALLED_ALIVE_UNGRANTED -> {
                pendingShizukuSnapAfterGrant = false
                uiState = uiState.copy(shizukuState = state)
                ShizukuAvailabilityResolver.requestPermissionIfNeeded(this)
            }
            ShizukuAvailabilityState.INSTALLED_STOPPED -> {
                uiState = uiState.copy(shizukuState = state, statusMessage = ShizukuAvailabilityResolver.MSG_INSTALLED_STOPPED)
                showMessage(ShizukuAvailabilityResolver.MSG_INSTALLED_STOPPED)
            }
            ShizukuAvailabilityState.NOT_INSTALLED -> {
                uiState = uiState.copy(shizukuState = state, statusMessage = ShizukuAvailabilityResolver.MSG_NOT_INSTALLED)
                showMessage(ShizukuAvailabilityResolver.MSG_NOT_INSTALLED)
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
            val outcome = try {
                withContext(Dispatchers.IO) {
                    delay(SHIZUKU_BACKGROUND_DELAY_MS)
                    ShizukuScreencapHook.tryCaptureAndDecode()
                }
            } catch (err: Throwable) {
                QrPipeOutcome(
                    results = emptyList(),
                    errorCode = ScreenQrContract.ERROR_PIPE_READ_FAILED,
                    detail = err.message ?: "Shizuku capture interrupted.",
                )
            }
            applyOutcome(outcome, returnToCaller = launchedFromExternalScan, sourceLabel = "Shizuku Snap")
            runCatching {
                startActivity(
                    Intent(this@QrScanActivity, QrScanActivity::class.java).apply {
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP
                        )
                    }
                )
            }
            if (outcome.results.isNotEmpty()) {
                Toast.makeText(this@QrScanActivity, "Decoded ${outcome.results.size} QR code(s)", Toast.LENGTH_SHORT).show()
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
        if (incoming.action == ScreenQrContract.ACTION_SCAN_SCREEN_QR) {
            launchedFromExternalScan = true
            uiState = uiState.copy(canReturnToCaller = true)
        }
        val preDecodedJson = incoming.getStringExtra(ScreenQrContract.EXTRA_QR_RESULTS)
        val preError = incoming.getIntExtra(ScreenQrContract.EXTRA_ERROR_CODE, ScreenQrContract.ERROR_NONE)
        val flagSecure = incoming.getBooleanExtra(QrProjectionService.EXTRA_FLAG_SECURE, false)
        val detail = incoming.getStringExtra(QrProjectionService.EXTRA_STATUS_DETAIL)
        val captureSource = incoming.getStringExtra(QrProjectionService.EXTRA_CAPTURE_SOURCE) ?: "Screen Scan"

        if (flagSecure || preError == ScreenQrContract.ERROR_FLAG_SECURE) {
            uiState = uiState.copy(
                isDecoding = false,
                isFlagSecureSuspected = true,
                statusMessage = detail ?: getString(R.string.flag_secure_notice),
            )
            return
        }

        if (!preDecodedJson.isNullOrBlank()) {
            val parsed = QrDecoderEngine.parseResultsJson(preDecodedJson)
            recordResultsInHistory(parsed, captureSource)
            uiState = uiState.copy(
                isDecoding = false,
                isFlagSecureSuspected = false,
                activeResults = parsed,
                historyEntries = historyStore.getEntries(),
                statusMessage = detail ?: "Decoded ${parsed.size} QR symbol(s)",
            )
            return
        }

        val streamUri = QrPipeReceiver.extractStreamUri(incoming)
        if (streamUri != null) {
            val shouldReturn = incoming.action == ScreenQrContract.ACTION_SCAN_SCREEN_QR
            decodeContentUriAsync(streamUri, sourceLabel = "Shared Image", returnToCaller = shouldReturn)
        } else if (incoming.action == ScreenQrContract.ACTION_SCAN_SCREEN_QR) {
            uiState = uiState.copy(
                isFlagSecureSuspected = false,
                statusMessage = "Awaiting screen frame pipe or tap Scan Screen.",
            )
        } else if (preError != ScreenQrContract.ERROR_NONE && detail != null) {
            uiState = uiState.copy(isDecoding = false, isFlagSecureSuspected = false, statusMessage = detail)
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
    ) {
        recordResultsInHistory(outcome.results, sourceLabel)
        uiState = uiState.copy(
            isDecoding = false,
            isFlagSecureSuspected = outcome.isFlagSecureSuspected,
            activeResults = outcome.results,
            historyEntries = historyStore.getEntries(),
            statusMessage = outcome.detail,
        )

        if (returnToCaller) {
            val reply = Intent().apply {
                putExtra(ScreenQrContract.EXTRA_ERROR_CODE, outcome.errorCode)
                if (outcome.results.isNotEmpty()) {
                    putExtra(ScreenQrContract.EXTRA_QR_RESULTS, QrDecoderEngine.serializeResultsJson(outcome.results))
                }
            }
            setResult(Activity.RESULT_OK, reply)
        }
    }

    private fun recordResultsInHistory(results: List<ScreenQrContract.QrResult>, sourceLabel: String) {
        if (results.isEmpty() || historyStore.isPaused()) return
        for (res in results.asReversed()) {
            historyStore.recordScan(res.format, res.payload, sourceLabel)
        }
    }

    private fun showMessage(message: String) {
        lifecycleScope.launch { snackbarHostState.showSnackbar(message) }
    }

    companion object {
        private const val SHIZUKU_BACKGROUND_DELAY_MS = 550L
    }
}
