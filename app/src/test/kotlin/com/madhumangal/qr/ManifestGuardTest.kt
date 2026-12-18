/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.service.quicksettings.TileService
import dev.madhu.contract.ScreenQrContract
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ManifestGuardTest {

    @Test
    fun `manifest declares zero forbidden invasive permissions`() {
        val context: Context = RuntimeEnvironment.getApplication()
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )
        val requested = pkgInfo.requestedPermissions?.toSet().orEmpty()

        val manifestFile = listOf(
            File("app/src/main/AndroidManifest.xml"),
            File("src/main/AndroidManifest.xml"),
        ).firstOrNull { it.isFile } ?: error("Could not locate AndroidManifest.xml")
        val manifestText = manifestFile.readText()

        val forbidden = listOf(
            "android.permission.CAMERA",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.INTERNET",
            "android.permission.QUERY_ALL_PACKAGES",
        )
        for (perm in forbidden) {
            assertFalse("Forbidden permission found in merged manifest: $perm", perm in requested)
            assertFalse("Forbidden permission found in source manifest: $perm", manifestText.contains(perm))
        }
        assertFalse(
            "BIND_ACCESSIBILITY_SERVICE must never be requested in uses-permission",
            "android.permission.BIND_ACCESSIBILITY_SERVICE" in requested,
        )
        assertTrue(
            "Expected FOREGROUND_SERVICE_MEDIA_PROJECTION in merged manifest",
            "android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION" in requested,
        )
    }

    @Test
    fun `accessibility screenshot service enforces canTakeScreenshot true and zero window reading`() {
        val a11yXml = listOf(
            File("app/src/main/res/xml/qr_screenshot_accessibility_service.xml"),
            File("src/main/res/xml/qr_screenshot_accessibility_service.xml"),
        ).firstOrNull { it.isFile } ?: error("Could not locate qr_screenshot_accessibility_service.xml")
        val xmlText = a11yXml.readText()
        assertTrue(xmlText.contains("android:canTakeScreenshot=\"true\""))
        assertTrue(xmlText.contains("android:canRetrieveWindowContent=\"false\""))
        assertFalse(xmlText.contains("canRetrieveWindowContent=\"true\""))
        assertFalse(xmlText.contains("flagRetrieveInteractiveWindows"))
        assertFalse(xmlText.contains("flagReportViewIds"))
    }

    @Test
    fun `QrProjectionService registers MediaProjection callback before createVirtualDisplay`() {
        val sourceFile = listOf(
            File("app/src/main/kotlin/com/madhumangal/qr/QrProjectionService.kt"),
            File("src/main/kotlin/com/madhumangal/qr/QrProjectionService.kt"),
        ).firstOrNull { it.isFile } ?: error("Could not locate QrProjectionService.kt")

        val text = sourceFile.readText()
        val registerIndex = text.indexOf("projection.registerCallback(")
        val createVdIndex = text.indexOf("projection.createVirtualDisplay(")
        assertTrue("projection.registerCallback must exist in QrProjectionService", registerIndex >= 0)
        assertTrue("projection.createVirtualDisplay must exist after registerCallback", createVdIndex > registerIndex)
        assertTrue("maximumWindowMetrics must be used for API 30+ capture geometry", text.contains("maximumWindowMetrics"))
    }

    @Test
    fun `QrScanActivity launches cleanly under Robolectric`() {
        val controller = Robolectric.buildActivity(QrScanActivity::class.java).setup()
        try {
            val activity = controller.get()
            assertFalse(activity.isFinishing)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `QrScanActivity resolves ACTION_SCAN_SCREEN_QR both with and without image MIME type`() {
        val ctx = RuntimeEnvironment.getApplication()
        val bareIntent = Intent(ScreenQrContract.ACTION_SCAN_SCREEN_QR).setPackage(ctx.packageName)
        assertTrue(
            "Bare ACTION_SCAN_SCREEN_QR must resolve to QrScanActivity",
            QrScreenCaptureIntents.canResolveActivity(ctx, bareIntent),
        )

        val typedPipeIntent = Intent(ScreenQrContract.ACTION_SCAN_SCREEN_QR).apply {
            setPackage(ctx.packageName)
            type = ScreenQrContract.MIME_TYPE_PNG
        }
        assertTrue(
            "ACTION_SCAN_SCREEN_QR with image/png MIME type must resolve to QrScanActivity",
            QrScreenCaptureIntents.canResolveActivity(ctx, typedPipeIntent),
        )

        val tilePrefsIntent = Intent(TileService.ACTION_QS_TILE_PREFERENCES).setPackage(ctx.packageName)
        assertTrue(
            "ACTION_QS_TILE_PREFERENCES must resolve to QrScanActivity",
            QrScreenCaptureIntents.canResolveActivity(ctx, tilePrefsIntent),
        )
    }
}
