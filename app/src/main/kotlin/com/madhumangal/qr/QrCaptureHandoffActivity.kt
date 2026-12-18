/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.os.Bundle
import androidx.activity.ComponentActivity
import dev.madhu.contract.ScreenQrContract

/**
 * Translucent, zero-UI handoff activity used only when collapsing Quick Settings for
 * API 30 Accessibility screenshot or active Shizuku capture, minting a BAL-safe return PendingIntent
 * before finishing immediately.
 */
class QrCaptureHandoffActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val engineName = intent?.getStringExtra(EXTRA_CAPTURE_ENGINE)
        val engine = PrimaryCaptureEngine.entries.firstOrNull { it.name == engineName }
            ?: QrCaptureRouter.resolvePrimaryEngine(this)
        val delayMs = intent?.getLongExtra(
            EXTRA_DELAY_MS,
            QrCaptureCountdownPrefs.loadEffectiveDelayMs(this),
        ) ?: QrCaptureCountdownPrefs.loadEffectiveDelayMs(this)
        val sourceLabel = intent?.getStringExtra(EXTRA_SOURCE_LABEL) ?: "Quick Settings Tile"
        val returnPi = QrReturnHelper.buildBalSafeReturnPendingIntent(this)

        when (engine) {
            PrimaryCaptureEngine.ACCESSIBILITY_SCREENSHOT -> {
                val started = QrScreenshotAccessibilityService.captureSingleFrame(
                    delayMs = delayMs,
                    collapseShadeFirst = false,
                    returnPendingIntent = returnPi,
                    sourceLabel = sourceLabel,
                )
                if (!started) {
                    QrCaptureOutcomeDispatcher.publishAndReturn(
                        context = this,
                        outcome = QrPipeOutcome(
                            results = emptyList(),
                            errorCode = ScreenQrContract.ERROR_CANCELLED,
                            detail = "Accessibility screenshot service is unavailable.",
                        ),
                        sourceLabel = sourceLabel,
                        returnPendingIntent = returnPi,
                    )
                }
            }
            PrimaryCaptureEngine.SHIZUKU_SCREENCAP -> {
                QrCaptureRouter.runBackgroundShizukuCapture(
                    context = this,
                    delayMs = delayMs,
                    returnPendingIntent = returnPi,
                    sourceLabel = sourceLabel,
                )
            }
            PrimaryCaptureEngine.MEDIA_PROJECTION_FALLBACK -> {
                startActivity(QrScreenCaptureIntents.buildTileProjectionIntent(this))
            }
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    companion object {
        const val EXTRA_CAPTURE_ENGINE = "capture_engine"
        const val EXTRA_DELAY_MS = "delay_ms"
        const val EXTRA_SOURCE_LABEL = "source_label"
    }
}
