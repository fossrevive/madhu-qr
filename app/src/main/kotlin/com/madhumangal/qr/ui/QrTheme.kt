/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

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
    surfaceContainerLow = Color(0xFF0F1720),
    surfaceContainer = Color(0xFF141E29),
    surfaceContainerHigh = Color(0xFF1C2836),
    outline = Color(0xFF2D3C4E),
    outlineVariant = Color(0xFF1E293B),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFECACA),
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
    surfaceContainerLow = Color(0xFFF1F5F9),
    surfaceContainer = Color(0xFFEBF0F5),
    surfaceContainerHigh = Color(0xFFE2E8F0),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

@Composable
fun MadhuQrTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> EmeraldDarkScheme
        else -> EmeraldLightScheme
    }
    val semantics = if (darkTheme) DarkSemanticColors else LightSemanticColors

    CompositionLocalProvider(LocalQrSemanticColors provides semantics) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}
