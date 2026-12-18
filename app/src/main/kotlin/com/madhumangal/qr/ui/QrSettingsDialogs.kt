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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.madhumangal.qr.CustomDelayValidation
import com.madhumangal.qr.QrCaptureCountdownPrefs
import com.madhumangal.qr.QrCountdownConfig
import com.madhumangal.qr.QrCountdownPreset
import com.madhumangal.qr.ShizukuAvailabilityState
import com.madhumangal.qr.ShizukuPackageResolver
import com.madhumangal.qr.ShizukuStatusSnapshot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CountdownSettingsDialog(
    currentConfig: QrCountdownConfig,
    initialCustomMs: Long,
    onApplyPreset: (QrCountdownPreset) -> Unit,
    onApplyCustomMs: (String) -> CustomDelayValidation,
    onDismiss: () -> Unit,
) {
    var selectedPreset by remember(currentConfig) { mutableStateOf(currentConfig.preset) }
    var customInput by remember(currentConfig, initialCustomMs) {
        val seed = if (currentConfig.preset == QrCountdownPreset.CUSTOM) currentConfig.delayMs else initialCustomMs
        mutableStateOf(seed.toString())
    }
    var customError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(imageVector = Icons.Rounded.Timer, contentDescription = null) },
        title = { Text("Capture Countdown", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Delay after Quick Settings tile tap or consent before snapping the screen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    QrCountdownPreset.entries.forEachIndexed { index, preset ->
                        val active = selectedPreset == preset
                        SegmentedButton(
                            selected = active,
                            onClick = {
                                selectedPreset = preset
                                customError = null
                            },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = QrCountdownPreset.entries.size,
                            ),
                            icon = {},
                            border = BorderStroke(
                                1.dp,
                                if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            ),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = MaterialTheme.colorScheme.primary,
                                activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                inactiveContentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                            label = {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                )
                            },
                        )
                    }
                }
                if (selectedPreset == QrCountdownPreset.CUSTOM) {
                    val liveCheck = QrCaptureCountdownPrefs.validateCustomDelayInput(customInput)
                    OutlinedTextField(
                        value = customInput,
                        onValueChange = { updated ->
                            customInput = updated.filter { it.isDigit() }
                            customError = null
                        },
                        label = { Text("Custom delay (ms)") },
                        suffix = { Text("ms") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = customError != null || liveCheck is CustomDelayValidation.Invalid,
                        supportingText = {
                            val msg = customError
                                ?: (liveCheck as? CustomDelayValidation.Invalid)?.message
                                ?: "Allowed range: 0–${QrCaptureCountdownPrefs.MAX_CUSTOM_DELAY_MS} ms"
                            Text(msg)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (selectedPreset == QrCountdownPreset.CUSTOM) {
                        when (val result = onApplyCustomMs(customInput)) {
                            is CustomDelayValidation.Valid -> onDismiss()
                            is CustomDelayValidation.Invalid -> customError = result.message
                        }
                    } else {
                        onApplyPreset(selectedPreset)
                        onDismiss()
                    }
                },
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShizukuSettingsDialog(
    snapshot: ShizukuStatusSnapshot,
    onSelectPackage: (String?) -> Unit,
    onSaveCustomPackage: (String) -> Result<String>,
    onClearCustomPackage: () -> Unit,
    onRunShizukuSnap: () -> Unit,
    onDismiss: () -> Unit,
) {
    var customInput by remember(snapshot.customPackage) { mutableStateOf(snapshot.customPackage.orEmpty()) }
    var packageError by remember { mutableStateOf<String?>(null) }

    val stateSummary = when (snapshot.state) {
        ShizukuAvailabilityState.INSTALLED_ALIVE_GRANTED -> "Running & authorized"
        ShizukuAvailabilityState.INSTALLED_ALIVE_UNGRANTED -> "Running • permission needed"
        ShizukuAvailabilityState.INSTALLED_STOPPED -> "Installed • service stopped"
        ShizukuAvailabilityState.NOT_INSTALLED -> "Not installed (optional)"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Shizuku (Optional)", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = stateSummary,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Active package: ${snapshot.activePackage ?: "None detected"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Text(
                    text = "Detected Shizuku-compatible packages",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PackageFilterChip(
                        label = "Auto",
                        selected = snapshot.selectedPackage == null,
                        onClick = { onSelectPackage(null) },
                    )
                    snapshot.detectedPackages.forEach { pkg ->
                        PackageFilterChip(
                            label = pkg,
                            selected = snapshot.selectedPackage == pkg,
                            onClick = { onSelectPackage(pkg) },
                        )
                    }
                }

                OutlinedTextField(
                    value = customInput,
                    onValueChange = {
                        customInput = it
                        packageError = null
                    },
                    label = { Text("Custom Shizuku package name") },
                    placeholder = { Text(ShizukuPackageResolver.DEFAULT_PACKAGE_NAME) },
                    singleLine = true,
                    isError = packageError != null,
                    supportingText = {
                        Text(packageError ?: "For repackaged/forked Shizuku builds")
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            onSaveCustomPackage(customInput).onFailure { err ->
                                packageError = err.message ?: "Invalid package name."
                            }
                        },
                    ) {
                        Text("Save Package")
                    }
                    if (!snapshot.customPackage.isNullOrBlank()) {
                        TextButton(onClick = {
                            customInput = ""
                            packageError = null
                            onClearCustomPackage()
                        }) {
                            Text("Reset")
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (snapshot.state == ShizukuAvailabilityState.INSTALLED_ALIVE_GRANTED ||
                    snapshot.state == ShizukuAvailabilityState.INSTALLED_ALIVE_UNGRANTED
                ) {
                    Button(
                        onClick = {
                            onDismiss()
                            onRunShizukuSnap()
                        },
                    ) {
                        Text(
                            if (snapshot.state == ShizukuAvailabilityState.INSTALLED_ALIVE_GRANTED) {
                                "Snap Now"
                            } else {
                                "Grant"
                            },
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
    )
}

@Composable
private fun PackageFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val leading: (@Composable () -> Unit)? = if (selected) {
        { Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) }
    } else {
        null
    }
    FilterChip(
        selected = selected,
        onClick = onClick,
        leadingIcon = leading,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}

@Composable
fun MediaProjectionFallbackDialog(
    isAccessibilitySupported: Boolean,
    onEnableAccessibilityScreenshot: () -> Unit,
    onContinueFallback: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(imageVector = Icons.Rounded.Cast, contentDescription = null) },
        title = { Text("Screen Cast Fallback", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (isAccessibilitySupported) {
                        "Neither 1-time Accessibility Screenshot nor Shizuku is enabled, so Android will ask \"Start recording or casting?\"."
                    } else {
                        "Shizuku is not active on this Android < 11 device, so Android will ask \"Start recording or casting?\"."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (isAccessibilitySupported) {
                    Text(
                        text = "Tip: Enabling Madhu QR Screenshot once in Accessibility Settings eliminates this system popup completely (zero window or text reading).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (isAccessibilitySupported) {
                Button(
                    onClick = {
                        onDismiss()
                        onEnableAccessibilityScreenshot()
                    },
                ) {
                    Text("Enable Screenshot")
                }
            } else {
                Button(
                    onClick = {
                        onDismiss()
                        onContinueFallback()
                    },
                ) {
                    Text("Continue")
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isAccessibilitySupported) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onContinueFallback()
                        },
                    ) {
                        Text("Use Fallback")
                    }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
