/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import dev.madhu.contract.ScreenQrContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QrDecoderEngineTest {

    @Test
    fun `decodes synthetic QR pixel matrix via ZXing 3_5_3`() {
        val expected = "madhu://qr/zero-permission-test"
        val size = 256
        val matrix = QRCodeWriter().encode(expected, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                pixels[y * size + x] = if (matrix.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
        }

        val results = QrDecoderEngine.decodeArgbPixels(size, size, pixels)
        assertEquals(1, results.size)
        assertEquals(expected, results[0].payload)
        assertEquals("QR_CODE", results[0].format)
        assertEquals(ScreenQrContract.ERROR_NONE, results[0].errorCode)
        assertFalse(QrDecoderEngine.isUniformBlankFrame(pixels))
    }

    @Test
    fun `detects uniform blank frame as FLAG_SECURE candidate`() {
        val blank = IntArray(64 * 64) { 0xFF000000.toInt() }
        assertTrue(QrDecoderEngine.isUniformBlankFrame(blank))
        assertTrue(QrDecoderEngine.decodeArgbPixels(64, 64, blank).isEmpty())
    }
}
