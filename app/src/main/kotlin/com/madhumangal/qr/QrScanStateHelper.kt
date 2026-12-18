/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.content.Intent
import android.net.Uri
import android.service.quicksettings.TileService
import com.madhumangal.qr.ui.QrUiState
import dev.madhu.contract.ScreenQrContract

internal sealed interface IncomingQrIntentAction {
    data object OpenTileCountdownSettings : IncomingQrIntentAction
    data class FlagSecure(val message: String) : IncomingQrIntentAction
    data class PreDecoded(
        val results: List<ScreenQrContract.QrResult>,
        val detail: String,
        val sourceLabel: String,
    ) : IncomingQrIntentAction

    data class DecodeUri(
        val uri: Uri,
        val returnToCaller: Boolean,
    ) : IncomingQrIntentAction

    data class StatusOnly(val message: String) : IncomingQrIntentAction
    data object None : IncomingQrIntentAction
}

internal object QrScanStateHelper {

    fun parseIncomingIntent(
        incoming: Intent?,
        flagSecureNotice: String,
    ): IncomingQrIntentAction {
        if (incoming == null) return IncomingQrIntentAction.None
        if (incoming.action == TileService.ACTION_QS_TILE_PREFERENCES) {
            return IncomingQrIntentAction.OpenTileCountdownSettings
        }
        val preDecodedJson = incoming.getStringExtra(ScreenQrContract.EXTRA_QR_RESULTS)
        val preError = incoming.getIntExtra(ScreenQrContract.EXTRA_ERROR_CODE, ScreenQrContract.ERROR_NONE)
        val flagSecure = incoming.getBooleanExtra(QrProjectionService.EXTRA_FLAG_SECURE, false)
        val detail = incoming.getStringExtra(QrProjectionService.EXTRA_STATUS_DETAIL)
        val captureSource = incoming.getStringExtra(QrProjectionService.EXTRA_CAPTURE_SOURCE) ?: "Screen Scan"

        if (flagSecure || preError == ScreenQrContract.ERROR_FLAG_SECURE) {
            return IncomingQrIntentAction.FlagSecure(detail ?: flagSecureNotice)
        }
        if (!preDecodedJson.isNullOrBlank()) {
            val parsed = QrDecoderEngine.parseResultsJson(preDecodedJson)
            return IncomingQrIntentAction.PreDecoded(
                results = parsed,
                detail = detail ?: "Decoded ${parsed.size} QR symbol(s)",
                sourceLabel = captureSource,
            )
        }
        val streamUri = QrPipeReceiver.extractStreamUri(incoming)
        if (streamUri != null) {
            return IncomingQrIntentAction.DecodeUri(
                uri = streamUri,
                returnToCaller = incoming.action == ScreenQrContract.ACTION_SCAN_SCREEN_QR,
            )
        }
        if (incoming.action == ScreenQrContract.ACTION_SCAN_SCREEN_QR) {
            return IncomingQrIntentAction.StatusOnly("Awaiting screen frame pipe or tap Scan Screen.")
        }
        if (preError != ScreenQrContract.ERROR_NONE && detail != null) {
            return IncomingQrIntentAction.StatusOnly(detail)
        }
        return IncomingQrIntentAction.None
    }

    fun recordResultsInHistory(
        historyStore: QrScanHistoryStore,
        results: List<ScreenQrContract.QrResult>,
        sourceLabel: String,
    ) {
        if (results.isEmpty() || historyStore.isPaused()) return
        for (res in results.asReversed()) {
            historyStore.recordScan(res.format, res.payload, sourceLabel)
        }
    }

    fun applyOutcomeToUiState(
        current: QrUiState,
        outcome: QrPipeOutcome,
        historyStore: QrScanHistoryStore,
    ): QrUiState = current.copy(
        isDecoding = false,
        isFlagSecureSuspected = outcome.isFlagSecureSuspected,
        activeResults = outcome.results,
        historyEntries = historyStore.getEntries(),
        statusMessage = outcome.detail,
    )

    fun buildCallerReplyIntent(outcome: QrPipeOutcome): Intent = Intent().apply {
        putExtra(ScreenQrContract.EXTRA_ERROR_CODE, outcome.errorCode)
        if (outcome.results.isNotEmpty()) {
            putExtra(ScreenQrContract.EXTRA_QR_RESULTS, QrDecoderEngine.serializeResultsJson(outcome.results))
        }
    }

    fun resolveBackNavigation(
        uiState: QrUiState,
        launchedFromExternalScan: Boolean,
        nowMs: Long,
        backPressTracker: BackPressExitTracker,
        onDismissModal: (QrUiState) -> Unit,
        onClearResults: () -> Unit,
        onShowExitToast: () -> Unit,
        onExit: () -> Unit,
    ) {
        when {
            uiState.showThemeDialog -> onDismissModal(uiState.copy(showThemeDialog = false))
            uiState.showCountdownDialog -> onDismissModal(uiState.copy(showCountdownDialog = false))
            uiState.showShizukuDialog -> onDismissModal(uiState.copy(showShizukuDialog = false))
            uiState.showFallbackPromptDialog -> onDismissModal(uiState.copy(showFallbackPromptDialog = false))
            uiState.showSuggestionsSheet -> onDismissModal(uiState.copy(showSuggestionsSheet = false))
            uiState.showTileGuideDialog -> onDismissModal(uiState.copy(showTileGuideDialog = false))
            launchedFromExternalScan -> onExit()
            uiState.activeResults.isNotEmpty() || uiState.isFlagSecureSuspected -> onClearResults()
            backPressTracker.onBackPressed(nowMs) -> onExit()
            else -> onShowExitToast()
        }
    }

    fun applyIncomingActionToUiState(
        current: QrUiState,
        action: IncomingQrIntentAction,
        historyStore: QrScanHistoryStore,
        onDecodeUri: (Uri, Boolean) -> Unit,
    ): QrUiState = when (action) {
        IncomingQrIntentAction.OpenTileCountdownSettings -> current.copy(showCountdownDialog = true)
        is IncomingQrIntentAction.FlagSecure ->
            current.copy(isDecoding = false, isFlagSecureSuspected = true, statusMessage = action.message)
        is IncomingQrIntentAction.PreDecoded -> {
            recordResultsInHistory(historyStore, action.results, action.sourceLabel)
            current.copy(
                isDecoding = false,
                isFlagSecureSuspected = false,
                activeResults = action.results,
                historyEntries = historyStore.getEntries(),
                statusMessage = action.detail,
            )
        }
        is IncomingQrIntentAction.DecodeUri -> {
            onDecodeUri(action.uri, action.returnToCaller)
            current
        }
        is IncomingQrIntentAction.StatusOnly ->
            current.copy(isDecoding = false, isFlagSecureSuspected = false, statusMessage = action.message)
        IncomingQrIntentAction.None -> current
    }
}
