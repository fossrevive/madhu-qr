/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.accessibilityservice.AccessibilityService
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import androidx.annotation.RequiresApi
import dev.madhu.contract.ScreenQrContract
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Optional, screenshot-only AccessibilityService for zero-popup single-frame QR capture
 * on Android 11+ (API 30+).
 *
 * Privacy guarantee:
 * - Declares `android:canRetrieveWindowContent="false"` and subscribes to zero event types.
 * - [onAccessibilityEvent] is an intentional no-op; never reads UI text, windows, or keystrokes.
 * - Only invoked explicitly on user tap (QS Tile, Floating Trigger, or Capture Screen QR).
 */
class QrScreenshotAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val decodeExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Deliberately no-op: zero window, UI tree, or text inspection.
    }

    override fun onInterrupt() {
        // Deliberately no-op.
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (activeInstance === this) {
            activeInstance = null
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        mainHandler.removeCallbacksAndMessages(null)
        decodeExecutor.shutdownNow()
        super.onDestroy()
    }

    internal fun scheduleSingleFrameCapture(
        delayMs: Long,
        collapseShadeFirst: Boolean,
        returnPendingIntent: PendingIntent?,
        sourceLabel: String,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val collapsedViaGlobalAction = collapseShadeFirst &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE) }.getOrDefault(false)

        val baseDelay = QrCaptureCountdownPrefs.resolveServiceSettleDelayMs(delayMs)
        val settleDelay = if (collapsedViaGlobalAction) {
            maxOf(SHADE_COLLAPSE_SETTLE_MS, baseDelay)
        } else {
            baseDelay
        }
        mainHandler.postDelayed({
            executeTakeScreenshot(returnPendingIntent = returnPendingIntent, sourceLabel = sourceLabel)
        }, settleDelay)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun executeTakeScreenshot(
        returnPendingIntent: PendingIntent?,
        sourceLabel: String,
    ) {
        runCatching {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                decodeExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val outcome = decodeScreenshotResult(screenshot)
                        mainHandler.post {
                            QrCaptureOutcomeDispatcher.publishAndReturn(
                                context = this@QrScreenshotAccessibilityService,
                                outcome = outcome,
                                sourceLabel = sourceLabel,
                                returnPendingIntent = returnPendingIntent,
                                allowDirectContextLaunch = true,
                            )
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        val outcome = mapScreenshotFailure(
                            errorCode = errorCode,
                            flagSecureNotice = getString(R.string.flag_secure_notice),
                        )
                        mainHandler.post {
                            QrCaptureOutcomeDispatcher.publishAndReturn(
                                context = this@QrScreenshotAccessibilityService,
                                outcome = outcome,
                                sourceLabel = sourceLabel,
                                returnPendingIntent = returnPendingIntent,
                                allowDirectContextLaunch = true,
                            )
                        }
                    }
                },
            )
        }.onFailure { err ->
            val outcome = QrPipeOutcome(
                results = emptyList(),
                errorCode = ScreenQrContract.ERROR_PIPE_READ_FAILED,
                detail = err.message ?: "Accessibility screenshot request failed.",
            )
            QrCaptureOutcomeDispatcher.publishAndReturn(
                context = this,
                outcome = outcome,
                sourceLabel = sourceLabel,
                returnPendingIntent = returnPendingIntent,
                allowDirectContextLaunch = true,
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun decodeScreenshotResult(screenshot: ScreenshotResult): QrPipeOutcome {
        val hardwareBuffer = screenshot.hardwareBuffer
        return try {
            val hardwareBitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, screenshot.colorSpace)
                ?: return QrPipeOutcome(
                    results = emptyList(),
                    errorCode = ScreenQrContract.ERROR_PIPE_READ_FAILED,
                    detail = "Unable to access screenshot pixels.",
                )
            try {
                QrPipeReceiver.decodeBitmapWithFlagSecureCheck(hardwareBitmap)
            } finally {
                hardwareBitmap.recycle()
            }
        } catch (t: Throwable) {
            QrPipeOutcome(
                results = emptyList(),
                errorCode = ScreenQrContract.ERROR_PIPE_READ_FAILED,
                detail = t.message ?: "Failed to decode captured screenshot.",
            )
        } finally {
            runCatching { hardwareBuffer.close() }
        }
    }

    companion object {
        private const val SHADE_COLLAPSE_SETTLE_MS = 350L
        private const val EXTRA_SETTINGS_FRAGMENT_ARG_KEY = ":settings:fragment_args_key"
        private const val EXTRA_SETTINGS_SHOW_FRAGMENT_ARGS = ":settings:show_fragment_args"

        @Volatile
        private var activeInstance: QrScreenshotAccessibilityService? = null

        fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

        fun isReady(): Boolean = isSupported() && activeInstance != null

        fun isEnabledInSettings(context: Context): Boolean {
            if (!isSupported()) return false
            if (activeInstance != null) return true
            val enabledRaw = runCatching {
                Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                )
            }.getOrNull().orEmpty()
            if (enabledRaw.isBlank()) return false
            val component = ComponentName(context, QrScreenshotAccessibilityService::class.java)
            val full = component.flattenToString()
            val short = component.flattenToShortString()
            return enabledRaw.split(':').any { token ->
                token.equals(full, ignoreCase = true) || token.equals(short, ignoreCase = true)
            }
        }

        fun buildAccessibilitySettingsIntent(context: Context): Intent {
            val componentName = ComponentName(context, QrScreenshotAccessibilityService::class.java)
                .flattenToString()
            return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                putExtra(EXTRA_SETTINGS_FRAGMENT_ARG_KEY, componentName)
                putExtra(
                    EXTRA_SETTINGS_SHOW_FRAGMENT_ARGS,
                    Bundle().apply { putString(EXTRA_SETTINGS_FRAGMENT_ARG_KEY, componentName) },
                )
            }
        }

        fun captureSingleFrame(
            delayMs: Long,
            collapseShadeFirst: Boolean,
            returnPendingIntent: PendingIntent?,
            sourceLabel: String,
        ): Boolean {
            if (!isSupported()) return false
            val service = activeInstance ?: return false
            service.scheduleSingleFrameCapture(
                delayMs = delayMs,
                collapseShadeFirst = collapseShadeFirst,
                returnPendingIntent = returnPendingIntent,
                sourceLabel = sourceLabel,
            )
            return true
        }

        internal fun mapScreenshotFailure(
            errorCode: Int,
            flagSecureNotice: String,
        ): QrPipeOutcome = when (errorCode) {
            ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> QrPipeOutcome(
                results = emptyList(),
                errorCode = ScreenQrContract.ERROR_FLAG_SECURE,
                detail = flagSecureNotice,
                isFlagSecureSuspected = true,
            )
            ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> QrPipeOutcome(
                results = emptyList(),
                errorCode = ScreenQrContract.ERROR_PIPE_READ_FAILED,
                detail = "Screenshot throttled by Android; wait a moment and try again.",
            )
            ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> QrPipeOutcome(
                results = emptyList(),
                errorCode = ScreenQrContract.ERROR_CANCELLED,
                detail = "Enable Madhu QR Screenshot in Accessibility Settings for popup-free capture.",
            )
            else -> QrPipeOutcome(
                results = emptyList(),
                errorCode = ScreenQrContract.ERROR_PIPE_READ_FAILED,
                detail = "Screenshot capture failed (code $errorCode).",
            )
        }
    }
}
