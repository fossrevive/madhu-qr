/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrPayloadParserTest {

    @Test
    fun `parses UPI payment payload with payee name and amount`() {
        val raw = "upi://pay?pa=merchant@upi&pn=Chai%20Point&am=45.00&cu=INR&tn=Order%2012"
        val parsed = QrPayloadParser.parse(raw)

        assertEquals(QrPayloadType.UPI_PAY, parsed.type)
        assertTrue(parsed.canOpenInApp)
        assertFalse(parsed.unsafeSchemeRejected)
        assertEquals(raw, parsed.actionUri)
        assertEquals("merchant@upi", parsed.upiDetails?.payeeAddress)
        assertEquals("Chai Point", parsed.upiDetails?.payeeName)
        assertEquals("45.00", parsed.upiDetails?.amount)
        assertEquals("INR", parsed.upiDetails?.currency)
        assertEquals("Order 12", parsed.upiDetails?.transactionNote)
        assertTrue(parsed.displaySubtitle.contains("Chai Point"))
        assertTrue(parsed.displaySubtitle.contains("45.00"))
    }

    @Test
    fun `parses HTTPS and HTTP web URLs cleanly`() {
        val httpsRaw = "https://f-droid.org/en/packages/io.github.fossrevive.qr/"
        val parsedHttps = QrPayloadParser.parse(httpsRaw)
        assertEquals(QrPayloadType.WEB_URL, parsedHttps.type)
        assertTrue(parsedHttps.canOpenInApp)
        assertEquals("f-droid.org", parsedHttps.displaySubtitle)
        assertEquals(httpsRaw, parsedHttps.actionUri)

        val httpRaw = "http://localhost:8080/status"
        val parsedHttp = QrPayloadParser.parse(httpRaw)
        assertEquals(QrPayloadType.WEB_URL, parsedHttp.type)
        assertTrue(parsedHttp.canOpenInApp)
        assertEquals("localhost", parsedHttp.displaySubtitle)
    }

    @Test
    fun `parses Wi-Fi config with escaped characters`() {
        val raw = "WIFI:T:WPA2;S:Cafe\\;Guest;P:pass\\:123;H:true;;"
        val parsed = QrPayloadParser.parse(raw)

        assertEquals(QrPayloadType.WIFI_CONFIG, parsed.type)
        assertFalse(parsed.unsafeSchemeRejected)
        assertEquals("Cafe;Guest", parsed.wifiDetails?.ssid)
        assertEquals("WPA2", parsed.wifiDetails?.securityType)
        assertEquals("pass:123", parsed.wifiDetails?.password)
        assertEquals(true, parsed.wifiDetails?.isHidden)
    }

    @Test
    fun `parses mailto tel and geo URIs`() {
        val mail = QrPayloadParser.parse("mailto:fossrevive@proton.me?subject=Hello")
        assertEquals(QrPayloadType.EMAIL, mail.type)
        assertTrue(mail.canOpenInApp)
        assertEquals("fossrevive@proton.me", mail.displaySubtitle)

        val tel = QrPayloadParser.parse("tel:+919876543210")
        assertEquals(QrPayloadType.PHONE, tel.type)
        assertTrue(tel.canOpenInApp)
        assertEquals("+919876543210", tel.displaySubtitle)

        val geo = QrPayloadParser.parse("geo:12.9716,77.5946?q=Bengaluru")
        assertEquals(QrPayloadType.GEO, geo.type)
        assertTrue(geo.canOpenInApp)
        assertTrue(geo.displaySubtitle.startsWith("12.9716,77.5946"))
    }

    @Test
    fun `parses plain text without action URI`() {
        val parsed = QrPayloadParser.parse("Offline recovery note 2026")
        assertEquals(QrPayloadType.PLAIN_TEXT, parsed.type)
        assertFalse(parsed.canOpenInApp)
        assertFalse(parsed.unsafeSchemeRejected)
        assertNull(parsed.actionUri)
    }

    @Test
    fun `rejects javascript file intent and data URI schemes safely`() {
        val unsafePayloads = listOf(
            "javascript:alert(document.cookie)",
            "JAVASCRIPT:void(0)",
            "file:///etc/passwd",
            "intent://scan/#Intent;scheme=zxing;package=com.example;end",
            "data:text/html,<script>alert(1)</script>",
            "content://media/external/images/media/1",
            "vbscript:msgbox(1)",
            "android-app://com.example.target/https/evil.example",
        )
        for (payload in unsafePayloads) {
            val parsed = QrPayloadParser.parse(payload)
            assertEquals("Expected PLAIN_TEXT for $payload", QrPayloadType.PLAIN_TEXT, parsed.type)
            assertTrue("Expected unsafeSchemeRejected for $payload", parsed.unsafeSchemeRejected)
            assertFalse("Expected canOpenInApp=false for $payload", parsed.canOpenInApp)
            assertNull("Expected null actionUri for $payload", parsed.actionUri)
        }
    }
}
