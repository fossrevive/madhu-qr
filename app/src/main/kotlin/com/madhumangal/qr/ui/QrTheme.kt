/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.core.view.WindowCompat

enum class QrThemeMode(val label: String) {
    AUTO("Auto"),
    LIGHT("Light"),
    DARK("Dark"),
    AMOLED("AMOLED"),
    MATERIAL_YOU("Material You"),
    ;

    companion object {
        fun fromKey(raw: String?): QrThemeMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MATERIAL_YOU
    }
}

object QrThemePrefs {
    private const val PREFS = "madhu_qr_theme_prefs"
    private const val KEY_MODE = "theme_mode"

    fun load(context: Context): QrThemeMode {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_MODE, QrThemeMode.MATERIAL_YOU.name)
        return QrThemeMode.fromKey(raw)
    }

    fun save(context: Context, mode: QrThemeMode) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_MODE, mode.name).apply()
    }
}

data class QrSemanticColors(
    val warningContainer: Color,
    val onWarningContainer: Color,
    val warningAccent: Color,
    val successAccent: Color,
    val badgeContainer: Color,
    val onBadgeContainer: Color,
)

private val DarkSemanticColors = QrSemanticColors(
    warningContainer = Color(0xFF2B1D08),
    onWarningContainer = Color(0xFFFDE68A),
    warningAccent = Color(0xFFF59E0B),
    successAccent = Color(0xFF34D399),
    badgeContainer = Color(0xFF064E3B),
    onBadgeContainer = Color(0xFFA7F3D0),
)

private val AmoledSemanticColors = DarkSemanticColors.copy(
    warningContainer = Color(0xFF1A1104),
    badgeContainer = Color(0xFF042D22),
)

private val LightSemanticColors = QrSemanticColors(
    warningContainer = Color(0xFFFEF3C7),
    onWarningContainer = Color(0xFF78350F),
    warningAccent = Color(0xFFD97706),
    successAccent = Color(0xFF059669),
    badgeContainer = Color(0xFFD1FAE5),
    onBadgeContainer = Color(0xFF065F46),
)

val LocalQrSemanticColors = staticCompositionLocalOf { DarkSemanticColors }

private val EmeraldDarkScheme = darkColorScheme(
    primary = Color(0xFF34D399),
    onPrimary = Color(0xFF003826),
    primaryContainer = Color(0xFF065F46),
    onPrimaryContainer = Color(0xFFA7F3D0),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF003549),
    secondaryContainer = Color(0xFF0C4A6E),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = Color(0xFF94A3B8),
    onTertiary = Color(0xFF0F172A),
    background = Color(0xFF090E14),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF090E14),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF16202C),
    onSurfaceVariant = Color(0xFF94A3B8),
    surfaceContainerLowest = Color(0xFF060A0F),
    surfaceContainerLow = Color(0xFF0F1720),
    surfaceContainer = Color(0xFF141E29),
    surfaceContainerHigh = Color(0xFF1C2836),
    surfaceContainerHighest = Color(0xFF243344),
    outline = Color(0xFF2D3C4E),
    outlineVariant = Color(0xFF1E293B),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFECACA),
)

private val EmeraldAmoledScheme = EmeraldDarkScheme.copy(
    background = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceVariant = Color(0xFF0C0C0F),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF070709),
    surfaceContainer = Color(0xFF0E0E13),
    surfaceContainerHigh = Color(0xFF16161D),
    surfaceContainerHighest = Color(0xFF1E1E27),
    outline = Color(0xFF26262F),
    outlineVariant = Color(0xFF17171D),
)

private val EmeraldLightScheme = lightColorScheme(
    primary = Color(0xFF059669),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD1FAE5),
    onPrimaryContainer = Color(0xFF064E3B),
    secondary = Color(0xFF0284C7),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color(0xFF075985),
    tertiary = Color(0xFF475569),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFF8FAFC),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE2E8F0),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF1F5F9),
    surfaceContainer = Color(0xFFEBF0F5),
    surfaceContainerHigh = Color(0xFFE2E8F0),
    surfaceContainerHighest = Color(0xFFD6DFE9),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

private val BaseTypography = Typography()
private val QrTypography = BaseTypography.copy(
    titleLarge = BaseTypography.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = BaseTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    titleSmall = BaseTypography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun MadhuQrTheme(
    mode: QrThemeMode = QrThemeMode.MATERIAL_YOU,
    systemDark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val effectiveDark = when (mode) {
        QrThemeMode.LIGHT -> false
        QrThemeMode.DARK, QrThemeMode.AMOLED -> true
        QrThemeMode.AUTO, QrThemeMode.MATERIAL_YOU -> systemDark
    }
    val colorScheme = when {
        mode == QrThemeMode.MATERIAL_YOU && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (effectiveDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        mode == QrThemeMode.AMOLED -> EmeraldAmoledScheme
        effectiveDark -> EmeraldDarkScheme
        else -> EmeraldLightScheme
    }
    val semantics = when {
        mode == QrThemeMode.AMOLED -> AmoledSemanticColors
        effectiveDark -> DarkSemanticColors
        else -> LightSemanticColors
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !effectiveDark
                isAppearanceLightNavigationBars = !effectiveDark
            }
        }
    }

    CompositionLocalProvider(LocalQrSemanticColors provides semantics) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = QrTypography,
            content = content,
        )
    }
}
