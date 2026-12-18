/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import dev.madhu.contract.ScreenQrContract

/**
 * Translucent consent prompt for one-shot Quick Settings Tile MediaProjection capture.
 * Completes foreground consent before handing off to QrProjectionService without BAL_BLOCK.
 */
class QrMediaProjectionActivity : ComponentActivity() {

    private var consentLaunched = false

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val returnPendingIntent = QrReturnHelper.buildBalSafeReturnPendingIntent(this)
            val countdownDelayMs = QrCaptureCountdownPrefs.loadEffectiveDelayMs(this)
            val serviceIntent = Intent(this, QrProjectionService::class.java).apply {
                putExtra(QrProjectionService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(QrProjectionService.EXTRA_DATA_INTENT, result.data)
                putExtra(QrProjectionService.EXTRA_RETURN_PENDING_INTENT, returnPendingIntent)
                putExtra(QrProjectionService.EXTRA_COUNTDOWN_DELAY_MS, countdownDelayMs)
            }
            val started = runCatching {
                ContextCompat.startForegroundService(this, serviceIntent)
            }.isSuccess
            if (!started) {
                val failOutcome = QrPipeOutcome(
                    results = emptyList(),
                    errorCode = ScreenQrContract.ERROR_PIPE_READ_FAILED,
                    detail = "Unable to start screen capture service.",
                )
                QrCaptureResultBus.publishOutcome(this, failOutcome, "Screen Scan")
                QrFloatingTriggerService.restoreBubbleIfActive(this)
                Toast.makeText(this, failOutcome.detail, Toast.LENGTH_SHORT).show()
            }
        } else {
            val cancelOutcome = QrPipeOutcome(
                results = emptyList(),
                errorCode = ScreenQrContract.ERROR_CANCELLED,
                detail = "Screen capture cancelled.",
            )
            QrCaptureResultBus.publishOutcome(this, cancelOutcome, "Screen Scan")
            QrFloatingTriggerService.restoreBubbleIfActive(this)
            Toast.makeText(this, cancelOutcome.detail, Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        consentLaunched = savedInstanceState?.getBoolean(KEY_CONSENT_LAUNCHED, false) ?: false
        if (consentLaunched) return

        val captureIntent = QrScreenCaptureIntents.buildMediaProjectionConsentIntent(this)
        if (captureIntent == null) {
            val unavailableOutcome = QrPipeOutcome(
                results = emptyList(),
                errorCode = ScreenQrContract.ERROR_PIPE_READ_FAILED,
                detail = "Screen capture consent dialog is unavailable on this device.",
            )
            QrCaptureResultBus.publishOutcome(this, unavailableOutcome, "Screen Scan")
            Toast.makeText(this, unavailableOutcome.detail, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val launched = runCatching {
            consentLaunched = true
            projectionLauncher.launch(captureIntent)
        }.isSuccess
        if (!launched) {
            val launchError = QrPipeOutcome(
                results = emptyList(),
                errorCode = ScreenQrContract.ERROR_PIPE_READ_FAILED,
                detail = "Failed to launch screen capture consent prompt.",
            )
            QrCaptureResultBus.publishOutcome(this, launchError, "Screen Scan")
            Toast.makeText(this, launchError.detail, Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_CONSENT_LAUNCHED, consentLaunched)
    }

    companion object {
        private const val KEY_CONSENT_LAUNCHED = "consent_launched"
    }
}
