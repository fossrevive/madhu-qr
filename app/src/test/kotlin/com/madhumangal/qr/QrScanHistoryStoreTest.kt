/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class QrScanHistoryStoreTest {

    private lateinit var store: QrScanHistoryStore

    @Before
    fun setUp() {
        val context: Context = RuntimeEnvironment.getApplication()
        store = QrScanHistoryStore(context)
        store.clearAll()
        store.setPaused(false)
    }

    @Test
    fun `records, deduplicates, and persists scan entries`() {
        store.recordScan("QR_CODE", "https://fossrevive.org", "Screenshot", timestampMillis = 1000L)
        store.recordScan("QR_CODE", "upi://pay?pa=shop@upi&pn=Shop", "Screen Scan", timestampMillis = 2000L)
        // Re-scanning an existing payload moves it to top without duplicating
        store.recordScan("QR_CODE", "https://fossrevive.org", "Shizuku Snap", timestampMillis = 3000L)

        val entries = QrScanHistoryStore(RuntimeEnvironment.getApplication()).getEntries()
        assertEquals(2, entries.size)
        assertEquals("https://fossrevive.org", entries[0].payload)
        assertEquals("Shizuku Snap", entries[0].sourceLabel)
        assertEquals("upi://pay?pa=shop@upi&pn=Shop", entries[1].payload)
    }

    @Test
    fun `pause stops recording until resumed`() {
        store.recordScan("QR_CODE", "first", "Image", timestampMillis = 100L)
        store.setPaused(true)
        assertTrue(store.isPaused())

        store.recordScan("QR_CODE", "second-ignored", "Image", timestampMillis = 200L)
        assertEquals(1, store.getEntries().size)
        assertEquals("first", store.getEntries()[0].payload)

        store.setPaused(false)
        assertFalse(store.isPaused())
        store.recordScan("QR_CODE", "third-recorded", "Image", timestampMillis = 300L)
        assertEquals(2, store.getEntries().size)
        assertEquals("third-recorded", store.getEntries()[0].payload)
    }

    @Test
    fun `supports per-item delete and clear all`() {
        val afterFirst = store.recordScan("QR_CODE", "item-1", "Image", timestampMillis = 100L)
        val afterSecond = store.recordScan("QR_CODE", "item-2", "Image", timestampMillis = 200L)
        assertEquals(2, afterSecond.size)
        assertEquals(1, afterFirst.size)

        val remaining = store.deleteEntry(afterSecond[0].id)
        assertEquals(1, remaining.size)
        assertEquals("item-1", remaining[0].payload)

        val cleared = store.clearAll()
        assertTrue(cleared.isEmpty())
        assertTrue(store.getEntries().isEmpty())
    }
}
