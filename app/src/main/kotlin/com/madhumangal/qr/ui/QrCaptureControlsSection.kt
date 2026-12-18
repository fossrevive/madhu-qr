/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.madhumangal.qr.QrCountdownConfig
import com.madhumangal.qr.ShizukuAvailabilityState
import com.madhumangal.qr.ShizukuStatusSnapshot

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CaptureControlsCard(
    isAccessibilitySupported: Boolean,
    isAccessibilityEnabled: Boolean,
    usePredefinedTileInstant: Boolean,
    countdownConfig: QrCountdownConfig,
    isFloatingTriggerActive: Boolean,
    themeMode: QrThemeMode,
    onOpenAccessibilitySettings: () -> Unit,
    onTogglePredefinedTileInstant: (Boolean) -> Unit,
    onOpenCountdownSettings: () -> Unit,
    onToggleFloatingTrigger: () -> Unit,
    onOpenThemePicker: () -> Unit,
) {
    val semantics = LocalQrSemanticColors.current

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = isAccessibilitySupported, onClick = onOpenAccessibilitySettings)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Screenshot,
                    contentDescription = null,
                    tint = if (isAccessibilityEnabled) semantics.successAccent else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Zero-Popup Screenshot (1-time)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = when {
                            !isAccessibilitySupported ->
                                "Requires Android 11+; uses Shizuku or Screen Cast fallback."
                            isAccessibilityEnabled ->
                                "Enabled • Skips Android's screen-recording popup with zero window/text reading."
                            else ->
                                "Tap to enable in Accessibility Settings once. Zero window or text reading."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (isAccessibilitySupported) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isAccessibilityEnabled) {
                            semantics.badgeContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                    ) {
                        Text(
                            text = if (isAccessibilityEnabled) "Active" else "Enable",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isAccessibilityEnabled) {
                                semantics.onBadgeContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onTogglePredefinedTileInstant(!usePredefinedTileInstant) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Use predefined tile settings (instant capture on tap)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = if (usePredefinedTileInstant) {
                            "QS tile collapses shade & scans immediately (${countdownConfig.formatBadge()})."
                        } else {
                            "Off (default): QS tile tap opens native delay dialog before scanning."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Switch(
                    checked = usePredefinedTileInstant,
                    onCheckedChange = onTogglePredefinedTileInstant,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                CompactOptionPill(
                    label = "Delay: ${countdownConfig.formatBadge()}",
                    icon = Icons.Rounded.Timer,
                    highlighted = countdownConfig.delayMs > 0L,
                    onClick = onOpenCountdownSettings,
                )
                CompactOptionPill(
                    label = if (isFloatingTriggerActive) "Floating: On" else "Floating: Off",
                    icon = Icons.Rounded.PictureInPictureAlt,
                    highlighted = isFloatingTriggerActive,
                    onClick = onToggleFloatingTrigger,
                )
                CompactOptionPill(
                    label = "Theme: ${themeMode.label}",
                    icon = Icons.Rounded.Palette,
                    highlighted = false,
                    onClick = onOpenThemePicker,
                )
            }
        }
    }
}

@Composable
private fun CompactOptionPill(
    label: String,
    icon: ImageVector,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    val container = if (highlighted) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val content = if (highlighted) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val borderColor = if (highlighted) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = container,
        contentColor = content,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        ) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun CompactShizukuChipRow(
    snapshot: ShizukuStatusSnapshot,
    onActionClick: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val semantics = LocalQrSemanticColors.current
    val (dotColor, summary) = when (snapshot.state) {
        ShizukuAvailabilityState.INSTALLED_ALIVE_GRANTED ->
            semantics.successAccent to "Ready • Instant Snap active"
        ShizukuAvailabilityState.INSTALLED_ALIVE_UNGRANTED ->
            semantics.warningAccent to "Tap to grant permission"
        ShizukuAvailabilityState.INSTALLED_STOPPED ->
            MaterialTheme.colorScheme.onSurfaceVariant to "Stopped • Optional"
        ShizukuAvailabilityState.NOT_INSTALLED ->
            MaterialTheme.colorScheme.outline to "Optional • Not installed"
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onActionClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Rounded.Bolt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Shizuku: $summary",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onOpenSettings, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Configure Shizuku package",
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}
