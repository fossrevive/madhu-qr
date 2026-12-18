/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Strictly optional, low-memory floating single-frame QR capture overlay anchored at bottom-right.
 * Supports standard dismissal via a visible close (`×`) button, drag-to-dismiss target, or
 * notification action, and hides itself automatically while a single frame is captured.
 */
class QrFloatingTriggerService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlayContainer: FrameLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var dismissTargetView: TextView? = null
    private val autoRestoreRunnable = Runnable { setBubbleVisible(true) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESTORE_BUBBLE -> {
                mainHandler.removeCallbacks(autoRestoreRunnable)
                setBubbleVisible(true)
                return START_STICKY
            }
        }
        if (!Settings.canDrawOverlays(this) || !startOverlayForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        updateRunningState(true)
        ensureOverlayAttached()
        return START_STICKY
    }

    private fun startOverlayForeground(): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        runCatching {
            nm?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Floating QR Button", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val stopPi = PendingIntent.getService(
            this,
            STOP_REQ_CODE,
            Intent(this, QrFloatingTriggerService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openPi = PendingIntent.getActivity(
            this,
            OPEN_REQ_CODE,
            QrReturnHelper.buildReturnToAppIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_qr_tile)
            .setContentTitle("Madhu QR Floating Trigger")
            .setContentText("Tap floating QR button on any screen or tap × to dismiss")
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(0, "Turn Off", stopPi)
            .build()

        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        }.isSuccess
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureOverlayAttached() {
        if (overlayContainer != null) {
            setBubbleVisible(true)
            return
        }
        val wm = getSystemService(WindowManager::class.java) ?: return
        windowManager = wm
        val density = resources.displayMetrics.density
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        val bottomInsetPx = QrFloatingOverlayHelper.resolveBottomSafeInsetPx(wm, density)
        val views = QrFloatingOverlayHelper.buildOverlayViews(
            context = this,
            bottomInsetPx = bottomInsetPx,
            onCloseClick = { stopSelf() },
        )

        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var dragging = false

        views.scanButton.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = views.layoutParams.x
                    startY = views.layoutParams.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                        showDismissTarget(wm, density, bottomInsetPx)
                    }
                    if (dragging) {
                        val (screenW, screenH) = QrFloatingOverlayHelper.resolveScreenBoundsPx(this, wm)
                        val horizontalSign = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) 1 else -1
                        views.layoutParams.x = (startX + dx * horizontalSign).coerceIn(0, maxOf(0, screenW - views.containerSizePx))
                        views.layoutParams.y = (startY - dy).coerceIn(0, maxOf(0, screenH - views.containerSizePx))
                        runCatching { wm.updateViewLayout(views.container, views.layoutParams) }
                        dismissTargetView?.let { pill ->
                            val inZone = QrFloatingOverlayHelper.isInDismissZone(event.rawX, event.rawY, screenW, screenH, density)
                            QrFloatingOverlayHelper.updateDismissTargetView(pill, inZone, density)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val (screenW, screenH) = QrFloatingOverlayHelper.resolveScreenBoundsPx(this, wm)
                    val shouldDismiss = dragging && QrFloatingOverlayHelper.isInDismissZone(event.rawX, event.rawY, screenW, screenH, density)
                    hideDismissTarget(wm)
                    if (shouldDismiss) {
                        stopSelf()
                    } else if (!dragging) {
                        triggerSingleFrameCapture()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    hideDismissTarget(wm)
                    false
                }
                else -> false
            }
        }

        runCatching {
            wm.addView(views.container, views.layoutParams)
            overlayContainer = views.container
            layoutParams = views.layoutParams
        }.onFailure {
            stopSelf()
        }
    }

    private fun showDismissTarget(wm: WindowManager, density: Float, bottomInsetPx: Int) {
        if (dismissTargetView != null) return
        val pill = QrFloatingOverlayHelper.createDismissTargetView(this, density)
        val params = QrFloatingOverlayHelper.createDismissTargetParams(density, bottomInsetPx)
        runCatching {
            wm.addView(pill, params)
            dismissTargetView = pill
        }
    }

    private fun hideDismissTarget(wm: WindowManager?) {
        dismissTargetView?.let { view -> runCatching { wm?.removeViewImmediate(view) } }
        dismissTargetView = null
    }

    private fun triggerSingleFrameCapture() {
        setBubbleVisible(false)
        mainHandler.removeCallbacks(autoRestoreRunnable)
        mainHandler.postDelayed(autoRestoreRunnable, SAFETY_RESTORE_MS)
        QrCaptureRouter.startFloatingTriggerCapture(this, QrCaptureCountdownPrefs.loadEffectiveDelayMs(this))
    }

    private fun setBubbleVisible(visible: Boolean) {
        overlayContainer?.visibility = if (visible) View.VISIBLE else View.GONE
    }

    override fun onDestroy() {
        updateRunningState(false)
        mainHandler.removeCallbacks(autoRestoreRunnable)
        hideDismissTarget(windowManager)
        overlayContainer?.let { view -> runCatching { windowManager?.removeViewImmediate(view) } }
        overlayContainer = null
        layoutParams = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "madhu_qr_floating_trigger"
        private const val NOTIF_ID = 704
        private const val STOP_REQ_CODE = 7041
        private const val OPEN_REQ_CODE = 7042
        private const val SAFETY_RESTORE_MS = 8_000L
        const val ACTION_STOP = "com.madhumangal.qr.action.STOP_FLOATING_TRIGGER"
        const val ACTION_RESTORE_BUBBLE = "com.madhumangal.qr.action.RESTORE_FLOATING_BUBBLE"

        @Volatile
        var isRunning: Boolean = false
            private set

        private val _runningState = MutableStateFlow(false)
        val runningState: StateFlow<Boolean> = _runningState.asStateFlow()

        private fun updateRunningState(running: Boolean) {
            isRunning = running
            _runningState.value = running
        }

        internal fun createDefaultLayoutParams(
            containerSizePx: Int,
            density: Float,
            bottomInsetPx: Int,
        ): WindowManager.LayoutParams = QrFloatingOverlayHelper.createDefaultLayoutParams(
            containerSizePx = containerSizePx,
            density = density,
            bottomInsetPx = bottomInsetPx,
        )

        fun start(context: Context): Boolean {
            if (!Settings.canDrawOverlays(context)) return false
            val intent = Intent(context, QrFloatingTriggerService::class.java)
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrDefault(false)
        }

        fun stop(context: Context) {
            updateRunningState(false)
            runCatching { context.stopService(Intent(context, QrFloatingTriggerService::class.java)) }
        }

        fun restoreBubbleIfActive(context: Context) {
            if (!isRunning) return
            runCatching {
                context.startService(
                    Intent(context, QrFloatingTriggerService::class.java).apply {
                        action = ACTION_RESTORE_BUBBLE
                    },
                )
            }
        }
    }
}
