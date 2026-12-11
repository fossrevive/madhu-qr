/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import rikka.shizuku.Shizuku

enum class ShizukuHookStatus {
    UNAVAILABLE,
    UNAUTHORIZED,
    READY,
}

/**
 * Optional power-user screencap hook backed by Shizuku (`screencap -p`).
 * Gracefully unavailable when Shizuku is not running or not authorized.
 */
object ShizukuScreencapHook {

    val SCREENCAP_COMMAND = arrayOf("screencap", "-p")
    private const val MAX_PNG_BYTES = 16 * 1024 * 1024

    fun queryStatus(): ShizukuHookStatus {
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!alive) return ShizukuHookStatus.UNAVAILABLE
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return if (granted) ShizukuHookStatus.READY else ShizukuHookStatus.UNAUTHORIZED
    }

    fun requestPermission(requestCode: Int = 401): Boolean {
        if (queryStatus() != ShizukuHookStatus.UNAUTHORIZED) return false
        return runCatching {
            Shizuku.requestPermission(requestCode)
            true
        }.getOrDefault(false)
    }

    fun decodePngBytes(pngBytes: ByteArray): QrPipeOutcome {
        if (pngBytes.isEmpty() || pngBytes.size > MAX_PNG_BYTES) {
            return QrPipeOutcome(
                results = emptyList(),
                errorCode = dev.madhu.contract.ScreenQrContract.ERROR_PIPE_READ_FAILED,
                detail = "Shizuku screencap returned empty or oversized PNG.",
            )
        }
        val bitmap = BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size)
            ?: return QrPipeOutcome(
                results = emptyList(),
                errorCode = dev.madhu.contract.ScreenQrContract.ERROR_UNSUPPORTED_IMAGE,
                detail = "Failed to decode PNG returned by screencap.",
            )
        return try {
            QrPipeReceiver.decodeBitmapWithFlagSecureCheck(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    fun tryCaptureAndDecode(): QrPipeOutcome {
        if (queryStatus() != ShizukuHookStatus.READY) {
            return QrPipeOutcome(
                results = emptyList(),
                errorCode = dev.madhu.contract.ScreenQrContract.ERROR_CANCELLED,
                detail = "Shizuku binder not connected or permission not granted.",
            )
        }
        val pngBytes = runCatching {
            val method = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            )
            method.isAccessible = true
            val process = method.invoke(null, SCREENCAP_COMMAND, null, null) as Process
            process.inputStream.use { QrPipeReceiver.readBoundedBytes(it, MAX_PNG_BYTES) }
                .also { process.waitFor() }
        }.getOrNull()

        if (pngBytes == null) {
            return QrPipeOutcome(
                results = emptyList(),
                errorCode = dev.madhu.contract.ScreenQrContract.ERROR_PIPE_READ_FAILED,
                detail = "Shizuku screencap failed; use MediaProjection Quick Settings Tile instead.",
            )
        }
        return decodePngBytes(pngBytes)
    }
}
