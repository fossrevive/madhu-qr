/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

enum class QrPayloadType {
    UPI_PAY,
    WEB_URL,
    WIFI_CONFIG,
    EMAIL,
    PHONE,
    GEO,
    PLAIN_TEXT,
}

data class WifiConfigDetails(
    val ssid: String,
    val securityType: String,
    val password: String,
    val isHidden: Boolean = false,
)

data class UpiPayDetails(
    val payeeAddress: String,
    val payeeName: String?,
    val amount: String?,
    val currency: String?,
    val transactionNote: String?,
)

data class ParsedQrPayload(
    val rawText: String,
    val type: QrPayloadType,
    val displayTitle: String,
    val displaySubtitle: String,
    val actionUri: String? = null,
    val wifiDetails: WifiConfigDetails? = null,
    val upiDetails: UpiPayDetails? = null,
    val unsafeSchemeRejected: Boolean = false,
) {
    val canOpenInApp: Boolean
        get() = actionUri != null && !unsafeSchemeRejected
}

/**
 * Pure-Kotlin offline QR payload classifier and URI sanitizer.
 * Rejects unsafe schemes (javascript:, file:, intent:, data:, content:, vbscript:)
 * and operates with zero network or Android framework dependencies.
 */
object QrPayloadParser {

    private val SCHEME_REGEX = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):")
    private val REJECTED_SCHEMES = setOf(
        "javascript",
        "file",
        "intent",
        "data",
        "vbscript",
        "content",
        "android-app",
    )

    fun parse(rawPayload: String): ParsedQrPayload {
        val trimmed = rawPayload.trim()
        if (trimmed.isEmpty()) {
            return plainText(trimmed, "")
        }

        val leadingScheme = extractLeadingScheme(trimmed)
        if (leadingScheme != null && leadingScheme in REJECTED_SCHEMES) {
            return ParsedQrPayload(
                rawText = trimmed,
                type = QrPayloadType.PLAIN_TEXT,
                displayTitle = "Plain Text",
                displaySubtitle = "Unsafe URI scheme rejected ($leadingScheme:)",
                actionUri = null,
                unsafeSchemeRejected = true,
            )
        }

        if (trimmed.startsWith("WIFI:", ignoreCase = true)) {
            parseWifi(trimmed)?.let { return it }
        }
        if (trimmed.startsWith("upi://pay", ignoreCase = true)) {
            parseUpi(trimmed)?.let { return it }
        }
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            parseWebUrl(trimmed)?.let { return it }
        }
        if (trimmed.startsWith("mailto:", ignoreCase = true)) {
            parseMailto(trimmed)?.let { return it }
        }
        if (trimmed.startsWith("tel:", ignoreCase = true)) {
            parseTel(trimmed)?.let { return it }
        }
        if (trimmed.startsWith("geo:", ignoreCase = true)) {
            parseGeo(trimmed)?.let { return it }
        }

        return plainText(trimmed, trimmed.take(120))
    }

    private fun extractLeadingScheme(value: String): String? =
        SCHEME_REGEX.find(value)?.groupValues?.getOrNull(1)?.lowercase()

    private fun hasUnsafeWhitespaceOrControl(value: String): Boolean =
        value.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }

    private fun parseUpi(raw: String): ParsedQrPayload? {
        if (hasUnsafeWhitespaceOrControl(raw)) return null
        val queryStart = raw.indexOf('?')
        val query = if (queryStart >= 0) raw.substring(queryStart + 1) else ""
        val params = parseQueryParams(query)
        val payeeAddress = params["pa"]?.trim().orEmpty()
        if (payeeAddress.isEmpty()) return null

        val payeeName = params["pn"]?.trim()?.takeIf { it.isNotEmpty() }
        val amount = params["am"]?.trim()?.takeIf { it.isNotEmpty() }
        val currency = params["cu"]?.trim()?.takeIf { it.isNotEmpty() }
        val note = params["tn"]?.trim()?.takeIf { it.isNotEmpty() }

        val label = payeeName ?: payeeAddress
        val subtitle = buildString {
            append("To: ")
            append(label)
            if (amount != null) {
                append(" • ")
                append(currency ?: "INR")
                append(" ")
                append(amount)
            }
        }
        return ParsedQrPayload(
            rawText = raw,
            type = QrPayloadType.UPI_PAY,
            displayTitle = "UPI Payment",
            displaySubtitle = subtitle,
            actionUri = raw,
            upiDetails = UpiPayDetails(
                payeeAddress = payeeAddress,
                payeeName = payeeName,
                amount = amount,
                currency = currency,
                transactionNote = note,
            ),
        )
    }

    private fun parseWebUrl(raw: String): ParsedQrPayload? {
        if (hasUnsafeWhitespaceOrControl(raw)) return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        return ParsedQrPayload(
            rawText = raw,
            type = QrPayloadType.WEB_URL,
            displayTitle = "Web Link",
            displaySubtitle = host,
            actionUri = raw,
        )
    }

    private fun parseWifi(raw: String): ParsedQrPayload? {
        val body = raw.substring(5) // after "WIFI:"
        val fields = splitUnescaped(body, ';')
        var ssid = ""
        var security = "nopass"
        var password = ""
        var hidden = false

        for (field in fields) {
            if (field.isEmpty()) continue
            val colonIdx = findUnescapedColon(field)
            if (colonIdx <= 0) continue
            val key = field.substring(0, colonIdx).uppercase()
            val value = unescapeWifiValue(field.substring(colonIdx + 1))
            when (key) {
                "S" -> ssid = value
                "T" -> if (value.isNotBlank()) security = value
                "P" -> password = value
                "H" -> hidden = value.equals("true", ignoreCase = true)
            }
        }
        if (ssid.isBlank()) return null

        return ParsedQrPayload(
            rawText = raw,
            type = QrPayloadType.WIFI_CONFIG,
            displayTitle = "Wi-Fi Network",
            displaySubtitle = "$ssid ($security)",
            actionUri = null,
            wifiDetails = WifiConfigDetails(
                ssid = ssid,
                securityType = security,
                password = password,
                isHidden = hidden,
            ),
        )
    }

    private fun parseMailto(raw: String): ParsedQrPayload? {
        if (hasUnsafeWhitespaceOrControl(raw)) return null
        val afterScheme = raw.substring(7)
        val recipient = afterScheme.substringBefore('?').trim()
        if (recipient.isEmpty() && !afterScheme.contains('?')) return null
        return ParsedQrPayload(
            rawText = raw,
            type = QrPayloadType.EMAIL,
            displayTitle = "Email",
            displaySubtitle = recipient.ifEmpty { raw },
            actionUri = raw,
        )
    }

    private fun parseTel(raw: String): ParsedQrPayload? {
        if (hasUnsafeWhitespaceOrControl(raw)) return null
        val number = raw.substring(4).trim()
        if (number.isEmpty() || !number.any { it.isDigit() }) return null
        return ParsedQrPayload(
            rawText = raw,
            type = QrPayloadType.PHONE,
            displayTitle = "Phone Number",
            displaySubtitle = number,
            actionUri = raw,
        )
    }

    private fun parseGeo(raw: String): ParsedQrPayload? {
        if (hasUnsafeWhitespaceOrControl(raw)) return null
        val coords = raw.substring(4).trim()
        if (coords.isEmpty()) return null
        return ParsedQrPayload(
            rawText = raw,
            type = QrPayloadType.GEO,
            displayTitle = "Location",
            displaySubtitle = coords,
            actionUri = raw,
        )
    }

    private fun plainText(raw: String, subtitle: String): ParsedQrPayload = ParsedQrPayload(
        rawText = raw,
        type = QrPayloadType.PLAIN_TEXT,
        displayTitle = "Plain Text",
        displaySubtitle = subtitle,
        actionUri = null,
    )

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            val rawKey = if (idx >= 0) pair.substring(0, idx) else pair
            val rawVal = if (idx >= 0) pair.substring(idx + 1) else ""
            val key = decodeComponent(rawKey)
            val value = decodeComponent(rawVal)
            if (key.isNotEmpty()) {
                result[key] = value
            }
        }
        return result
    }

    private fun decodeComponent(value: String): String =
        runCatching { URLDecoder.decode(value, StandardCharsets.UTF_8.name()) }
            .getOrDefault(value)

    private fun splitUnescaped(input: String, delimiter: Char): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var escaped = false
        for (ch in input) {
            if (escaped) {
                current.append('\\').append(ch)
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == delimiter) {
                parts.add(current.toString())
                current.setLength(0)
            } else {
                current.append(ch)
            }
        }
        if (escaped) current.append('\\')
        if (current.isNotEmpty()) parts.add(current.toString())
        return parts
    }

    private fun findUnescapedColon(input: String): Int {
        var escaped = false
        for (i in input.indices) {
            val ch = input[i]
            if (escaped) {
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == ':') {
                return i
            }
        }
        return -1
    }

    private fun unescapeWifiValue(value: String): String {
        val sb = StringBuilder(value.length)
        var escaped = false
        for (ch in value) {
            if (escaped) {
                sb.append(ch)
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else {
                sb.append(ch)
            }
        }
        if (escaped) sb.append('\\')
        return sb.toString()
    }
}
