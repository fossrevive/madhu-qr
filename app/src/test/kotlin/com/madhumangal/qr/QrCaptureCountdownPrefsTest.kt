/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class QrCaptureCountdownPrefsTest {

    @Test
    fun `defaults to 500ms preset and persists Off, 500ms, and Custom ms`() {
        val ctx = RuntimeEnvironment.getApplication()
        val initial = QrCaptureCountdownPrefs.loadConfig(ctx)
        assertEquals(QrCountdownPreset.MS_500, initial.preset)
        assertEquals(500L, initial.delayMs)
        assertEquals("500ms", initial.formatBadge())

        val off = QrCaptureCountdownPrefs.savePreset(ctx, QrCountdownPreset.OFF)
        assertEquals(QrCountdownPreset.OFF, off.preset)
        assertEquals(0L, off.delayMs)
        assertEquals("Off", off.formatBadge())

        val customRes = QrCaptureCountdownPrefs.saveCustomMs(ctx, " 2250 ")
        assertTrue(customRes is CustomDelayValidation.Valid)
        val loaded = QrCaptureCountdownPrefs.loadConfig(ctx)
        assertEquals(QrCountdownPreset.CUSTOM, loaded.preset)
        assertEquals(2250L, loaded.delayMs)
        assertEquals("2250ms", loaded.formatBadge())

        val restored500 = QrCaptureCountdownPrefs.savePreset(ctx, QrCountdownPreset.MS_500)
        assertEquals(500L, restored500.delayMs)
    }

    @Test
    fun `custom ms validator rejects blank, non-numeric, negative, and out-of-range values`() {
        assertTrue(QrCaptureCountdownPrefs.validateCustomDelayInput("") is CustomDelayValidation.Invalid)
        assertTrue(QrCaptureCountdownPrefs.validateCustomDelayInput("   ") is CustomDelayValidation.Invalid)
        assertTrue(QrCaptureCountdownPrefs.validateCustomDelayInput("-100") is CustomDelayValidation.Invalid)
        assertTrue(QrCaptureCountdownPrefs.validateCustomDelayInput("12abc") is CustomDelayValidation.Invalid)
        assertTrue(QrCaptureCountdownPrefs.validateCustomDelayInput("30001") is CustomDelayValidation.Invalid)

        val zero = QrCaptureCountdownPrefs.validateCustomDelayInput("0")
        assertEquals(CustomDelayValidation.Valid(0L), zero)
        val max = QrCaptureCountdownPrefs.validateCustomDelayInput("30000")
        assertEquals(CustomDelayValidation.Valid(30_000L), max)
    }

    @Test
    fun `resolveServiceSettleDelayMs uses minimal consent settle for 0ms and honors higher delays`() {
        assertEquals(
            QrCaptureCountdownPrefs.MIN_OFF_SETTLE_DELAY_MS,
            QrCaptureCountdownPrefs.resolveServiceSettleDelayMs(0L),
        )
        assertEquals(500L, QrCaptureCountdownPrefs.resolveServiceSettleDelayMs(500L))
        assertEquals(2500L, QrCaptureCountdownPrefs.resolveServiceSettleDelayMs(2500L))
        assertEquals(
            QrCaptureCountdownPrefs.MAX_CUSTOM_DELAY_MS,
            QrCaptureCountdownPrefs.resolveServiceSettleDelayMs(99_999L),
        )
    }

    @Test
    fun `predefined tile instant capture defaults to false and persists toggle`() {
        val ctx = RuntimeEnvironment.getApplication()
        assertFalse(QrCaptureCountdownPrefs.isPredefinedTileInstantCaptureEnabled(ctx))
        assertTrue(QrTileService.shouldShowDialogOnTap(ctx))

        QrCaptureCountdownPrefs.setPredefinedTileInstantCaptureEnabled(ctx, true)
        assertTrue(QrCaptureCountdownPrefs.isPredefinedTileInstantCaptureEnabled(ctx))
        assertFalse(QrTileService.shouldShowDialogOnTap(ctx))

        QrCaptureCountdownPrefs.setPredefinedTileInstantCaptureEnabled(ctx, false)
        assertFalse(QrCaptureCountdownPrefs.isPredefinedTileInstantCaptureEnabled(ctx))
        assertTrue(QrTileService.shouldShowDialogOnTap(ctx))
    }
}
