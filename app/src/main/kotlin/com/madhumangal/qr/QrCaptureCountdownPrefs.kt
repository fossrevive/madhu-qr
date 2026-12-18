/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.content.Context

enum class QrCountdownPreset(val label: String, val defaultMs: Long) {
    OFF("Off (0ms)", 0L),
    MS_500("500ms", 500L),
    CUSTOM("Custom ms", 1500L),
    ;

    companion object {
        fun fromKey(raw: String?): QrCountdownPreset =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MS_500
    }
}

data class QrCountdownConfig(
    val preset: QrCountdownPreset,
    val delayMs: Long,
) {
    fun formatBadge(): String = if (delayMs <= 0L) "Off" else "${delayMs}ms"
}

sealed interface CustomDelayValidation {
    data class Valid(val delayMs: Long) : CustomDelayValidation
    data class Invalid(val message: String) : CustomDelayValidation
}

/**
 * Persists Quick Settings Tile / auto-capture countdown delay presets:
 * Off (0ms), 500ms, and validated Custom ms.
 */
object QrCaptureCountdownPrefs {

    private const val PREFS_NAME = "madhu_qr_countdown_prefs"
    private const val KEY_PRESET = "countdown_preset"
    private const val KEY_CUSTOM_MS = "countdown_custom_ms"
    private const val KEY_USE_PREDEFINED_TILE_INSTANT = "use_predefined_tile_instant"

    const val MIN_OFF_SETTLE_DELAY_MS = 150L
    const val DEFAULT_CUSTOM_DELAY_MS = 1500L
    const val MAX_CUSTOM_DELAY_MS = 30_000L

    fun validateCustomDelayInput(raw: String): CustomDelayValidation {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return CustomDelayValidation.Invalid("Enter delay in ms (0–$MAX_CUSTOM_DELAY_MS).")
        }
        if (!trimmed.all { it.isDigit() }) {
            return CustomDelayValidation.Invalid("Use numeric digits only (0–$MAX_CUSTOM_DELAY_MS ms).")
        }
        val parsed = trimmed.toLongOrNull()
            ?: return CustomDelayValidation.Invalid("Number too large (max $MAX_CUSTOM_DELAY_MS ms).")
        if (parsed !in 0L..MAX_CUSTOM_DELAY_MS) {
            return CustomDelayValidation.Invalid("Enter between 0 and $MAX_CUSTOM_DELAY_MS ms.")
        }
        return CustomDelayValidation.Valid(parsed)
    }

    fun loadCustomMs(context: Context): Long {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_CUSTOM_MS, DEFAULT_CUSTOM_DELAY_MS)
        return raw.coerceIn(0L, MAX_CUSTOM_DELAY_MS)
    }

    fun loadConfig(context: Context): QrCountdownConfig {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val preset = QrCountdownPreset.fromKey(prefs.getString(KEY_PRESET, QrCountdownPreset.MS_500.name))
        val customMs = prefs.getLong(KEY_CUSTOM_MS, DEFAULT_CUSTOM_DELAY_MS).coerceIn(0L, MAX_CUSTOM_DELAY_MS)
        val effectiveMs = when (preset) {
            QrCountdownPreset.OFF -> 0L
            QrCountdownPreset.MS_500 -> 500L
            QrCountdownPreset.CUSTOM -> customMs
        }
        return QrCountdownConfig(preset = preset, delayMs = effectiveMs)
    }

    fun loadEffectiveDelayMs(context: Context): Long = loadConfig(context).delayMs

    fun savePreset(
        context: Context,
        preset: QrCountdownPreset,
        customMs: Long? = null,
    ): QrCountdownConfig {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit().putString(KEY_PRESET, preset.name)
        if (customMs != null) {
            editor.putLong(KEY_CUSTOM_MS, customMs.coerceIn(0L, MAX_CUSTOM_DELAY_MS))
        }
        editor.apply()
        return loadConfig(context)
    }

    fun saveCustomMs(context: Context, rawInput: String): CustomDelayValidation {
        val validation = validateCustomDelayInput(rawInput)
        if (validation is CustomDelayValidation.Valid) {
            savePreset(context, QrCountdownPreset.CUSTOM, validation.delayMs)
        }
        return validation
    }

    fun resolveServiceSettleDelayMs(configuredDelayMs: Long): Long {
        val bounded = configuredDelayMs.coerceIn(0L, MAX_CUSTOM_DELAY_MS)
        return if (bounded < MIN_OFF_SETTLE_DELAY_MS) MIN_OFF_SETTLE_DELAY_MS else bounded
    }

    fun isPredefinedTileInstantCaptureEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_USE_PREDEFINED_TILE_INSTANT, false)

    fun setPredefinedTileInstantCaptureEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_USE_PREDEFINED_TILE_INSTANT, enabled)
            .apply()
    }
}
