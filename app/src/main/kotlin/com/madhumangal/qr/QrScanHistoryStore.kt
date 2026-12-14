/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class QrHistoryEntry(
    val id: String,
    val format: String,
    val payload: String,
    val sourceLabel: String,
    val timestampMillis: Long,
) {
    val parsed: ParsedQrPayload
        get() = QrPayloadParser.parse(payload)
}

/**
 * Local-only SharedPreferences JSON store for Recent Scans history.
 * Supports toggleable pause/resume, per-item deletion, and clear-all with zero Room migrations.
 */
class QrScanHistoryStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isPaused(): Boolean = prefs.getBoolean(KEY_PAUSED, false)

    fun setPaused(paused: Boolean) {
        prefs.edit().putBoolean(KEY_PAUSED, paused).apply()
    }

    fun getEntries(): List<QrHistoryEntry> {
        val raw = prefs.getString(KEY_ENTRIES, null) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val list = ArrayList<QrHistoryEntry>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val payload = obj.optString("payload").takeIf { it.isNotBlank() } ?: continue
            val id = obj.optString("id").ifBlank { UUID.randomUUID().toString() }
            val format = obj.optString("format").ifBlank { "QR_CODE" }
            val source = obj.optString("sourceLabel").ifBlank { "Scan" }
            val timestamp = obj.optLong("timestampMillis", 0L)
            list.add(
                QrHistoryEntry(
                    id = id,
                    format = format,
                    payload = payload,
                    sourceLabel = source,
                    timestampMillis = timestamp,
                )
            )
        }
        return list
    }

    fun recordScan(
        format: String,
        payload: String,
        sourceLabel: String,
        timestampMillis: Long = System.currentTimeMillis(),
    ): List<QrHistoryEntry> {
        val cleanPayload = payload.trim()
        val current = getEntries().toMutableList()
        if (isPaused() || cleanPayload.isEmpty()) {
            return current
        }
        current.removeAll { it.payload == cleanPayload }
        current.add(
            0,
            QrHistoryEntry(
                id = UUID.randomUUID().toString(),
                format = format.ifBlank { "QR_CODE" },
                payload = cleanPayload,
                sourceLabel = sourceLabel.ifBlank { "Scan" },
                timestampMillis = timestampMillis,
            )
        )
        val bounded = if (current.size > MAX_ENTRIES) current.take(MAX_ENTRIES) else current
        saveEntries(bounded)
        return bounded
    }

    fun deleteEntry(id: String): List<QrHistoryEntry> {
        val updated = getEntries().filterNot { it.id == id }
        saveEntries(updated)
        return updated
    }

    fun clearAll(): List<QrHistoryEntry> {
        prefs.edit().remove(KEY_ENTRIES).apply()
        return emptyList()
    }

    private fun saveEntries(entries: List<QrHistoryEntry>) {
        val array = JSONArray()
        for (entry in entries) {
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("format", entry.format)
                    .put("payload", entry.payload)
                    .put("sourceLabel", entry.sourceLabel)
                    .put("timestampMillis", entry.timestampMillis)
            )
        }
        prefs.edit().putString(KEY_ENTRIES, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "madhu_qr_scan_history"
        private const val KEY_ENTRIES = "entries_json"
        private const val KEY_PAUSED = "history_paused"
        private const val MAX_ENTRIES = 50
    }
}
