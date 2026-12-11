/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import dev.madhu.contract.ScreenQrContract

/**
 * Foreground MediaProjection service capturing a single screen frame and releasing
 * VirtualDisplay/MediaProjection immediately after ZXing decoding.
 */
class QrProjectionService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startProjectionForeground()
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, -1) ?: -1
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_DATA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_DATA_INTENT)
        }

        if (data == null || resultCode == -1) {
            publishResultAndStop(
                QrPipeOutcome(emptyList(), ScreenQrContract.ERROR_CANCELLED, "MediaProjection cancelled.")
            )
            return START_NOT_STICKY
        }

        val manager = getSystemService(MediaProjectionManager::class.java)
        val projection = manager?.getMediaProjection(resultCode, data)
        if (projection == null) {
            publishResultAndStop(
                QrPipeOutcome(emptyList(), ScreenQrContract.ERROR_PIPE_READ_FAILED, "MediaProjection unavailable.")
            )
            return START_NOT_STICKY
        }

        mediaProjection = projection
        captureSingleFrame(projection)
        return START_NOT_STICKY
    }

    private fun startProjectionForeground() {
        val channelId = "madhu_qr_projection"
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(
            NotificationChannel(
                channelId,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            )
        )
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_qr_tile)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Scanning current screen for QR codes")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun captureSingleFrame(projection: MediaProjection) {
        val metrics = resources.displayMetrics
        val width = maxOf(1, metrics.widthPixels)
        val height = maxOf(1, metrics.heightPixels)
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader = reader

        var handled = false
        reader.setOnImageAvailableListener({ r ->
            if (handled) return@setOnImageAvailableListener
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            handled = true
            try {
                val plane = image.planes[0]
                val rowStride = plane.rowStride
                val pixelStride = plane.pixelStride
                val rowPadding = rowStride - pixelStride * width
                val padded = Bitmap.createBitmap(
                    width + rowPadding / pixelStride,
                    height,
                    Bitmap.Config.ARGB_8888,
                )
                padded.copyPixelsFromBuffer(plane.buffer)
                val cropped = Bitmap.createBitmap(padded, 0, 0, width, height)
                padded.recycle()
                val outcome = try {
                    QrPipeReceiver.decodeBitmapWithFlagSecureCheck(cropped)
                } finally {
                    cropped.recycle()
                }
                publishResultAndStop(outcome)
            } finally {
                image.close()
            }
        }, mainHandler)

        virtualDisplay = projection.createVirtualDisplay(
            "MadhuQrCapture",
            width,
            height,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            mainHandler,
        )

        mainHandler.postDelayed({
            if (!handled) {
                handled = true
                publishResultAndStop(
                    QrPipeOutcome(
                        results = emptyList(),
                        errorCode = ScreenQrContract.ERROR_FLAG_SECURE,
                        detail = getString(R.string.flag_secure_notice),
                        isFlagSecureSuspected = true,
                    )
                )
            }
        }, CAPTURE_TIMEOUT_MS)
    }

    private fun publishResultAndStop(outcome: QrPipeOutcome) {
        releaseCapture()
        val intent = Intent(this, QrScanActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(ScreenQrContract.EXTRA_ERROR_CODE, outcome.errorCode)
            putExtra(EXTRA_STATUS_DETAIL, outcome.detail)
            putExtra(EXTRA_FLAG_SECURE, outcome.isFlagSecureSuspected)
            if (outcome.results.isNotEmpty()) {
                putExtra(ScreenQrContract.EXTRA_QR_RESULTS, QrDecoderEngine.serializeResultsJson(outcome.results))
            }
        }
        startActivity(intent)
        stopSelf()
    }

    private fun releaseCapture() {
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        runCatching { mediaProjection?.stop() }
        virtualDisplay = null
        imageReader = null
        mediaProjection = null
    }

    override fun onDestroy() {
        releaseCapture()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA_INTENT = "data_intent"
        const val EXTRA_STATUS_DETAIL = "status_detail"
        const val EXTRA_FLAG_SECURE = "flag_secure"
        private const val NOTIF_ID = 701
        private const val CAPTURE_TIMEOUT_MS = 1800L
    }
}
