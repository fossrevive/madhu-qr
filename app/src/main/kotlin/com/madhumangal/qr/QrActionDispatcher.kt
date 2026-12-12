/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast

/**
 * Safe 1-tap action dispatcher for typed QR payloads: Copy, Share, and Open-in-App.
 * Never dispatches Intents for rejected/unsafe URI schemes.
 */
object QrActionDispatcher {

    fun copyPayload(
        context: Context,
        text: String,
        label: String = "QR Payload",
        toastMessage: String = "Copied QR payload",
    ) {
        context.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
    }

    fun sharePayload(context: Context, text: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "Share QR Payload"))
        }.onFailure {
            Toast.makeText(context, "No app available to share payload.", Toast.LENGTH_SHORT).show()
        }
    }

    fun openActionLabel(parsed: ParsedQrPayload): String? = when (parsed.type) {
        QrPayloadType.UPI_PAY -> if (parsed.canOpenInApp) "Open UPI" else null
        QrPayloadType.WEB_URL -> if (parsed.canOpenInApp) "Open Link" else null
        QrPayloadType.WIFI_CONFIG -> "Wi-Fi Settings"
        QrPayloadType.EMAIL -> if (parsed.canOpenInApp) "Send Email" else null
        QrPayloadType.PHONE -> if (parsed.canOpenInApp) "Dial" else null
        QrPayloadType.GEO -> if (parsed.canOpenInApp) "Open Map" else null
        QrPayloadType.PLAIN_TEXT -> null
    }

    fun buildOpenIntent(parsed: ParsedQrPayload): Intent? {
        if (parsed.unsafeSchemeRejected) return null
        return when (parsed.type) {
            QrPayloadType.UPI_PAY,
            QrPayloadType.WEB_URL,
            QrPayloadType.GEO,
            -> parsed.actionUri?.let { Intent(Intent.ACTION_VIEW, Uri.parse(it)) }
            QrPayloadType.EMAIL ->
                parsed.actionUri?.let { Intent(Intent.ACTION_SENDTO, Uri.parse(it)) }
            QrPayloadType.PHONE ->
                parsed.actionUri?.let { Intent(Intent.ACTION_DIAL, Uri.parse(it)) }
            QrPayloadType.WIFI_CONFIG ->
                Intent(Settings.ACTION_WIFI_SETTINGS)
            QrPayloadType.PLAIN_TEXT -> null
        }
    }

    fun openInApp(context: Context, parsed: ParsedQrPayload): Boolean {
        if (parsed.unsafeSchemeRejected) {
            Toast.makeText(context, "Blocked unsafe URI scheme.", Toast.LENGTH_SHORT).show()
            return false
        }
        val wifiPassword = parsed.wifiDetails?.password
        if (parsed.type == QrPayloadType.WIFI_CONFIG && !wifiPassword.isNullOrEmpty()) {
            copyPayload(
                context = context,
                text = wifiPassword,
                label = "Wi-Fi Password",
                toastMessage = "Wi-Fi password copied; opening Wi-Fi settings.",
            )
        }
        val intent = buildOpenIntent(parsed) ?: return false
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrElse {
            Toast.makeText(context, "No compatible app found to open this QR.", Toast.LENGTH_SHORT).show()
            false
        }
    }
}
