/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.madhumangal.qr.ParsedQrPayload
import com.madhumangal.qr.QrActionDispatcher
import com.madhumangal.qr.QrPayloadParser
import com.madhumangal.qr.QrPayloadType
import com.madhumangal.qr.UpiPayDetails
import com.madhumangal.qr.WifiConfigDetails
import dev.madhu.contract.ScreenQrContract

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QrResultCard(
    result: ScreenQrContract.QrResult,
    onCopy: (text: String, label: String, toast: String) -> Unit,
    onShare: (text: String) -> Unit,
    onOpen: (ParsedQrPayload) -> Unit,
    modifier: Modifier = Modifier,
) {
    val parsed = QrPayloadParser.parse(result.payload)
    val isBlocked = parsed.unsafeSchemeRejected
    val containerColor = if (isBlocked) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val borderColor = if (isBlocked) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.2.dp, borderColor),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            ResultHeaderRow(format = result.format, parsed = parsed)
            Spacer(modifier = Modifier.height(10.dp))

            when {
                isBlocked -> BlockedSchemeSection(parsed = parsed)
                parsed.upiDetails != null -> UpiDetailsSection(details = parsed.upiDetails)
                parsed.wifiDetails != null -> WifiDetailsSection(details = parsed.wifiDetails)
                else -> StandardPayloadSection(parsed = parsed)
            }

            Spacer(modifier = Modifier.height(10.dp))
            SelectionContainer {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = parsed.rawText,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = if (isBlocked) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!isBlocked) {
                    QrActionDispatcher.openActionLabel(parsed)?.let { openLabel ->
                        Button(onClick = { onOpen(parsed) }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = openLabel)
                        }
                    }
                    parsed.upiDetails?.let { upi ->
                        FilledTonalButton(
                            onClick = {
                                onCopy(upi.payeeAddress, "UPI VPA", "Copied VPA: ${upi.payeeAddress}")
                            }
                        ) {
                            Text("Copy VPA")
                        }
                    }
                    parsed.wifiDetails?.takeIf { it.password.isNotEmpty() }?.let { wifi ->
                        FilledTonalButton(
                            onClick = {
                                onCopy(wifi.password, "Wi-Fi Password", "Copied Wi-Fi password")
                            }
                        ) {
                            Text("Copy Password")
                        }
                    }
                }

                OutlinedButton(
                    onClick = { onCopy(parsed.rawText, "QR Payload", "Copied QR payload") },
                    colors = if (isBlocked) {
                        ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    } else {
                        ButtonDefaults.outlinedButtonColors()
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (parsed.upiDetails != null || parsed.wifiDetails != null) "Copy Raw" else "Copy")
                }

                if (!isBlocked) {
                    OutlinedButton(onClick = { onShare(parsed.rawText) }) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Share")
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultHeaderRow(format: String, parsed: ParsedQrPayload) {
    val icon: ImageVector = when {
        parsed.unsafeSchemeRejected -> Icons.Rounded.GppBad
        parsed.type == QrPayloadType.UPI_PAY -> Icons.Rounded.AccountBalanceWallet
        parsed.type == QrPayloadType.WIFI_CONFIG -> Icons.Rounded.Wifi
        parsed.type == QrPayloadType.WEB_URL -> Icons.Rounded.Language
        parsed.type == QrPayloadType.EMAIL -> Icons.Rounded.Email
        parsed.type == QrPayloadType.PHONE -> Icons.Rounded.Call
        parsed.type == QrPayloadType.GEO -> Icons.Rounded.LocationOn
        else -> Icons.AutoMirrored.Rounded.Notes
    }
    val tint = if (parsed.unsafeSchemeRejected) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    val title = if (parsed.unsafeSchemeRejected) "Security Blocked" else parsed.displayTitle

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (parsed.unsafeSchemeRejected) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.weight(1f),
        )
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
        ) {
            Text(
                text = format,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun BlockedSchemeSection(parsed: ParsedQrPayload) {
    Text(
        text = parsed.displaySubtitle,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onErrorContainer,
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
        text = "Direct launch is disabled to protect against dangerous URI handlers.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
    )
}

@Composable
private fun UpiDetailsSection(details: UpiPayDetails) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = details.payeeName ?: details.payeeAddress,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "VPA: ${details.payeeAddress}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Medium,
        )
        details.amount?.let { amt ->
            val cur = details.currency ?: "INR"
            Text(
                text = "Amount: $cur $amt",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        details.transactionNote?.let { note ->
            Text(
                text = "Note: $note",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun WifiDetailsSection(details: WifiConfigDetails) {
    var revealPassword by rememberSaveable(details.ssid, details.password) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = details.ssid,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Text(
                    text = details.securityType.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            if (details.isHidden) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = "HIDDEN",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }
        if (details.password.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (revealPassword) "Password: ${details.password}" else "Password: ••••••••",
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { revealPassword = !revealPassword }) {
                    Icon(
                        imageVector = if (revealPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (revealPassword) "Hide password" else "Reveal password",
                    )
                }
            }
        } else {
            Text(
                text = "Open network (no password)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StandardPayloadSection(parsed: ParsedQrPayload) {
    if (parsed.displaySubtitle.isNotBlank() && parsed.type != QrPayloadType.PLAIN_TEXT) {
        Text(
            text = parsed.displaySubtitle,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
