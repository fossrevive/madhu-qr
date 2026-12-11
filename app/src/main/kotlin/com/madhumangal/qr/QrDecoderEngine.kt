/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.graphics.Bitmap
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.Result
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.GenericMultipleBarcodeReader
import dev.madhu.contract.ScreenQrContract
import java.util.EnumMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * Offline ZXing 3.5.3 multi-QR and barcode decoder operating strictly on in-memory
 * ARGB pixel buffers or Android Bitmaps with zero network or storage permissions.
 */
object QrDecoderEngine {

    fun decodeBitmap(bitmap: Bitmap): List<ScreenQrContract.QrResult> {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return emptyList()
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        return decodeArgbPixels(width, height, pixels)
    }

    fun decodeArgbPixels(
        width: Int,
        height: Int,
        argbPixels: IntArray,
    ): List<ScreenQrContract.QrResult> {
        if (width <= 0 || height <= 0 || argbPixels.size < width * height) {
            return emptyList()
        }
        val source = RGBLuminanceSource(width, height, argbPixels)
        val binary = BinaryBitmap(HybridBinarizer(source))
        val hints = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
            put(DecodeHintType.TRY_HARDER, true)
            put(DecodeHintType.ALSO_INVERTED, true)
        }

        val multi = runCatching {
            GenericMultipleBarcodeReader(MultiFormatReader()).decodeMultiple(binary, hints).toList()
        }.getOrNull().orEmpty()

        val rawResults: List<Result> = multi.ifEmpty {
            runCatching { listOf(MultiFormatReader().decode(binary, hints)) }
                .getOrNull()
                .orEmpty()
        }

        val seen = LinkedHashSet<String>()
        val mapped = mutableListOf<ScreenQrContract.QrResult>()
        for (result in rawResults) {
            val payload = result.text?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val format = result.barcodeFormat?.name ?: "QR_CODE"
            val dedupeKey = "$format::$payload"
            if (!seen.add(dedupeKey)) continue
            mapped.add(
                ScreenQrContract.QrResult(
                    payload = payload,
                    format = format,
                    bounds = computeBounds(result, width, height),
                    errorCode = ScreenQrContract.ERROR_NONE,
                )
            )
        }
        return mapped
    }

    fun isUniformBlankFrame(argbPixels: IntArray, sampleStep: Int = 16): Boolean {
        if (argbPixels.isEmpty()) return true
        val step = maxOf(1, sampleStep)
        val firstRgb = argbPixels[0] and 0x00FFFFFF
        var idx = step
        while (idx < argbPixels.size) {
            if ((argbPixels[idx] and 0x00FFFFFF) != firstRgb) {
                return false
            }
            idx += step
        }
        return true
    }

    fun serializeResultsJson(results: List<ScreenQrContract.QrResult>): String {
        val array = JSONArray()
        for (item in results) {
            val obj = JSONObject()
                .put("payload", item.payload)
                .put("format", item.format)
                .put("errorCode", item.errorCode)
            item.bounds?.let { b ->
                obj.put(
                    "bounds",
                    JSONObject()
                        .put("left", b.left)
                        .put("top", b.top)
                        .put("right", b.right)
                        .put("bottom", b.bottom)
                )
            }
            array.put(obj)
        }
        return array.toString()
    }

    private fun computeBounds(result: Result, width: Int, height: Int): ScreenQrContract.QrBounds {
        val points = result.resultPoints?.filterNotNull().orEmpty()
        if (points.isEmpty()) {
            return ScreenQrContract.QrBounds(0, 0, width, height)
        }
        val minX = points.minOf { it.x }.toInt().coerceIn(0, width)
        val minY = points.minOf { it.y }.toInt().coerceIn(0, height)
        val maxX = points.maxOf { it.x }.toInt().coerceIn(minX, width)
        val maxY = points.maxOf { it.y }.toInt().coerceIn(minY, height)
        return ScreenQrContract.QrBounds(minX, minY, maxX, maxY)
    }
}
