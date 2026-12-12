/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import dev.madhu.contract.ScreenQrContract
import org.json.JSONArray

/**
 * Main screen & IPC entry point for Madhu QR.
 * Handles ACTION_SCAN_SCREEN_QR, ACTION_SEND image shares, ContentProvider PNG pipes,
 * Quick Settings MediaProjection results, and optional Shizuku screencap fallback.
 */
class QrScanActivity : ComponentActivity() {

    private lateinit var statusText: TextView
    private lateinit var flagSecureBanner: TextView
    private lateinit var resultsContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun buildUi() {
        val root = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#07090E"))
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 48, 36, 48)
        }
        val header = TextView(this).apply {
            text = "${getString(R.string.app_name)} v${BuildConfig.VERSION_NAME}"
            textSize = 22f
            setTextColor(Color.parseColor("#F8FAFC"))
        }
        val subheader = TextView(this).apply {
            text = "Zero-permission screen QR decoder (ZXing 3.5.3 • No Camera/Storage/Internet)"
            textSize = 13f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, 6, 0, 20)
        }
        statusText = TextView(this).apply {
            text = "Ready. Use Quick Settings Tile, Share Image, VoiceInteractionSession pipe, or Shizuku."
            textSize = 13f
            setTextColor(Color.parseColor("#38BDF8"))
            setPadding(0, 0, 0, 16)
        }
        flagSecureBanner = TextView(this).apply {
            text = getString(R.string.flag_secure_notice)
            textSize = 13f
            setTextColor(Color.parseColor("#FBBF24"))
            setPadding(24, 18, 24, 18)
            visibility = View.GONE
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#291D0B"))
                cornerRadius = 18f
                setStroke(2, Color.parseColor("#F59E0B"))
            }
        }
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 16, 0, 20)
        }
        val captureTileBtn = Button(this).apply {
            text = "Scan Screen"
            setBackgroundColor(Color.parseColor("#38BDF8"))
            setTextColor(Color.parseColor("#07090E"))
            setOnClickListener {
                startActivity(Intent(this@QrScanActivity, QrMediaProjectionActivity::class.java))
            }
        }
        val shizukuBtn = Button(this).apply {
            text = "Shizuku Snap"
            setBackgroundColor(Color.parseColor("#1E293B"))
            setTextColor(Color.parseColor("#F8FAFC"))
            setOnClickListener { runShizukuHook() }
        }
        actionRow.addView(captureTileBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        actionRow.addView(shizukuBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        resultsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 8, 0, 24)
        }

        column.addView(header)
        column.addView(subheader)
        column.addView(statusText)
        column.addView(flagSecureBanner)
        column.addView(actionRow)
        column.addView(resultsContainer)
        column.addView(SuggestionsBoxView.build(this))
        root.addView(column)
        setContentView(root)
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        if (incoming == null) return
        val preDecodedJson = incoming.getStringExtra(ScreenQrContract.EXTRA_QR_RESULTS)
        val preError = incoming.getIntExtra(ScreenQrContract.EXTRA_ERROR_CODE, ScreenQrContract.ERROR_NONE)
        val flagSecure = incoming.getBooleanExtra(QrProjectionService.EXTRA_FLAG_SECURE, false)
        val detail = incoming.getStringExtra(QrProjectionService.EXTRA_STATUS_DETAIL)

        if (flagSecure || preError == ScreenQrContract.ERROR_FLAG_SECURE) {
            flagSecureBanner.visibility = View.VISIBLE
            statusText.text = detail ?: getString(R.string.flag_secure_notice)
            return
        }
        flagSecureBanner.visibility = View.GONE

        if (!preDecodedJson.isNullOrBlank()) {
            statusText.text = detail ?: "Decoded QR payload(s)"
            renderRawJsonResults(preDecodedJson)
            return
        }

        val streamUri = QrPipeReceiver.extractStreamUri(incoming)
        if (streamUri != null) {
            val outcome = QrPipeReceiver.decodeFromContentUri(contentResolver, streamUri)
            applyOutcome(outcome, returnToCaller = incoming.action == ScreenQrContract.ACTION_SCAN_SCREEN_QR)
        } else if (incoming.action == ScreenQrContract.ACTION_SCAN_SCREEN_QR) {
            statusText.text = "Awaiting screen frame pipe or tap Scan Screen."
        }
    }

    private fun runShizukuHook() {
        ShizukuAvailabilityResolver.handleShizukuScreencapRequest(this) { outcome ->
            applyOutcome(outcome, returnToCaller = false)
        }
    }

    private fun applyOutcome(outcome: QrPipeOutcome, returnToCaller: Boolean) {
        statusText.text = outcome.detail
        flagSecureBanner.visibility = if (outcome.isFlagSecureSuspected) View.VISIBLE else View.GONE
        renderDecodedResults(outcome.results)

        if (returnToCaller) {
            val reply = Intent().apply {
                putExtra(ScreenQrContract.EXTRA_ERROR_CODE, outcome.errorCode)
                if (outcome.results.isNotEmpty()) {
                    putExtra(ScreenQrContract.EXTRA_QR_RESULTS, QrDecoderEngine.serializeResultsJson(outcome.results))
                }
            }
            setResult(Activity.RESULT_OK, reply)
        }
    }

    private fun renderDecodedResults(results: List<ScreenQrContract.QrResult>) {
        resultsContainer.removeAllViews()
        for (res in results) {
            addResultCard(res.format, res.payload)
        }
    }

    private fun renderRawJsonResults(rawJson: String) {
        resultsContainer.removeAllViews()
        val parsedArray = runCatching { JSONArray(rawJson) }.getOrNull()
        if (parsedArray != null && parsedArray.length() > 0) {
            for (i in 0 until parsedArray.length()) {
                val obj = parsedArray.optJSONObject(i) ?: continue
                val payload = obj.optString("payload").takeIf { it.isNotBlank() } ?: continue
                val format = obj.optString("format").ifBlank { "QR_CODE" }
                addResultCard(format, payload)
            }
            if (resultsContainer.childCount > 0) return
        }
        addResultCard("QR_CODE", rawJson)
    }

    private fun addResultCard(format: String, rawPayload: String) {
        val parsed = QrPayloadParser.parse(rawPayload)
        val strokeColor = if (parsed.unsafeSchemeRejected) "#EF4444" else "#38BDF8"
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 20, 24, 20)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F141C"))
                cornerRadius = 18f
                setStroke(2, Color.parseColor(strokeColor))
            }
        }
        val titleView = TextView(this).apply {
            text = "$format • ${parsed.displayTitle}"
            textSize = 12f
            setTextColor(Color.parseColor(if (parsed.unsafeSchemeRejected) "#FCA5A5" else "#38BDF8"))
        }
        val subtitleView = TextView(this).apply {
            text = parsed.displaySubtitle
            textSize = 14f
            setTextColor(Color.parseColor("#F8FAFC"))
            setPadding(0, 4, 0, 4)
        }
        val rawView = TextView(this).apply {
            text = parsed.rawText
            textSize = 12f
            setTextColor(Color.parseColor("#94A3B8"))
            setTextIsSelectable(true)
            setPadding(0, 0, 0, 12)
        }
        val buttonsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val copyBtn = Button(this).apply {
            text = "Copy"
            setOnClickListener { QrActionDispatcher.copyPayload(this@QrScanActivity, parsed.rawText) }
        }
        val shareBtn = Button(this).apply {
            text = "Share"
            setOnClickListener { QrActionDispatcher.sharePayload(this@QrScanActivity, parsed.rawText) }
        }
        buttonsRow.addView(copyBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        buttonsRow.addView(shareBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        QrActionDispatcher.openActionLabel(parsed)?.let { openLabel ->
            val openBtn = Button(this).apply {
                text = openLabel
                setOnClickListener { QrActionDispatcher.openInApp(this@QrScanActivity, parsed) }
            }
            buttonsRow.addView(openBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }

        card.addView(titleView)
        card.addView(subtitleView)
        card.addView(rawView)
        card.addView(buttonsRow)
        resultsContainer.addView(card)
    }
}
