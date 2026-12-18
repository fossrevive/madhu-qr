/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private data class ThemeOptionVisual(
    val mode: QrThemeMode,
    val icon: ImageVector,
    val subtitle: String,
    val swatchBg: Color,
    val swatchAccent: Color,
)

@Composable
fun QrThemePickerDialog(
    currentMode: QrThemeMode,
    onSelectTheme: (QrThemeMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = listOf(
        ThemeOptionVisual(
            mode = QrThemeMode.MATERIAL_YOU,
            icon = Icons.Rounded.AutoAwesome,
            subtitle = "System wallpaper palette",
            swatchBg = MaterialTheme.colorScheme.primaryContainer,
            swatchAccent = MaterialTheme.colorScheme.primary,
        ),
        ThemeOptionVisual(
            mode = QrThemeMode.AUTO,
            icon = Icons.Rounded.BrightnessAuto,
            subtitle = "Follow system day/night",
            swatchBg = Color(0xFF1E293B),
            swatchAccent = Color(0xFF34D399),
        ),
        ThemeOptionVisual(
            mode = QrThemeMode.LIGHT,
            icon = Icons.Rounded.LightMode,
            subtitle = "Crisp daylight surfaces",
            swatchBg = Color(0xFFF8FAFC),
            swatchAccent = Color(0xFF059669),
        ),
        ThemeOptionVisual(
            mode = QrThemeMode.DARK,
            icon = Icons.Rounded.DarkMode,
            subtitle = "Slate emerald dark",
            swatchBg = Color(0xFF090E14),
            swatchAccent = Color(0xFF34D399),
        ),
        ThemeOptionVisual(
            mode = QrThemeMode.AMOLED,
            icon = Icons.Rounded.Contrast,
            subtitle = "Pure black OLED contrast",
            swatchBg = Color(0xFF000000),
            swatchAccent = Color(0xFF34D399),
        ),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(imageVector = Icons.Rounded.Palette, contentDescription = null) },
        title = { Text("Appearance Theme", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = "Choose a Material 3 palette",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                options.forEach { option ->
                    ThemeOptionTile(
                        option = option,
                        selected = currentMode == option.mode,
                        onClick = { onSelectTheme(option.mode) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        },
    )
}

@Composable
private fun ThemeOptionTile(
    option: ThemeOptionVisual,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val content = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = container,
        contentColor = content,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(option.swatchBg)
                    .border(1.5.dp, option.swatchAccent, CircleShape),
            ) {
                Icon(
                    imageVector = option.icon,
                    contentDescription = null,
                    tint = option.swatchAccent,
                    modifier = Modifier.size(15.dp),
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = option.mode.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = option.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = content.copy(alpha = 0.74f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Selected",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
