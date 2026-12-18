/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.app.PendingIntent
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import dev.madhu.contract.ScreenQrContract

/**
 * Shared capture result publisher: records scan history, updates the in-process result bus,
 * restores any hidden floating trigger, and performs BAL-safe return or notification fallback.
 */
internal object QrCaptureOutcomeDispatcher {

    private val mainHandler = Handler(Looper.getMainLooper())

    fun publishAndReturn(
        context: Context,
        outcome: QrPipeOutcome,
        sourceLabel: String,
        returnPendingIntent: PendingIntent?,
        allowDirectContextLaunch: Boolean = false,
    ) {
        val appCtx = context.applicationContext
        QrCaptureResultBus.publishOutcome(appCtx, outcome, sourceLabel = sourceLabel)
        QrFloatingTriggerService.restoreBubbleIfActive(appCtx)
        if (QrCaptureResultBus.isScanActivityForeground) return

        val shouldReturn = outcome.errorCode != ScreenQrContract.ERROR_CANCELLED
        val returned = if (shouldReturn) {
            val piSent = if (returnPendingIntent != null) {
                QrReturnHelper.dispatchReturnToQrApp(appCtx, returnPendingIntent)
            } else {
                false
            }
            when {
                piSent -> true
                allowDirectContextLaunch -> runCatching {
                    context.startActivity(QrReturnHelper.buildReturnToAppIntent(appCtx))
                    true
                }.getOrDefault(false)
                else -> QrReturnHelper.dispatchReturnToQrApp(appCtx, null)
            }
        } else {
            false
        }

        if (returned) {
            QrReturnHelper.scheduleFallbackNotificationIfBackground(appCtx, outcome, sourceLabel)
        } else {
            QrScreenCaptureIntents.postResultNotification(appCtx, outcome, sourceLabel = sourceLabel)
            val toastText = QrScreenCaptureIntents.buildOutcomeSummaryText(outcome)
            mainHandler.post {
                Toast.makeText(appCtx, toastText, Toast.LENGTH_LONG).show()
            }
        }
    }
}
