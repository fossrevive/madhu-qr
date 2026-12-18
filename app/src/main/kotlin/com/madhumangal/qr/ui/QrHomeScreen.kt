/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Feedback
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.madhumangal.qr.BuildConfig
import com.madhumangal.qr.CustomDelayValidation
import com.madhumangal.qr.ParsedQrPayload
import com.madhumangal.qr.PrimaryCaptureEngine
import com.madhumangal.qr.QrCaptureCountdownPrefs
import com.madhumangal.qr.QrCountdownConfig
import com.madhumangal.qr.QrCountdownPreset
import com.madhumangal.qr.QrHistoryEntry
import com.madhumangal.qr.QrScreenshotAccessibilityService
import com.madhumangal.qr.ShizukuAvailabilityState
import com.madhumangal.qr.ShizukuStatusSnapshot
import dev.madhu.contract.ScreenQrContract

data class QrUiState(
    val statusMessage: String = "Offline & ready. Pick a screenshot or scan any app screen.",
    val isDecoding: Boolean = false,
    val isFlagSecureSuspected: Boolean = false,
    val primaryCaptureEngine: PrimaryCaptureEngine = PrimaryCaptureEngine.MEDIA_PROJECTION_FALLBACK,
    val isAccessibilitySupported: Boolean = QrScreenshotAccessibilityService.isSupported(),
    val isAccessibilityEnabled: Boolean = false,
    val usePredefinedTileInstant: Boolean = false,
    val shizukuState: ShizukuAvailabilityState = ShizukuAvailabilityState.NOT_INSTALLED,
    val shizukuStatus: ShizukuStatusSnapshot = ShizukuStatusSnapshot(ShizukuAvailabilityState.NOT_INSTALLED),
    val countdownConfig: QrCountdownConfig = QrCountdownConfig(QrCountdownPreset.MS_500, 500L),
    val customCountdownMs: Long = QrCaptureCountdownPrefs.DEFAULT_CUSTOM_DELAY_MS,
    val isFloatingTriggerActive: Boolean = false,
    val activeResults: List<ScreenQrContract.QrResult> = emptyList(),
    val historyEntries: List<QrHistoryEntry> = emptyList(),
    val isHistoryPaused: Boolean = false,
    val canReturnToCaller: Boolean = false,
    val themeMode: QrThemeMode = QrThemeMode.MATERIAL_YOU,
    val showThemeDialog: Boolean = false,
    val showCountdownDialog: Boolean = false,
    val showShizukuDialog: Boolean = false,
    val showFallbackPromptDialog: Boolean = false,
    val showTileGuideDialog: Boolean = false,
    val showSuggestionsSheet: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QrHomeScreen(
    state: QrUiState,
    snackbarHostState: SnackbarHostState,
    onPickScreenshot: () -> Unit,
    onScanScreen: () -> Unit,
    onContinueMediaProjectionFallback: () -> Unit = {},
    onDismissFallbackPrompt: () -> Unit = {},
    onOpenAccessibilitySettings: () -> Unit = {},
    onTogglePredefinedTileInstant: (Boolean) -> Unit = {},
    onShizukuSnap: () -> Unit,
    onPinQsTile: () -> Unit,
    onOpenCountdownSettings: () -> Unit = {},
    onApplyCountdownPreset: (QrCountdownPreset) -> Unit = {},
    onApplyCustomCountdownMs: (String) -> CustomDelayValidation = {
        QrCaptureCountdownPrefs.validateCustomDelayInput(it)
    },
    onDismissCountdownSettings: () -> Unit = {},
    onToggleFloatingTrigger: () -> Unit = {},
    onOpenShizukuSettings: () -> Unit = {},
    onDismissShizukuSettings: () -> Unit = {},
    onSelectShizukuPackage: (String?) -> Unit = {},
    onSaveCustomShizukuPackage: (String) -> Result<String> = { Result.success(it) },
    onClearCustomShizukuPackage: () -> Unit = {},
    onCopyPayload: (text: String, label: String, toast: String) -> Unit,
    onSharePayload: (String) -> Unit,
    onOpenPayload: (ParsedQrPayload) -> Unit,
    onClearActiveResults: () -> Unit,
    onReturnToCaller: () -> Unit = {},
    onToggleHistoryPaused: (Boolean) -> Unit,
    onSelectHistoryEntry: (QrHistoryEntry) -> Unit,
    onDeleteHistoryEntry: (String) -> Unit,
    onClearHistory: () -> Unit,
    onOpenThemePicker: () -> Unit = {},
    onSelectTheme: (QrThemeMode) -> Unit = {},
    onDismissThemePicker: () -> Unit = {},
    onOpenSuggestions: () -> Unit,
    onDismissSuggestions: () -> Unit,
    onDismissTileGuide: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(38.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.QrCodeScanner,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Madhu QR",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} • Offline",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onOpenThemePicker) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = "Theme",
                        )
                    }
                    IconButton(onClick = onOpenSuggestions) {
                        Icon(
                            imageVector = Icons.Rounded.Feedback,
                            contentDescription = "Suggestions Box",
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                PrivacyStatusStrip(
                    statusMessage = state.statusMessage,
                    isDecoding = state.isDecoding,
                    captureEngine = state.primaryCaptureEngine,
                )
            }

            item {
                AnimatedVisibility(visible = state.isFlagSecureSuspected) {
                    FlagSecureWarningBanner()
                }
            }

            item {
                HeroActionHub(
                    captureEngine = state.primaryCaptureEngine,
                    usePredefinedTileInstant = state.usePredefinedTileInstant,
                    onPickScreenshot = onPickScreenshot,
                    onScanScreen = onScanScreen,
                    onPinQsTile = onPinQsTile,
                )
            }

            item {
                CaptureControlsCard(
                    isAccessibilitySupported = state.isAccessibilitySupported,
                    isAccessibilityEnabled = state.isAccessibilityEnabled,
                    usePredefinedTileInstant = state.usePredefinedTileInstant,
                    countdownConfig = state.countdownConfig,
                    isFloatingTriggerActive = state.isFloatingTriggerActive,
                    themeMode = state.themeMode,
                    onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                    onTogglePredefinedTileInstant = onTogglePredefinedTileInstant,
                    onOpenCountdownSettings = onOpenCountdownSettings,
                    onToggleFloatingTrigger = onToggleFloatingTrigger,
                    onOpenThemePicker = onOpenThemePicker,
                )
            }

            item {
                CompactShizukuChipRow(
                    snapshot = state.shizukuStatus,
                    onActionClick = onShizukuSnap,
                    onOpenSettings = onOpenShizukuSettings,
                )
            }

            if (state.activeResults.isNotEmpty()) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Decoded Result${if (state.activeResults.size > 1) "s (${state.activeResults.size})" else ""}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        if (state.canReturnToCaller) {
                            TextButton(onClick = onReturnToCaller) {
                                Text("Done")
                            }
                        }
                        TextButton(onClick = onClearActiveResults) {
                            Text("Dismiss")
                        }
                    }
                }
                items(
                    items = state.activeResults,
                    key = { "${it.format}::${it.payload}" },
                ) { result ->
                    QrResultCard(
                        result = result,
                        onCopy = onCopyPayload,
                        onShare = onSharePayload,
                        onOpen = onOpenPayload,
                    )
                }
            }

            item {
                QrHistorySection(
                    entries = state.historyEntries,
                    isPaused = state.isHistoryPaused,
                    onTogglePaused = onToggleHistoryPaused,
                    onSelectEntry = onSelectHistoryEntry,
                    onDeleteEntry = onDeleteHistoryEntry,
                    onClearAll = onClearHistory,
                )
            }
        }
    }

    if (state.showThemeDialog) {
        QrThemePickerDialog(
            currentMode = state.themeMode,
            onSelectTheme = onSelectTheme,
            onDismiss = onDismissThemePicker,
        )
    }

    if (state.showCountdownDialog) {
        CountdownSettingsDialog(
            currentConfig = state.countdownConfig,
            initialCustomMs = state.customCountdownMs,
            onApplyPreset = onApplyCountdownPreset,
            onApplyCustomMs = onApplyCustomCountdownMs,
            onDismiss = onDismissCountdownSettings,
        )
    }

    if (state.showShizukuDialog) {
        ShizukuSettingsDialog(
            snapshot = state.shizukuStatus,
            onSelectPackage = onSelectShizukuPackage,
            onSaveCustomPackage = onSaveCustomShizukuPackage,
            onClearCustomPackage = onClearCustomShizukuPackage,
            onRunShizukuSnap = onShizukuSnap,
            onDismiss = onDismissShizukuSettings,
        )
    }

    if (state.showSuggestionsSheet) {
        SuggestionsSheet(onDismiss = onDismissSuggestions)
    }

    if (state.showTileGuideDialog) {
        ManualQsTileDialog(onDismiss = onDismissTileGuide)
    }

    if (state.showFallbackPromptDialog) {
        MediaProjectionFallbackDialog(
            isAccessibilitySupported = state.isAccessibilitySupported,
            onEnableAccessibilityScreenshot = onOpenAccessibilitySettings,
            onContinueFallback = onContinueMediaProjectionFallback,
            onDismiss = onDismissFallbackPrompt,
        )
    }
}
