/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/**
 * BAL-safe return-to-QR-app helper for Android 14–16.
 * Foreground activities mint a creator-opted-in PendingIntent before backgrounding or finishing,
 * and background capture completion invokes PendingIntent.send() with sender BAL opt-in plus
 * a delayed notification fallback if an OEM policy blocks foregrounding.
 */
object QrReturnHelper {

    const val EXTRA_CAPTURE_RETURN = "capture_return"
    private const val RETURN_PENDING_REQUEST_CODE = 7030
    private const val FALLBACK_CHECK_DELAY_MS = 450L

    fun buildReturnToAppIntent(context: Context): Intent =
        Intent(context, QrScanActivity::class.java).apply {
            setPackage(context.packageName)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
            putExtra(EXTRA_CAPTURE_RETURN, true)
        }

    internal fun buildCreatorOptionsBundle(): Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        val options = ActivityOptions.makeBasic()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            options.setPendingIntentCreatorBackgroundActivityStartMode(
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
            )
        } else {
            options.setPendingIntentBackgroundActivityStartMode(
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
            )
        }
        return options.toBundle()
    }

    internal fun buildSenderOptionsBundle(): Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        val options = ActivityOptions.makeBasic()
        options.setPendingIntentBackgroundActivityStartMode(
            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
        )
        return options.toBundle()
    }

    fun buildBalSafeReturnPendingIntent(
        context: Context,
        requestCode: Int = RETURN_PENDING_REQUEST_CODE,
    ): PendingIntent = PendingIntent.getActivity(
        context,
        requestCode,
        buildReturnToAppIntent(context),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        buildCreatorOptionsBundle(),
    )

    fun dispatchReturnToQrApp(
        context: Context,
        returnPendingIntent: PendingIntent?,
    ): Boolean {
        val target = returnPendingIntent ?: buildBalSafeReturnPendingIntent(context)
        return runCatching {
            target.send(context, 0, null, null, null, null, buildSenderOptionsBundle())
            true
        }.getOrDefault(false)
    }

    fun scheduleFallbackNotificationIfBackground(
        context: Context,
        outcome: QrPipeOutcome,
        sourceLabel: String,
        delayMs: Long = FALLBACK_CHECK_DELAY_MS,
    ) {
        val appCtx = context.applicationContext
        Handler(Looper.getMainLooper()).postDelayed({
            if (!QrCaptureResultBus.isScanActivityForeground) {
                QrScreenCaptureIntents.postResultNotification(appCtx, outcome, sourceLabel)
                Toast.makeText(
                    appCtx,
                    QrScreenCaptureIntents.buildOutcomeSummaryText(outcome),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }, delayMs)
    }
}
