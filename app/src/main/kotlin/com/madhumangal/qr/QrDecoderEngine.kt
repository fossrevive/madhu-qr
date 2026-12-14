/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.graphics.Bitmap
import com.google.zxing.Binarizer
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.Result
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.GenericMultipleBarcodeReader
import dev.madhu.contract.ScreenQrContract
import java.util.EnumMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * Offline ZXing 3.5.3 multi-QR and barcode decoder operating strictly on in-memory
 * ARGB pixel buffers or Android Bitmaps with zero network or storage permissions.
 *
 * Uses multi-pass binarization (HybridBinarizer, GlobalHistogramBinarizer, explicit
 * inverted luminance for dark-mode QRs, and safe downscale/center-crop retries).
 */
object QrDecoderEngine {

    private const val LARGE_FRAME_THRESHOLD = 1000
    private const val CENTER_CROP_THRESHOLD = 600
    private const val CENTER_CROP_FRACTION = 0.65f

    private val decodeHints: Map<DecodeHintType, Any> by lazy {
        EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
            put(DecodeHintType.TRY_HARDER, true)
            put(DecodeHintType.ALSO_INVERTED, true)
        }
    }

    fun decodeBitmap(bitmap: Bitmap): List<ScreenQrContract.QrResult> {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return emptyList()
        val readable = if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return emptyList()
        } else {
            bitmap
        }
        return try {
            val pixels = IntArray(width * height)
            readable.getPixels(pixels, 0, width, 0, 0, width, height)
            decodeArgbPixels(width, height, pixels)
        } finally {
            if (readable !== bitmap) {
                readable.recycle()
            }
        }
    }

    fun decodeArgbPixels(
        width: Int,
        height: Int,
        argbPixels: IntArray,
    ): List<ScreenQrContract.QrResult> {
        if (width <= 0 || height <= 0 || argbPixels.size < width * height) {
            return emptyList()
        }

        val seen = LinkedHashSet<String>()
        val mapped = mutableListOf<ScreenQrContract.QrResult>()
        val source = RGBLuminanceSource(width, height, argbPixels)

        // Pass 1: HybridBinarizer (standard lighting & multi-QR)
        collectPass(HybridBinarizer(source), width, height, 1f, 0, 0, seen, mapped)

        // Pass 2: GlobalHistogramBinarizer (uneven lighting / low contrast)
        collectPass(GlobalHistogramBinarizer(source), width, height, 1f, 0, 0, seen, mapped)

        // Pass 3: Explicit inverted luminance for dark-mode UPI/WhatsApp QRs
        val inverted = source.invert()
        collectPass(HybridBinarizer(inverted), width, height, 1f, 0, 0, seen, mapped)
        if (mapped.isEmpty()) {
            collectPass(GlobalHistogramBinarizer(inverted), width, height, 1f, 0, 0, seen, mapped)
        }

        // Pass 4a: Safe 2x downscale retry on high-DPI / large frames
        if (mapped.isEmpty() && (width >= LARGE_FRAME_THRESHOLD || height >= LARGE_FRAME_THRESHOLD)) {
            val downW = width / 2
            val downH = height / 2
            if (downW > 0 && downH > 0) {
                val downPixels = downscale2x(argbPixels, width, height, downW, downH)
                val downSource = RGBLuminanceSource(downW, downH, downPixels)
                collectPass(HybridBinarizer(downSource), width, height, 2f, 0, 0, seen, mapped)
                if (mapped.isEmpty()) {
                    collectPass(HybridBinarizer(downSource.invert()), width, height, 2f, 0, 0, seen, mapped)
                }
            }
        }

        // Pass 4b: Center-crop retry on large frames surrounded by app chrome
        if (mapped.isEmpty() && width >= CENTER_CROP_THRESHOLD && height >= CENTER_CROP_THRESHOLD) {
            val cropW = (width * CENTER_CROP_FRACTION).toInt().coerceAtLeast(1)
            val cropH = (height * CENTER_CROP_FRACTION).toInt().coerceAtLeast(1)
            val offsetX = (width - cropW) / 2
            val offsetY = (height - cropH) / 2
            val cropPixels = cropRegion(argbPixels, width, offsetX, offsetY, cropW, cropH)
            val cropSource = RGBLuminanceSource(cropW, cropH, cropPixels)
            collectPass(HybridBinarizer(cropSource), width, height, 1f, offsetX, offsetY, seen, mapped)
            if (mapped.isEmpty()) {
                collectPass(GlobalHistogramBinarizer(cropSource), width, height, 1f, offsetX, offsetY, seen, mapped)
            }
            if (mapped.isEmpty()) {
                collectPass(HybridBinarizer(cropSource.invert()), width, height, 1f, offsetX, offsetY, seen, mapped)
            }
        }

        return mapped
    }

    private fun collectPass(
        binarizer: Binarizer,
        frameWidth: Int,
        frameHeight: Int,
        scale: Float,
        offsetX: Int,
        offsetY: Int,
        seen: MutableSet<String>,
        out: MutableList<ScreenQrContract.QrResult>,
    ) {
        val binary = BinaryBitmap(binarizer)
        val multi = runCatching {
            GenericMultipleBarcodeReader(MultiFormatReader()).decodeMultiple(binary, decodeHints).toList()
        }.getOrNull().orEmpty()

        val rawResults: List<Result> = multi.ifEmpty {
            runCatching { listOf(MultiFormatReader().decode(binary, decodeHints)) }
                .getOrNull()
                .orEmpty()
        }

        for (result in rawResults) {
            val payload = result.text?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val format = result.barcodeFormat?.name ?: "QR_CODE"
            val dedupeKey = "$format::$payload"
            if (!seen.add(dedupeKey)) continue
            out.add(
                ScreenQrContract.QrResult(
                    payload = payload,
                    format = format,
                    bounds = computeBounds(result, frameWidth, frameHeight, scale, offsetX, offsetY),
                    errorCode = ScreenQrContract.ERROR_NONE,
                )
            )
        }
    }

    private fun downscale2x(
        src: IntArray,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
    ): IntArray {
        val dst = IntArray(dstW * dstH)
        for (y in 0 until dstH) {
            val srcY = (y * 2).coerceAtMost(srcH - 1)
            val rowOffset = srcY * srcW
            val dstRowOffset = y * dstW
            for (x in 0 until dstW) {
                val srcX = (x * 2).coerceAtMost(srcW - 1)
                dst[dstRowOffset + x] = src[rowOffset + srcX]
            }
        }
        return dst
    }

    private fun cropRegion(
        src: IntArray,
        srcW: Int,
        offsetX: Int,
        offsetY: Int,
        cropW: Int,
        cropH: Int,
    ): IntArray {
        val dst = IntArray(cropW * cropH)
        for (y in 0 until cropH) {
            System.arraycopy(src, (offsetY + y) * srcW + offsetX, dst, y * cropW, cropW)
        }
        return dst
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

    fun parseResultsJson(rawJson: String): List<ScreenQrContract.QrResult> {
        val parsedArray = runCatching { JSONArray(rawJson) }.getOrNull()
        if (parsedArray != null && parsedArray.length() > 0) {
            val list = mutableListOf<ScreenQrContract.QrResult>()
            for (i in 0 until parsedArray.length()) {
                val obj = parsedArray.optJSONObject(i) ?: continue
                val payload = obj.optString("payload").takeIf { it.isNotBlank() } ?: continue
                val format = obj.optString("format").ifBlank { "QR_CODE" }
                list.add(ScreenQrContract.QrResult(payload = payload, format = format))
            }
            if (list.isNotEmpty()) return list
        }
        return listOf(ScreenQrContract.QrResult(payload = rawJson, format = "QR_CODE"))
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

    private fun computeBounds(
        result: Result,
        width: Int,
        height: Int,
        scale: Float,
        offsetX: Int,
        offsetY: Int,
    ): ScreenQrContract.QrBounds {
        val points = result.resultPoints?.filterNotNull().orEmpty()
        if (points.isEmpty()) {
            return ScreenQrContract.QrBounds(0, 0, width, height)
        }
        val minX = (offsetX + points.minOf { it.x } * scale).toInt().coerceIn(0, width)
        val minY = (offsetY + points.minOf { it.y } * scale).toInt().coerceIn(0, height)
        val maxX = (offsetX + points.maxOf { it.x } * scale).toInt().coerceIn(minX, width)
        val maxY = (offsetY + points.maxOf { it.y } * scale).toInt().coerceIn(minY, height)
        return ScreenQrContract.QrBounds(minX, minY, maxX, maxY)
    }
}
