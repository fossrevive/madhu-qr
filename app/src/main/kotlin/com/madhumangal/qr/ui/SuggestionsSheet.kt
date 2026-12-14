/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.madhumangal.qr.BuildConfig
import com.madhumangal.qr.FeedbackCategory
import com.madhumangal.qr.FeedbackEmailTrigger
import com.madhumangal.qr.FeedbackLaunchResult

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SuggestionsSheet(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var selectedCategory by rememberSaveable { mutableStateOf(FeedbackCategory.BUG) }
    var message by rememberSaveable { mutableStateOf("") }
    var includeDiagnostics by rememberSaveable { mutableStateOf(true) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Suggestions Box",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Offline handoff to ${BuildConfig.FEEDBACK_EMAIL} • Zero INTERNET permission",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FeedbackCategory.entries.forEach { category ->
                    FilterChip(
                        selected = selectedCategory == category,
                        onClick = { selectedCategory = category },
                        label = { Text(category.label) },
                    )
                }
            }

            OutlinedTextField(
                value = message,
                onValueChange = { message = it },
                label = { Text("Describe bug, idea, or QR edge case") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Include non-PII diagnostics",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "App version, Android API level, device model only",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = includeDiagnostics,
                    onCheckedChange = { includeDiagnostics = it },
                )
            }

            if (includeDiagnostics) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = FeedbackEmailTrigger.formatNonPiiDeviceInfo(),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        val res = FeedbackEmailTrigger.launchEmail(
                            context,
                            selectedCategory,
                            message,
                            includeDiagnostics,
                        )
                        handleFeedbackLaunchResult(context, res)
                    }
                ) {
                    Text("Email")
                }
                OutlinedButton(
                    onClick = {
                        val res = FeedbackEmailTrigger.launchTelegramHandoff(
                            context,
                            selectedCategory,
                            message,
                            includeDiagnostics,
                        )
                        handleFeedbackLaunchResult(context, res)
                    }
                ) {
                    Text("Telegram")
                }
                OutlinedButton(
                    onClick = {
                        handleFeedbackLaunchResult(context, FeedbackEmailTrigger.launchGitHubIssues(context))
                    }
                ) {
                    Text("GitHub")
                }
                OutlinedButton(
                    onClick = {
                        val ok = FeedbackEmailTrigger.copySuggestionDraft(
                            context,
                            selectedCategory,
                            message,
                            includeDiagnostics,
                        )
                        Toast.makeText(
                            context,
                            if (ok) "Draft copied" else "Enter a message first",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                ) {
                    Text("Copy")
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

private fun handleFeedbackLaunchResult(context: Context, result: FeedbackLaunchResult) {
    val msg = when (result) {
        FeedbackLaunchResult.Launched -> return
        FeedbackLaunchResult.EmptyMessage -> "Please enter feedback text first."
        FeedbackLaunchResult.NoHandlerFound -> "No compatible email/browser app found; use Copy."
    }
    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
}
