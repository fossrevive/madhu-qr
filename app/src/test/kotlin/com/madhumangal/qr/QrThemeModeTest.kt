/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import com.madhumangal.qr.ui.QrThemeMode
import com.madhumangal.qr.ui.QrThemePrefs
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QrThemeModeTest {

    @Test
    fun `theme prefs persist all 5 theme modes and default to material you`() {
        val ctx = RuntimeEnvironment.getApplication()
        assertEquals(QrThemeMode.MATERIAL_YOU, QrThemePrefs.load(ctx))
        for (mode in QrThemeMode.entries) {
            QrThemePrefs.save(ctx, mode)
            assertEquals(mode, QrThemePrefs.load(ctx))
        }
    }

    @Test
    fun `fromKey falls back safely on unknown value`() {
        assertEquals(QrThemeMode.MATERIAL_YOU, QrThemeMode.fromKey("nonexistent"))
        assertEquals(QrThemeMode.AMOLED, QrThemeMode.fromKey("amoled"))
    }
}
