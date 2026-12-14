/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.madhumangal.qr.QrHistoryEntry
import com.madhumangal.qr.QrPayloadType
import java.text.DateFormat
import java.util.Date

@Composable
fun QrHistorySection(
    entries: List<QrHistoryEntry>,
    isPaused: Boolean,
    onTogglePaused: (Boolean) -> Unit,
    onSelectEntry: (QrHistoryEntry) -> Unit,
    onDeleteEntry: (String) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.Rounded.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Recent Scans (${entries.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            FilterChip(
                selected = isPaused,
                onClick = { onTogglePaused(!isPaused) },
                label = { Text(if (isPaused) "Paused" else "Recording") },
                leadingIcon = {
                    Icon(
                        imageVector = if (isPaused) {
                            Icons.Rounded.PauseCircleOutline
                        } else {
                            Icons.Rounded.PlayCircleOutline
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
            )
            if (entries.isNotEmpty()) {
                TextButton(onClick = onClearAll) {
                    Text("Clear All")
                }
            }
        }

        if (isPaused) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
            ) {
                Text(
                    text = "History recording is paused. New scans remain in memory only.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        if (entries.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
            ) {
                Text(
                    text = "No recent scans yet. Pick a screenshot, share an image, or scan your screen.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            Spacer(modifier = Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                entries.forEach { entry ->
                    HistoryEntryRow(
                        entry = entry,
                        onSelect = { onSelectEntry(entry) },
                        onDelete = { onDeleteEntry(entry.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryEntryRow(
    entry: QrHistoryEntry,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val parsed = entry.parsed
    val badgeText = when {
        parsed.unsafeSchemeRejected -> "BLOCKED"
        parsed.type == QrPayloadType.UPI_PAY -> "UPI"
        parsed.type == QrPayloadType.WIFI_CONFIG -> "WI-FI"
        parsed.type == QrPayloadType.WEB_URL -> "WEB"
        parsed.type == QrPayloadType.EMAIL -> "EMAIL"
        parsed.type == QrPayloadType.PHONE -> "PHONE"
        parsed.type == QrPayloadType.GEO -> "GEO"
        else -> "TEXT"
    }
    val badgeBg = if (parsed.unsafeSchemeRejected) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        LocalQrSemanticColors.current.badgeContainer
    }
    val badgeFg = if (parsed.unsafeSchemeRejected) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        LocalQrSemanticColors.current.onBadgeContainer
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = badgeBg,
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = badgeFg,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = parsed.displaySubtitle.ifBlank { parsed.rawText },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${entry.sourceLabel} • ${formatTime(entry.timestampMillis)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete scan",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun formatTime(timestampMillis: Long): String {
    if (timestampMillis <= 0L) return "Recent"
    return DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(timestampMillis))
}
