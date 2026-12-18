/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import android.widget.Toast
import dev.madhu.contract.ScreenQrContract
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class PrimaryCaptureEngine(
    val shortLabel: String,
    val isZeroPopup: Boolean,
) {
    ACCESSIBILITY_SCREENSHOT("Screenshot (Accessibility)", isZeroPopup = true),
    SHIZUKU_SCREENCAP("Shizuku Screencap", isZeroPopup = true),
    MEDIA_PROJECTION_FALLBACK("Screen Cast Fallback", isZeroPopup = false),
}

/**
 * Routes single-frame screen QR capture through the zero-popup primary paths first
 * (Android 11+ AccessibilityService.takeScreenshot, then active granted Shizuku screencap),
 * keeping MediaProjection strictly as an explicit fallback when neither is enabled.
 */
internal object QrCaptureRouter {

    private const val TILE_HANDOFF_REQUEST_CODE = 7002
    private const val MIN_BACKGROUND_SETTLE_MS = 300L
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun resolvePrimaryEngine(
        isAccessibilityReady: Boolean,
        isShizukuReady: Boolean,
    ): PrimaryCaptureEngine = when {
        isAccessibilityReady -> PrimaryCaptureEngine.ACCESSIBILITY_SCREENSHOT
        isShizukuReady -> PrimaryCaptureEngine.SHIZUKU_SCREENCAP
        else -> PrimaryCaptureEngine.MEDIA_PROJECTION_FALLBACK
    }

    fun resolvePrimaryEngine(context: Context): PrimaryCaptureEngine = resolvePrimaryEngine(
        isAccessibilityReady = QrScreenshotAccessibilityService.isReady(),
        isShizukuReady = ShizukuAvailabilityResolver.isReadySilently(context),
    )

    fun buildTileHandoffIntent(
        context: Context,
        engine: PrimaryCaptureEngine,
        delayMs: Long,
        sourceLabel: String,
    ): Intent = Intent(context, QrCaptureHandoffActivity::class.java).apply {
        setPackage(context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        putExtra(QrCaptureHandoffActivity.EXTRA_CAPTURE_ENGINE, engine.name)
        putExtra(QrCaptureHandoffActivity.EXTRA_DELAY_MS, delayMs)
        putExtra(QrCaptureHandoffActivity.EXTRA_SOURCE_LABEL, sourceLabel)
    }

    fun startTileCapture(
        tileService: TileService,
        delayMs: Long,
    ) {
        val engine = resolvePrimaryEngine(tileService)
        when (engine) {
            PrimaryCaptureEngine.ACCESSIBILITY_SCREENSHOT -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    QrScreenshotAccessibilityService.captureSingleFrame(
                        delayMs = delayMs,
                        collapseShadeFirst = true,
                        returnPendingIntent = null,
                        sourceLabel = "Quick Settings Tile",
                    )
                ) {
                    return
                }
                val handoff = buildTileHandoffIntent(
                    context = tileService,
                    engine = PrimaryCaptureEngine.ACCESSIBILITY_SCREENSHOT,
                    delayMs = delayMs,
                    sourceLabel = "Quick Settings Tile",
                )
                collapseAndLaunchActivity(tileService, handoff)
            }
            PrimaryCaptureEngine.SHIZUKU_SCREENCAP -> {
                val handoff = buildTileHandoffIntent(
                    context = tileService,
                    engine = PrimaryCaptureEngine.SHIZUKU_SCREENCAP,
                    delayMs = delayMs,
                    sourceLabel = "Quick Settings Tile",
                )
                collapseAndLaunchActivity(tileService, handoff)
            }
            PrimaryCaptureEngine.MEDIA_PROJECTION_FALLBACK -> {
                val projectionIntent = QrScreenCaptureIntents.buildTileProjectionIntent(tileService)
                collapseAndLaunchActivity(tileService, projectionIntent)
            }
        }
    }

    fun startFloatingTriggerCapture(
        context: Context,
        delayMs: Long,
    ) {
        when (resolvePrimaryEngine(context)) {
            PrimaryCaptureEngine.ACCESSIBILITY_SCREENSHOT -> {
                val started = QrScreenshotAccessibilityService.captureSingleFrame(
                    delayMs = delayMs,
                    collapseShadeFirst = false,
                    returnPendingIntent = null,
                    sourceLabel = "Floating Trigger",
                )
                if (!started) {
                    QrFloatingTriggerService.restoreBubbleIfActive(context)
                }
            }
            PrimaryCaptureEngine.SHIZUKU_SCREENCAP -> {
                runBackgroundShizukuCapture(
                    context = context,
                    delayMs = delayMs,
                    returnPendingIntent = null,
                    sourceLabel = "Floating Trigger",
                )
            }
            PrimaryCaptureEngine.MEDIA_PROJECTION_FALLBACK -> {
                val launchIntent = QrScreenCaptureIntents.buildTileProjectionIntent(context)
                val launched = runCatching { context.startActivity(launchIntent) }.isSuccess
                if (!launched) {
                    QrFloatingTriggerService.restoreBubbleIfActive(context)
                }
            }
        }
    }

    fun runBackgroundShizukuCapture(
        context: Context,
        delayMs: Long,
        returnPendingIntent: PendingIntent?,
        sourceLabel: String,
    ) {
        val appCtx = context.applicationContext
        val boundedDelay = maxOf(
            MIN_BACKGROUND_SETTLE_MS,
            delayMs.coerceIn(0L, QrCaptureCountdownPrefs.MAX_CUSTOM_DELAY_MS),
        )
        backgroundScope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    delay(boundedDelay)
                    ShizukuScreencapHook.tryCaptureAndDecode()
                }
            }.getOrElse { err ->
                QrPipeOutcome(
                    results = emptyList(),
                    errorCode = ScreenQrContract.ERROR_PIPE_READ_FAILED,
                    detail = err.message ?: "Shizuku capture interrupted.",
                )
            }
            QrCaptureOutcomeDispatcher.publishAndReturn(
                context = appCtx,
                outcome = outcome,
                sourceLabel = sourceLabel,
                returnPendingIntent = returnPendingIntent,
                allowDirectContextLaunch = false,
            )
        }
    }

    private fun collapseAndLaunchActivity(tileService: TileService, intent: Intent) {
        if (!QrScreenCaptureIntents.canResolveActivity(tileService, intent)) {
            Toast.makeText(tileService, "Screen QR capture launcher is unavailable.", Toast.LENGTH_SHORT).show()
            return
        }
        val launched = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    tileService,
                    TILE_HANDOFF_REQUEST_CODE,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                tileService.startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                tileService.startActivityAndCollapse(intent)
            }
        }.isSuccess
        if (!launched) {
            Toast.makeText(
                tileService,
                "Unable to open screen capture; open Madhu QR directly.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }
}
