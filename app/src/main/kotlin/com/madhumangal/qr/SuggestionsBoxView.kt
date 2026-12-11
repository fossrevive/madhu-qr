/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Lightweight zero-INTERNET In-App Suggestions Box panel supporting category selection,
 * optional non-PII device diagnostics toggle, and Email/Telegram/GitHub handoff.
 */
object SuggestionsBoxView {

    fun build(context: Context): View {
        var selectedCategory = FeedbackCategory.BUG
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 28, 32, 28)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F141C"))
                cornerRadius = 24f
                setStroke(2, Color.parseColor("#222F3E"))
            }
        }

        val title = TextView(context).apply {
            text = "Suggestions Box (Offline Handoff)"
            textSize = 16f
            setTextColor(Color.parseColor("#F8FAFC"))
        }
        val subtitle = TextView(context).apply {
            text = "Recipient: ${context.getString(R.string.feedback_email)} • Zero INTERNET permission"
            textSize = 12f
            setTextColor(Color.parseColor("#94A3B8"))
        }
        container.addView(title)
        container.addView(subtitle)

        val categoryRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 16, 0, 12)
        }
        val catButtons = mutableMapOf<FeedbackCategory, Button>()
        fun refreshCategoryButtons() {
            for ((cat, btn) in catButtons) {
                val active = cat == selectedCategory
                btn.setBackgroundColor(Color.parseColor(if (active) "#38BDF8" else "#1E293B"))
                btn.setTextColor(Color.parseColor(if (active) "#07090E" else "#E2E8F0"))
            }
        }
        for (cat in FeedbackCategory.entries) {
            val btn = Button(context).apply {
                text = cat.name
                textSize = 11f
                setPadding(12, 8, 12, 8)
                setOnClickListener {
                    selectedCategory = cat
                    refreshCategoryButtons()
                }
            }
            catButtons[cat] = btn
            categoryRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        refreshCategoryButtons()
        container.addView(categoryRow)

        val messageInput = EditText(context).apply {
            hint = "Describe bug, feature request, or QR decode edge case..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.parseColor("#F8FAFC"))
            setBackgroundColor(Color.parseColor("#07090E"))
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setPadding(20, 16, 20, 16)
        }
        container.addView(messageInput)

        val devicePreview = TextView(context).apply {
            text = FeedbackEmailTrigger.formatNonPiiDeviceInfo()
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, 8, 0, 8)
        }
        val includeDeviceCheck = CheckBox(context).apply {
            text = "Include non-PII device info (API level, app version)"
            isChecked = true
            setTextColor(Color.parseColor("#E2E8F0"))
            setOnCheckedChangeListener { _, checked ->
                devicePreview.visibility = if (checked) View.VISIBLE else View.GONE
            }
        }
        container.addView(includeDeviceCheck)
        container.addView(devicePreview)

        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 12, 0, 0)
        }
        val emailBtn = Button(context).apply {
            text = "Email"
            setBackgroundColor(Color.parseColor("#38BDF8"))
            setTextColor(Color.parseColor("#07090E"))
            setOnClickListener {
                val res = FeedbackEmailTrigger.launchEmail(
                    context,
                    selectedCategory,
                    messageInput.text.toString(),
                    includeDeviceCheck.isChecked,
                )
                handleLaunchFeedback(context, res)
            }
        }
        val tgBtn = Button(context).apply {
            text = "Telegram"
            setBackgroundColor(Color.parseColor("#1E293B"))
            setTextColor(Color.parseColor("#F8FAFC"))
            setOnClickListener {
                val res = FeedbackEmailTrigger.launchTelegramHandoff(
                    context,
                    selectedCategory,
                    messageInput.text.toString(),
                    includeDeviceCheck.isChecked,
                )
                handleLaunchFeedback(context, res)
            }
        }
        val ghBtn = Button(context).apply {
            text = "GitHub"
            setBackgroundColor(Color.parseColor("#1E293B"))
            setTextColor(Color.parseColor("#F8FAFC"))
            setOnClickListener {
                handleLaunchFeedback(context, FeedbackEmailTrigger.launchGitHubIssues(context))
            }
        }
        val copyBtn = Button(context).apply {
            text = "Copy"
            setBackgroundColor(Color.parseColor("#1E293B"))
            setTextColor(Color.parseColor("#F8FAFC"))
            setOnClickListener {
                val ok = FeedbackEmailTrigger.copySuggestionDraft(
                    context,
                    selectedCategory,
                    messageInput.text.toString(),
                    includeDeviceCheck.isChecked,
                )
                Toast.makeText(context, if (ok) "Draft copied" else "Enter a message first", Toast.LENGTH_SHORT).show()
            }
        }
        for (btn in listOf(emailBtn, tgBtn, ghBtn, copyBtn)) {
            actionsRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        container.addView(actionsRow)
        return container
    }

    private fun handleLaunchFeedback(context: Context, result: FeedbackLaunchResult) {
        val msg = when (result) {
            FeedbackLaunchResult.Launched -> return
            FeedbackLaunchResult.EmptyMessage -> "Please enter feedback text first"
            FeedbackLaunchResult.NoHandlerFound -> "No compatible email/browser app found; use Copy."
        }
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }
}
