/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import kotlin.math.abs

internal data class FloatingOverlayViews(
    val container: FrameLayout,
    val scanButton: ImageButton,
    val closeButton: ImageButton,
    val layoutParams: WindowManager.LayoutParams,
    val containerSizePx: Int,
)

/**
 * Native View builders and safe bottom-right geometry helpers for [QrFloatingTriggerService].
 */
internal object QrFloatingOverlayHelper {

    fun buildOverlayViews(
        context: Context,
        bottomInsetPx: Int,
        onCloseClick: () -> Unit,
    ): FloatingOverlayViews {
        val density = context.resources.displayMetrics.density
        val containerSizePx = (68 * density).toInt()
        val fabSizePx = (52 * density).toInt()
        val closeSizePx = (26 * density).toInt()
        val fabPadPx = (12 * density).toInt()
        val closePadPx = (5 * density).toInt()

        val container = FrameLayout(context)
        val scanButton = ImageButton(context).apply {
            contentDescription = "Capture screen QR"
            setImageResource(R.drawable.ic_qr_tile)
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(fabPadPx, fabPadPx, fabPadPx, fabPadPx)
            elevation = 8f * density
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#059669"))
                setStroke((2 * density).toInt(), Color.WHITE)
            }
        }
        container.addView(
            scanButton,
            FrameLayout.LayoutParams(fabSizePx, fabSizePx, Gravity.BOTTOM or Gravity.START),
        )

        val closeButton = ImageButton(context).apply {
            contentDescription = "Close floating QR trigger"
            setImageResource(R.drawable.ic_close_x)
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(closePadPx, closePadPx, closePadPx, closePadPx)
            elevation = 10f * density
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#1E293B"))
                setStroke((1.5f * density).toInt(), Color.WHITE)
            }
            setOnClickListener { onCloseClick() }
        }
        container.addView(
            closeButton,
            FrameLayout.LayoutParams(closeSizePx, closeSizePx, Gravity.TOP or Gravity.END),
        )

        val params = createDefaultLayoutParams(containerSizePx, density, bottomInsetPx)
        return FloatingOverlayViews(
            container = container,
            scanButton = scanButton,
            closeButton = closeButton,
            layoutParams = params,
            containerSizePx = containerSizePx,
        )
    }

    fun createDefaultLayoutParams(
        containerSizePx: Int,
        density: Float,
        bottomInsetPx: Int,
    ): WindowManager.LayoutParams = WindowManager.LayoutParams(
        containerSizePx,
        containerSizePx,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.BOTTOM or Gravity.END
        x = (16 * density).toInt()
        y = bottomInsetPx + (24 * density).toInt()
    }

    fun resolveBottomSafeInsetPx(wm: WindowManager, density: Float): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insets = runCatching {
                wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout(),
                )
            }.getOrNull()
            if (insets != null) return insets.bottom
        }
        return (24 * density).toInt()
    }

    fun resolveScreenBoundsPx(context: Context, wm: WindowManager): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = runCatching { wm.currentWindowMetrics.bounds }.getOrNull()
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                return bounds.width() to bounds.height()
            }
        }
        val metrics = context.resources.displayMetrics
        return maxOf(1, metrics.widthPixels) to maxOf(1, metrics.heightPixels)
    }

    fun isInDismissZone(rawX: Float, rawY: Float, screenW: Int, screenH: Int, density: Float): Boolean {
        val zoneTop = screenH - (130 * density)
        val halfWidth = 110 * density
        return rawY >= zoneTop && abs(rawX - screenW / 2f) <= halfWidth
    }

    fun createDismissTargetView(context: Context, density: Float): TextView = TextView(context).apply {
        text = "×  Drag here to close"
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setPadding((18 * density).toInt(), (10 * density).toInt(), (18 * density).toInt(), (10 * density).toInt())
        elevation = 10f * density
        background = createDismissPillBackground(highlighted = false, density = density)
    }

    fun createDismissTargetParams(density: Float, bottomInsetPx: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = bottomInsetPx + (24 * density).toInt()
        }

    fun updateDismissTargetView(pill: TextView, inZone: Boolean, density: Float) {
        pill.background = createDismissPillBackground(highlighted = inZone, density = density)
        pill.text = if (inZone) "Release to close" else "×  Drag here to close"
    }

    private fun createDismissPillBackground(highlighted: Boolean, density: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f * density
            setColor(Color.parseColor(if (highlighted) "#DC2626" else "#1E293B"))
            setStroke((1.5f * density).toInt(), Color.WHITE)
        }
}
