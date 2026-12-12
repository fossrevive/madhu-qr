/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import dev.madhu.contract.ScreenQrContract
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShizukuAvailabilityResolverTest {

    private class FakeShizukuEnvironment(
        private val installed: Boolean,
        private val alive: Boolean,
        private val granted: Boolean,
    ) : ShizukuEnvironment {
        var permissionRequested = false
        var screencapExecuted = false
        var lastToast: String? = null
        var binderChecked = false
        var permissionChecked = false

        override fun isPackageInstalled(): Boolean = installed

        override fun isBinderAlive(): Boolean {
            binderChecked = true
            return alive
        }

        override fun hasPermission(): Boolean {
            permissionChecked = true
            return granted
        }

        override fun requestPermission(requestCode: Int) {
            permissionRequested = true
        }

        override fun runScreencap(): QrPipeOutcome {
            screencapExecuted = true
            return QrPipeOutcome(
                results = emptyList(),
                errorCode = ScreenQrContract.ERROR_NO_QR_FOUND,
                detail = "Captured frame via Shizuku.",
            )
        }

        override fun showToast(message: String) {
            lastToast = message
        }
    }

    @Test
    fun `INSTALLED_ALIVE_GRANTED runs screencap silently without toast or permission prompt`() {
        val env = FakeShizukuEnvironment(installed = true, alive = true, granted = true)
        val resolution = ShizukuAvailabilityResolver.resolveAndDispatch(env)

        assertEquals(ShizukuAvailabilityState.INSTALLED_ALIVE_GRANTED, resolution.state)
        assertEquals(ShizukuDispatchAction.RUN_SCREENCAP, resolution.action)
        assertTrue(env.screencapExecuted)
        assertFalse(env.permissionRequested)
        assertNull(env.lastToast)
        assertEquals(ScreenQrContract.ERROR_NO_QR_FOUND, resolution.outcome?.errorCode)
    }

    @Test
    fun `INSTALLED_ALIVE_UNGRANTED requests Shizuku permission`() {
        val env = FakeShizukuEnvironment(installed = true, alive = true, granted = false)
        val resolution = ShizukuAvailabilityResolver.resolveAndDispatch(env, requestCode = 777)

        assertEquals(ShizukuAvailabilityState.INSTALLED_ALIVE_UNGRANTED, resolution.state)
        assertEquals(ShizukuDispatchAction.REQUEST_PERMISSION, resolution.action)
        assertTrue(env.permissionRequested)
        assertFalse(env.screencapExecuted)
        assertNull(env.lastToast)
    }

    @Test
    fun `INSTALLED_STOPPED shows stopped toast and never runs screencap or prompts`() {
        val env = FakeShizukuEnvironment(installed = true, alive = false, granted = false)
        val resolution = ShizukuAvailabilityResolver.resolveAndDispatch(env)

        assertEquals(ShizukuAvailabilityState.INSTALLED_STOPPED, resolution.state)
        assertEquals(ShizukuDispatchAction.TOAST_STOPPED, resolution.action)
        assertEquals(ShizukuAvailabilityResolver.MSG_INSTALLED_STOPPED, env.lastToast)
        assertFalse(env.screencapExecuted)
        assertFalse(env.permissionRequested)
        assertFalse(env.permissionChecked)
    }

    @Test
    fun `NOT_INSTALLED shows not installed toast and skips binder and permission checks`() {
        val env = FakeShizukuEnvironment(installed = false, alive = false, granted = false)
        val resolution = ShizukuAvailabilityResolver.resolveAndDispatch(env)

        assertEquals(ShizukuAvailabilityState.NOT_INSTALLED, resolution.state)
        assertEquals(ShizukuDispatchAction.TOAST_NOT_INSTALLED, resolution.action)
        assertEquals(ShizukuAvailabilityResolver.MSG_NOT_INSTALLED, env.lastToast)
        assertFalse(env.binderChecked)
        assertFalse(env.permissionChecked)
        assertFalse(env.screencapExecuted)
        assertFalse(env.permissionRequested)
    }

    @Test
    fun `standard capture modes never query or prompt Shizuku`() {
        val sourceRoot = listOf(
            File("app/src/main/kotlin/com/madhumangal/qr"),
            File("src/main/kotlin/com/madhumangal/qr"),
        ).firstOrNull { it.isDirectory }
            ?: error("Could not locate Kotlin source directory")

        val standardModeFiles = listOf(
            "QrTileService.kt",
            "QrMediaProjectionActivity.kt",
            "QrProjectionService.kt",
            "QrPipeReceiver.kt",
        )
        for (fileName in standardModeFiles) {
            val content = File(sourceRoot, fileName).readText()
            assertFalse(
                "$fileName must never reference Shizuku",
                content.contains("Shizuku", ignoreCase = true),
            )
        }
    }
}
