/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView

/**
 * Builds the Android-native modal dialog shown by [QrTileService] via `showDialog(...)`
 * when "Use predefined tile settings (instant capture on tap)" is disabled.
 */
internal object QrTileDialogHelper {

    fun buildQuickCaptureDialog(
        context: Context,
        engine: PrimaryCaptureEngine,
        initialConfig: QrCountdownConfig,
        initialCustomMs: Long,
        onScanNow: (effectiveDelayMs: Long) -> Unit,
        onCancel: () -> Unit = {},
    ): AlertDialog {
        val density = context.resources.displayMetrics.density
        val padH = (20 * density).toInt()
        val padV = (10 * density).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padH, padV, padH, padV / 2)
        }

        val modeText = if (engine.isZeroPopup) {
            "Zero-popup mode: ${engine.shortLabel}"
        } else {
            "Mode: Screen Cast fallback (enable 1-time Accessibility in app to remove consent popup)"
        }
        val subtitleView = TextView(context).apply {
            text = modeText
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            alpha = 0.85f
            setPadding(0, 0, 0, (12 * density).toInt())
        }
        root.addView(subtitleView)

        val sectionLabel = TextView(context).apply {
            text = "Capture delay"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, 0, 0, (6 * density).toInt())
        }
        root.addView(sectionLabel)

        val customInput = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "Custom delay (0–${QrCaptureCountdownPrefs.MAX_CUSTOM_DELAY_MS} ms)"
            val seed = if (initialConfig.preset == QrCountdownPreset.CUSTOM) initialConfig.delayMs else initialCustomMs
            setText(seed.toString())
            visibility = if (initialConfig.preset == QrCountdownPreset.CUSTOM) View.VISIBLE else View.GONE
        }

        val radioOff = RadioButton(context).apply {
            id = View.generateViewId()
            text = QrCountdownPreset.OFF.label
        }
        val radio500 = RadioButton(context).apply {
            id = View.generateViewId()
            text = QrCountdownPreset.MS_500.label
        }
        val radioCustom = RadioButton(context).apply {
            id = View.generateViewId()
            text = QrCountdownPreset.CUSTOM.label
        }

        val radioGroup = RadioGroup(context).apply {
            orientation = RadioGroup.VERTICAL
            addView(radioOff)
            addView(radio500)
            addView(radioCustom)
            when (initialConfig.preset) {
                QrCountdownPreset.OFF -> check(radioOff.id)
                QrCountdownPreset.MS_500 -> check(radio500.id)
                QrCountdownPreset.CUSTOM -> check(radioCustom.id)
            }
            setOnCheckedChangeListener { _, checkedId ->
                customInput.visibility = if (checkedId == radioCustom.id) View.VISIBLE else View.GONE
                customInput.error = null
            }
        }
        root.addView(radioGroup)
        root.addView(customInput)

        val dialog = AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Scan Screen QR")
            .setView(root)
            .setCancelable(true)
            .setPositiveButton("Scan Now", null)
            .setNegativeButton("Cancel") { d, _ ->
                d.dismiss()
                onCancel()
            }
            .create()

        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnCancelListener { onCancel() }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                val chosenPreset = when (radioGroup.checkedRadioButtonId) {
                    radioOff.id -> QrCountdownPreset.OFF
                    radioCustom.id -> QrCountdownPreset.CUSTOM
                    else -> QrCountdownPreset.MS_500
                }
                val delayMs = if (chosenPreset == QrCountdownPreset.CUSTOM) {
                    when (val validation = QrCaptureCountdownPrefs.saveCustomMs(context, customInput.text.toString())) {
                        is CustomDelayValidation.Valid -> validation.delayMs
                        is CustomDelayValidation.Invalid -> {
                            customInput.error = validation.message
                            return@setOnClickListener
                        }
                    }
                } else {
                    QrCaptureCountdownPrefs.savePreset(context, chosenPreset).delayMs
                }
                dialog.dismiss()
                onScanNow(delayMs)
            }
        }
        return dialog
    }
}
