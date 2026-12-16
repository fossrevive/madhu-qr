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
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dev.madhu.contract.ScreenQrContract
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground MediaProjection service capturing a single screen frame and releasing
 * VirtualDisplay/MediaProjection immediately after off-main-thread ZXing decoding.
 */
class QrProjectionService : Service() {

    private data class CaptureGeometry(
        val width: Int,
        val height: Int,
        val densityDpi: Int,
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val decodeExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val handled = AtomicBoolean(false)

    private var readerThread: HandlerThread? = null
    private var readerHandler: Handler? = null
    private var mediaProjection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var timeoutRunnable: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startProjectionForeground()
        handled.set(false)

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
        val projection = runCatching { manager?.getMediaProjection(resultCode, data) }.getOrNull()
        if (projection == null) {
            publishResultAndStop(
                QrPipeOutcome(emptyList(), ScreenQrContract.ERROR_PIPE_READ_FAILED, "MediaProjection unavailable.")
            )
            return START_NOT_STICKY
        }

        mediaProjection = projection
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                mainHandler.post {
                    if (handled.compareAndSet(false, true)) {
                        publishResultAndStop(
                            QrPipeOutcome(
                                results = emptyList(),
                                errorCode = ScreenQrContract.ERROR_CANCELLED,
                                detail = "Screen capture stopped by system.",
                            )
                        )
                    } else {
                        releaseCapture()
                    }
                }
            }
        }
        projectionCallback = callback
        // Android 14+ requires registering a MediaProjection.Callback before creating a VirtualDisplay.
        val registered = runCatching {
            projection.registerCallback(callback, mainHandler)
        }.isSuccess
        if (!registered) {
            publishResultAndStop(
                QrPipeOutcome(emptyList(), ScreenQrContract.ERROR_PIPE_READ_FAILED, "Unable to register screen capture callback.")
            )
            return START_NOT_STICKY
        }

        // Allow consent dialog and translucent activity to dismiss before grabbing the frame.
        mainHandler.postDelayed({
            if (!handled.get() && mediaProjection === projection) {
                captureSingleFrame(projection)
            }
        }, CAPTURE_SETTLE_DELAY_MS)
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

    private fun resolveCaptureGeometry(): CaptureGeometry {
        val densityDpi = maxOf(1, resources.displayMetrics.densityDpi)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                return CaptureGeometry(bounds.width(), bounds.height(), densityDpi)
            }
        }
        val metrics = resources.displayMetrics
        return CaptureGeometry(
            width = maxOf(1, metrics.widthPixels),
            height = maxOf(1, metrics.heightPixels),
            densityDpi = densityDpi,
        )
    }

    private fun captureSingleFrame(projection: MediaProjection) {
        val geometry = resolveCaptureGeometry()
        val bgThread = HandlerThread("MadhuQrImageReader").apply { start() }
        val bgHandler = Handler(bgThread.looper)
        readerThread = bgThread
        readerHandler = bgHandler

        val reader = ImageReader.newInstance(geometry.width, geometry.height, PixelFormat.RGBA_8888, 2)
        imageReader = reader

        reader.setOnImageAvailableListener({ r ->
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            if (!handled.compareAndSet(false, true)) {
                image.close()
                return@setOnImageAvailableListener
            }
            timeoutRunnable?.let { mainHandler.removeCallbacks(it) }

            val croppedBitmap = try {
                val plane = image.planes[0]
                val rowStride = plane.rowStride
                val pixelStride = plane.pixelStride
                val rowPadding = rowStride - pixelStride * geometry.width
                val padded = Bitmap.createBitmap(
                    geometry.width + rowPadding / pixelStride,
                    geometry.height,
                    Bitmap.Config.ARGB_8888,
                )
                padded.copyPixelsFromBuffer(plane.buffer)
                val cropped = Bitmap.createBitmap(padded, 0, 0, geometry.width, geometry.height)
                padded.recycle()
                cropped
            } catch (_: Throwable) {
                null
            } finally {
                image.close()
            }

            if (croppedBitmap == null) {
                mainHandler.post {
                    publishResultAndStop(
                        QrPipeOutcome(
                            results = emptyList(),
                            errorCode = ScreenQrContract.ERROR_PIPE_READ_FAILED,
                            detail = "Failed to capture screen frame.",
                        )
                    )
                }
                return@setOnImageAvailableListener
            }

            decodeExecutor.execute {
                val outcome = try {
                    QrPipeReceiver.decodeBitmapWithFlagSecureCheck(croppedBitmap)
                } finally {
                    croppedBitmap.recycle()
                }
                mainHandler.post { publishResultAndStop(outcome) }
            }
        }, bgHandler)

        val createdDisplay = runCatching {
            projection.createVirtualDisplay(
                "MadhuQrCapture",
                geometry.width,
                geometry.height,
                geometry.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                bgHandler,
            )
        }.getOrNull()
        if (createdDisplay == null) {
            if (handled.compareAndSet(false, true)) {
                publishResultAndStop(
                    QrPipeOutcome(
                        results = emptyList(),
                        errorCode = ScreenQrContract.ERROR_PIPE_READ_FAILED,
                        detail = "Screen capture virtual display denied or expired.",
                    )
                )
            }
            return
        }
        virtualDisplay = createdDisplay

        val timeout = Runnable {
            if (handled.compareAndSet(false, true)) {
                publishResultAndStop(
                    QrPipeOutcome(
                        results = emptyList(),
                        errorCode = ScreenQrContract.ERROR_FLAG_SECURE,
                        detail = getString(R.string.flag_secure_notice),
                        isFlagSecureSuspected = true,
                    )
                )
            }
        }
        timeoutRunnable = timeout
        mainHandler.postDelayed(timeout, CAPTURE_TIMEOUT_MS)
    }

    private fun publishResultAndStop(outcome: QrPipeOutcome) {
        releaseCapture()
        QrCaptureResultBus.publishOutcome(this, outcome, sourceLabel = "Screen Scan")
        if (!QrCaptureResultBus.isScanActivityForeground) {
            QrScreenCaptureIntents.postResultNotification(this, outcome, sourceLabel = "Screen Scan")
            val toastText = QrScreenCaptureIntents.buildOutcomeSummaryText(outcome)
            mainHandler.post {
                Toast.makeText(applicationContext, toastText, Toast.LENGTH_LONG).show()
            }
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releaseCapture() {
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        timeoutRunnable = null
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        projectionCallback?.let { cb ->
            runCatching { mediaProjection?.unregisterCallback(cb) }
        }
        runCatching { mediaProjection?.stop() }
        runCatching { readerThread?.quitSafely() }
        virtualDisplay = null
        imageReader = null
        projectionCallback = null
        mediaProjection = null
        readerThread = null
        readerHandler = null
    }

    override fun onDestroy() {
        releaseCapture()
        decodeExecutor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA_INTENT = "data_intent"
        const val EXTRA_STATUS_DETAIL = "status_detail"
        const val EXTRA_FLAG_SECURE = "flag_secure"
        const val EXTRA_CAPTURE_SOURCE = "capture_source"
        private const val NOTIF_ID = 701
        private const val CAPTURE_SETTLE_DELAY_MS = 350L
        private const val CAPTURE_TIMEOUT_MS = 1800L
    }
}
