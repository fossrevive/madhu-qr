/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

/**
 * Quick Settings Tile launching one-shot MediaProjection screen QR capture.
 * Operates with zero CAMERA, STORAGE, or AccessibilityService permissions.
 */
class QrTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = getString(R.string.tile_label)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val delayLabel = QrCaptureCountdownPrefs.loadConfig(this@QrTileService).formatBadge()
                subtitle = "Delay: $delayLabel"
            }
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = QrScreenCaptureIntents.buildTileProjectionIntent(this)
        if (!QrScreenCaptureIntents.canResolveActivity(this, intent)) {
            Toast.makeText(this, "Screen QR capture launcher is unavailable.", Toast.LENGTH_SHORT).show()
            return
        }
        if (isLocked) {
            unlockAndRun { launchProjectionActivity(intent) }
        } else {
            launchProjectionActivity(intent)
        }
    }

    private fun launchProjectionActivity(intent: Intent) {
        val launched = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this,
                    TILE_REQUEST_CODE,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }.isSuccess
        if (!launched) {
            Toast.makeText(this, "Unable to open screen capture prompt; open Madhu QR directly.", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val TILE_REQUEST_CODE = 7001
    }
}
