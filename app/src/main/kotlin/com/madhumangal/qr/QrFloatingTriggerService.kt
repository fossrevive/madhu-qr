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
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlin.math.abs

/**
 * Strictly optional, low-memory floating single-frame QR capture button.
 * Uses a single lightweight native ImageButton (no Compose UI tree) and hides itself during capture.
 */
class QrFloatingTriggerService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var bubbleView: ImageButton? = null
    private var layoutParams: WindowManager.LayoutParams? = null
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
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!startOverlayForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        isRunning = true
        ensureBubbleAttached()
        return START_STICKY
    }

    private fun startOverlayForeground(): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        runCatching {
            nm?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Floating QR Button",
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        val stopIntent = Intent(this, QrFloatingTriggerService::class.java).apply { action = ACTION_STOP }
        val stopPi = PendingIntent.getService(
            this,
            STOP_REQ_CODE,
            stopIntent,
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
            .setContentText("Tap floating QR button on any screen for single-frame scan")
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
    private fun ensureBubbleAttached() {
        if (bubbleView != null) {
            setBubbleVisible(true)
            return
        }
        val wm = getSystemService(WindowManager::class.java) ?: return
        windowManager = wm
        val density = resources.displayMetrics.density
        val sizePx = (52 * density).toInt()
        val padPx = (12 * density).toInt()
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop

        val button = ImageButton(this).apply {
            contentDescription = "Capture screen QR"
            setImageResource(R.drawable.ic_qr_tile)
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(padPx, padPx, padPx, padPx)
            elevation = 8f * density
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#059669"))
                setStroke((2 * density).toInt(), Color.WHITE)
            }
        }

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (16 * density).toInt()
            y = (220 * density).toInt()
        }

        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var dragging = false

        button.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) dragging = true
                    if (dragging) {
                        params.x = startX + dx
                        params.y = startY + dy
                        runCatching { wm.updateViewLayout(button, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) triggerSingleFrameCapture()
                    true
                }
                else -> false
            }
        }

        runCatching {
            wm.addView(button, params)
            bubbleView = button
            layoutParams = params
        }.onFailure {
            stopSelf()
        }
    }

    private fun triggerSingleFrameCapture() {
        setBubbleVisible(false)
        mainHandler.removeCallbacks(autoRestoreRunnable)
        mainHandler.postDelayed(autoRestoreRunnable, SAFETY_RESTORE_MS)
        val launchIntent = QrScreenCaptureIntents.buildTileProjectionIntent(this)
        val launched = runCatching { startActivity(launchIntent) }.isSuccess
        if (!launched) {
            setBubbleVisible(true)
        }
    }

    private fun setBubbleVisible(visible: Boolean) {
        bubbleView?.visibility = if (visible) View.VISIBLE else View.GONE
    }

    override fun onDestroy() {
        isRunning = false
        mainHandler.removeCallbacks(autoRestoreRunnable)
        bubbleView?.let { view -> runCatching { windowManager?.removeViewImmediate(view) } }
        bubbleView = null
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

        fun start(context: Context): Boolean {
            if (!Settings.canDrawOverlays(context)) return false
            val intent = Intent(context, QrFloatingTriggerService::class.java)
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrDefault(false)
        }

        fun stop(context: Context) {
            isRunning = false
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
