/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build

/**
 * Handles 1-tap Quick Settings tile pinning on Android 13+ (API 33+)
 * and signals manual guide fallback on API 26-32.
 */
object QrTilePinHelper {

    fun requestPinTile(
        context: Context,
        onStatusMessage: (String) -> Unit,
        onShowManualGuide: () -> Unit,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val statusBarManager = context.getSystemService(StatusBarManager::class.java)
            if (statusBarManager == null) {
                onShowManualGuide()
                return
            }
            statusBarManager.requestAddTileService(
                ComponentName(context, QrTileService::class.java),
                context.getString(R.string.tile_label),
                Icon.createWithResource(context, R.drawable.ic_qr_tile),
                context.mainExecutor,
            ) { resultCode ->
                val message = when (resultCode) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                        "Quick Settings tile added."
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                        "Quick Settings tile is already pinned."
                    else ->
                        "Tile add dismissed. You can pin \"Scan Screen QR\" from Quick Settings edit."
                }
                onStatusMessage(message)
            }
        } else {
            onShowManualGuide()
        }
    }
}
