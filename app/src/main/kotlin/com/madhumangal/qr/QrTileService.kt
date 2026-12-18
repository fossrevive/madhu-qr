/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Quick Settings Tile for single-frame screen QR capture.
 * - When "Use predefined tile settings (instant capture on tap)" is OFF (default),
 *   tapping opens Android's native `showDialog(...)` delay picker modal.
 * - When ON, tapping collapses Quick Settings and captures immediately via zero-popup primary paths
 *   or explicit MediaProjection fallback.
 * - Long-pressing opens in-app tile/countdown settings via ACTION_QS_TILE_PREFERENCES.
 */
class QrTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTileMetadata()
    }

    override fun onClick() {
        super.onClick()
        if (shouldShowDialogOnTap(this)) {
            if (isLocked) {
                unlockAndRun { openTileCaptureDialog() }
            } else {
                openTileCaptureDialog()
            }
        } else {
            val delayMs = QrCaptureCountdownPrefs.loadEffectiveDelayMs(this)
            if (isLocked) {
                unlockAndRun { QrCaptureRouter.startTileCapture(this, delayMs) }
            } else {
                QrCaptureRouter.startTileCapture(this, delayMs)
            }
        }
    }

    private fun refreshTileMetadata() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = getString(R.string.tile_label)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val delayLabel = QrCaptureCountdownPrefs.loadConfig(this@QrTileService).formatBadge()
                val instant = QrCaptureCountdownPrefs.isPredefinedTileInstantCaptureEnabled(this@QrTileService)
                subtitle = if (instant) "Instant • $delayLabel" else "Prompt • $delayLabel"
            }
            updateTile()
        }
    }

    private fun openTileCaptureDialog() {
        val dialog = QrTileDialogHelper.buildQuickCaptureDialog(
            context = this,
            engine = QrCaptureRouter.resolvePrimaryEngine(this),
            initialConfig = QrCaptureCountdownPrefs.loadConfig(this),
            initialCustomMs = QrCaptureCountdownPrefs.loadCustomMs(this),
            onScanNow = { selectedDelayMs ->
                refreshTileMetadata()
                QrCaptureRouter.startTileCapture(this, selectedDelayMs)
            },
        )
        val shown = runCatching { showDialog(dialog) }.isSuccess
        if (!shown) {
            QrCaptureRouter.startTileCapture(this, QrCaptureCountdownPrefs.loadEffectiveDelayMs(this))
        }
    }

    companion object {
        internal fun shouldShowDialogOnTap(context: Context): Boolean =
            !QrCaptureCountdownPrefs.isPredefinedTileInstantCaptureEnabled(context)
    }
}
