/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.core.app.NotificationCompat
import dev.madhu.contract.ScreenQrContract
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PendingQrCapture(
    val outcome: QrPipeOutcome,
    val sourceLabel: String,
)

/**
 * Tracks double-back presses within [windowMs] (default 2s) on root screens.
 */
class BackPressExitTracker(
    private val windowMs: Long = DEFAULT_EXIT_WINDOW_MS,
) {
    private var lastBackPressMs: Long = Long.MIN_VALUE

    fun onBackPressed(nowMs: Long): Boolean {
        val elapsed = nowMs - lastBackPressMs
        if (lastBackPressMs != Long.MIN_VALUE && elapsed in 0..windowMs) {
            lastBackPressMs = Long.MIN_VALUE
            return true
        }
        lastBackPressMs = nowMs
        return false
    }

    fun reset() {
        lastBackPressMs = Long.MIN_VALUE
    }

    companion object {
        const val DEFAULT_EXIT_WINDOW_MS = 2_000L
    }
}

/**
 * In-process capture result bus so background services never need to trigger Android 15 BAL_BLOCK
 * by calling startActivity() after capture finishes.
 */
object QrCaptureResultBus {
    @Volatile
    var isScanActivityForeground: Boolean = false

    private val _pendingOutcome = MutableStateFlow<PendingQrCapture?>(null)
    val pendingOutcome: StateFlow<PendingQrCapture?> = _pendingOutcome.asStateFlow()

    fun publishOutcome(
        context: Context,
        outcome: QrPipeOutcome,
        sourceLabel: String,
    ) {
        if (outcome.results.isNotEmpty()) {
            val store = QrScanHistoryStore(context.applicationContext)
            if (!store.isPaused()) {
                for (res in outcome.results.asReversed()) {
                    store.recordScan(res.format, res.payload, sourceLabel)
                }
            }
        }
        _pendingOutcome.value = PendingQrCapture(outcome = outcome, sourceLabel = sourceLabel)
    }

    fun consumePending(): PendingQrCapture? {
        val current = _pendingOutcome.value ?: return null
        _pendingOutcome.value = null
        return current
    }

    internal fun clearForTest() {
        isScanActivityForeground = false
        _pendingOutcome.value = null
    }
}

/**
 * Resolves MediaProjection consent, QS tile, and notification PendingIntents safely
 * without triggering Android 15 BAL_BLOCK (102) or unresolved launch intent (-91).
 */
object QrScreenCaptureIntents {
    private const val RESULT_CHANNEL_ID = "madhu_qr_results"
    private const val RESULT_NOTIF_ID = 702
    private const val RESULT_PENDING_REQUEST_CODE = 7020

    fun canResolveActivity(context: Context, intent: Intent): Boolean {
        val pm = context.packageManager
        val flags = if (intent.component != null) 0 else PackageManager.MATCH_DEFAULT_ONLY
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(flags.toLong())) != null
        } else {
            @Suppress("DEPRECATION")
            pm.resolveActivity(intent, flags) != null
        }
    }

    fun buildMediaProjectionConsentIntent(context: Context): Intent? {
        val manager = context.getSystemService(MediaProjectionManager::class.java) ?: return null
        val intent = runCatching { manager.createScreenCaptureIntent() }.getOrNull() ?: return null
        // Intent.resolveActivity() short-circuits when component != null; query PackageManager directly.
        return intent.takeIf { canResolveActivity(context, it) }
    }

    fun buildTileProjectionIntent(context: Context): Intent =
        Intent(context, QrMediaProjectionActivity::class.java).apply {
            setPackage(context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

    fun buildResultActivityIntent(
        context: Context,
        outcome: QrPipeOutcome,
        sourceLabel: String,
    ): Intent = Intent(context, QrScanActivity::class.java).apply {
        setPackage(context.packageName)
        addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP,
        )
        putExtra(ScreenQrContract.EXTRA_ERROR_CODE, outcome.errorCode)
        putExtra(QrProjectionService.EXTRA_STATUS_DETAIL, outcome.detail)
        putExtra(QrProjectionService.EXTRA_FLAG_SECURE, outcome.isFlagSecureSuspected)
        putExtra(QrProjectionService.EXTRA_CAPTURE_SOURCE, sourceLabel)
        if (outcome.results.isNotEmpty()) {
            putExtra(ScreenQrContract.EXTRA_QR_RESULTS, QrDecoderEngine.serializeResultsJson(outcome.results))
        }
    }

    fun buildOutcomeSummaryText(outcome: QrPipeOutcome): String = when {
        outcome.results.isNotEmpty() -> {
            val first = outcome.results.first().payload.replace('\n', ' ').take(48)
            if (outcome.results.size == 1) {
                "QR decoded ($first) — open Madhu QR"
            } else {
                "Decoded ${outcome.results.size} QR codes — open Madhu QR"
            }
        }
        outcome.isFlagSecureSuspected -> "Screen protected by FLAG_SECURE; capture blocked."
        else -> outcome.detail
    }

    fun postResultNotification(
        context: Context,
        outcome: QrPipeOutcome,
        sourceLabel: String,
    ) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            nm.createNotificationChannel(
                NotificationChannel(
                    RESULT_CHANNEL_ID,
                    "Screen QR Results",
                    NotificationManager.IMPORTANCE_HIGH,
                )
            )
            val openIntent = buildResultActivityIntent(context, outcome, sourceLabel)
            val contentPi = PendingIntent.getActivity(
                context,
                RESULT_PENDING_REQUEST_CODE,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val title = if (outcome.results.isNotEmpty()) {
                "Decoded ${outcome.results.size} QR code(s)"
            } else {
                "Madhu QR Screen Scan"
            }
            val body = outcome.results.firstOrNull()?.payload ?: outcome.detail
            val notif = NotificationCompat.Builder(context, RESULT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_qr_tile)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(contentPi)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            nm.notify(RESULT_NOTIF_ID, notif)
        }
    }

    fun cancelResultNotification(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching { nm.cancel(RESULT_NOTIF_ID) }
    }
}
