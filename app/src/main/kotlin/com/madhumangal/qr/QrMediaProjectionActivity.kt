/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import dev.madhu.contract.ScreenQrContract

/**
 * Translucent consent prompt for one-shot Quick Settings Tile or background-handoff
 * MediaProjection capture. Displays FLAG_SECURE notice via result when protected apps block pixels.
 */
class QrMediaProjectionActivity : ComponentActivity() {

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(this, QrProjectionService::class.java).apply {
                putExtra(QrProjectionService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(QrProjectionService.EXTRA_DATA_INTENT, result.data)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
        } else {
            val cancelIntent = Intent(this, QrScanActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
                putExtra(ScreenQrContract.EXTRA_ERROR_CODE, ScreenQrContract.ERROR_CANCELLED)
                putExtra(QrProjectionService.EXTRA_STATUS_DETAIL, "Screen capture cancelled.")
            }
            startActivity(cancelIntent)
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = getSystemService(MediaProjectionManager::class.java)
        if (manager == null) {
            finish()
            return
        }
        projectionLauncher.launch(manager.createScreenCaptureIntent())
    }
}
