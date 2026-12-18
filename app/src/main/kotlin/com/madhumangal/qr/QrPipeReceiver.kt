/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.content.ContentResolver
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.Image
import android.net.Uri
import android.os.Build
import dev.madhu.contract.ScreenQrContract
import java.io.ByteArrayOutputStream
import java.io.InputStream

data class QrPipeOutcome(
    val results: List<ScreenQrContract.QrResult>,
    val errorCode: Int,
    val detail: String,
    val isFlagSecureSuspected: Boolean = false,
)

/**
 * Decodes images shared via ACTION_SEND or streamed over ContentProvider.openPipeHelper
 * (bypassing Android's 1 MB Binder cap) with zero storage permissions.
 */
object QrPipeReceiver {

    private const val MAX_STREAM_BYTES = 12 * 1024 * 1024
    private const val MAX_BITMAP_DIMENSION = 2560

    fun extractStreamUri(intent: Intent?): Uri? {
        if (intent == null) return null
        val pipeExtra = intent.getStringExtra(ScreenQrContract.EXTRA_PIPE_URI)
            ?.trim()
            ?.takeIf { it.startsWith("content://") }
        if (pipeExtra != null) {
            return Uri.parse(pipeExtra)
        }
        val streamExtra = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (streamExtra != null) return streamExtra

        val clipUri = intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        if (clipUri?.scheme == ContentResolver.SCHEME_CONTENT) return clipUri

        return intent.data?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
    }

    fun decodeFromContentUri(resolver: ContentResolver, uri: Uri): QrPipeOutcome {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            return QrPipeOutcome(
                results = emptyList(),
                errorCode = ScreenQrContract.ERROR_UNSUPPORTED_IMAGE,
                detail = "Only content:// URIs are accepted.",
            )
        }
        val bytes = runCatching {
            resolver.openInputStream(uri)?.use { readBoundedBytes(it) }
        }.getOrNull()

        if (bytes == null || bytes.isEmpty()) {
            return QrPipeOutcome(
                results = emptyList(),
                errorCode = ScreenQrContract.ERROR_PIPE_READ_FAILED,
                detail = "Unable to read PNG/image stream from ContentProvider pipe.",
            )
        }

        val bitmap = decodeBoundedBitmap(bytes)
            ?: return QrPipeOutcome(
                results = emptyList(),
                errorCode = ScreenQrContract.ERROR_UNSUPPORTED_IMAGE,
                detail = "Stream is not a decodable image.",
            )

        return try {
            decodeBitmapWithFlagSecureCheck(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    fun decodeBitmapWithFlagSecureCheck(bitmap: Bitmap): QrPipeOutcome {
        val readable = if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        } ?: return QrPipeOutcome(
            results = emptyList(),
            errorCode = ScreenQrContract.ERROR_UNSUPPORTED_IMAGE,
            detail = "Unable to access frame pixels.",
        )
        return try {
            val pixels = IntArray(readable.width * readable.height)
            readable.getPixels(pixels, 0, readable.width, 0, 0, readable.width, readable.height)
            if (QrDecoderEngine.isUniformBlankFrame(pixels)) {
                return QrPipeOutcome(
                    results = emptyList(),
                    errorCode = ScreenQrContract.ERROR_FLAG_SECURE,
                    detail = "Captured frame is blank; target window likely enforces FLAG_SECURE.",
                    isFlagSecureSuspected = true,
                )
            }
            val decoded = QrDecoderEngine.decodeArgbPixels(readable.width, readable.height, pixels)
            if (decoded.isEmpty()) {
                QrPipeOutcome(
                    results = emptyList(),
                    errorCode = ScreenQrContract.ERROR_NO_QR_FOUND,
                    detail = "No QR or barcode found in frame.",
                )
            } else {
                QrPipeOutcome(
                    results = decoded,
                    errorCode = ScreenQrContract.ERROR_NONE,
                    detail = "Decoded ${decoded.size} symbol(s).",
                )
            }
        } finally {
            if (readable !== bitmap) {
                readable.recycle()
            }
        }
    }

    internal fun readBoundedBytes(input: InputStream, maxBytes: Int = MAX_STREAM_BYTES): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun decodeBoundedBitmap(bytes: ByteArray): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null
        var sampleSize = 1
        while (
            boundsOpts.outWidth / sampleSize > MAX_BITMAP_DIMENSION ||
            boundsOpts.outHeight / sampleSize > MAX_BITMAP_DIMENSION
        ) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }

    internal fun imageToBitmap(image: Image, width: Int, height: Int): Bitmap? = try {
        val plane = image.planes[0]
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val rowPadding = if (pixelStride > 0) rowStride - pixelStride * width else 0
        val extraWidth = if (pixelStride > 0 && rowPadding > 0) rowPadding / pixelStride else 0
        if (extraWidth == 0) {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                copyPixelsFromBuffer(plane.buffer)
            }
        } else {
            val padded = Bitmap.createBitmap(width + extraWidth, height, Bitmap.Config.ARGB_8888)
            padded.copyPixelsFromBuffer(plane.buffer)
            val cropped = Bitmap.createBitmap(padded, 0, 0, width, height)
            padded.recycle()
            cropped
        }
    } catch (_: Throwable) {
        null
    } finally {
        image.close()
    }
}
