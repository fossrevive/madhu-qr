/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import rikka.shizuku.Shizuku

/**
 * 4-state Shizuku availability model, queried strictly on-demand when the user
 * explicitly requests Shizuku screencap mode or inspects Shizuku status in UI.
 */
enum class ShizukuAvailabilityState {
    INSTALLED_ALIVE_GRANTED,
    INSTALLED_ALIVE_UNGRANTED,
    INSTALLED_STOPPED,
    NOT_INSTALLED,
}

enum class ShizukuDispatchAction {
    RUN_SCREENCAP,
    REQUEST_PERMISSION,
    TOAST_STOPPED,
    TOAST_NOT_INSTALLED,
}

data class ShizukuStatusSnapshot(
    val state: ShizukuAvailabilityState,
    val activePackage: String? = null,
    val detectedPackages: List<String> = emptyList(),
    val selectedPackage: String? = null,
    val customPackage: String? = null,
)

data class ShizukuResolution(
    val state: ShizukuAvailabilityState,
    val action: ShizukuDispatchAction,
    val outcome: QrPipeOutcome? = null,
    val toastMessage: String? = null,
)

interface ShizukuEnvironment {
    fun isPackageInstalled(): Boolean
    fun isBinderAlive(): Boolean
    fun hasPermission(): Boolean
    fun requestPermission(requestCode: Int)
    fun runScreencap(): QrPipeOutcome
    fun showToast(message: String)
}

/**
 * On-demand 4-state Shizuku availability resolver for Shizuku screencap mode only.
 * Standard MediaProjection Quick Settings Tile, VoiceInteractionSession pipe, and
 * ACTION_SEND image flows must never query or prompt Shizuku.
 */
object ShizukuAvailabilityResolver {

    const val SHIZUKU_PACKAGE_NAME = "moe.shizuku.privileged.api"
    const val DEFAULT_PERMISSION_REQUEST_CODE = 401
    const val MSG_INSTALLED_STOPPED =
        "Shizuku is installed but not running. Start Shizuku to use Shizuku screen capture."
    const val MSG_NOT_INSTALLED =
        "Shizuku screen capture requires Shizuku, which is not installed."

    fun resolveState(
        isInstalled: Boolean,
        isBinderAlive: Boolean,
        isPermissionGranted: Boolean,
    ): ShizukuAvailabilityState = when {
        !isInstalled -> ShizukuAvailabilityState.NOT_INSTALLED
        !isBinderAlive -> ShizukuAvailabilityState.INSTALLED_STOPPED
        !isPermissionGranted -> ShizukuAvailabilityState.INSTALLED_ALIVE_UNGRANTED
        else -> ShizukuAvailabilityState.INSTALLED_ALIVE_GRANTED
    }

    fun queryCurrentState(context: Context): ShizukuAvailabilityState {
        val env = AndroidShizukuEnvironment(context)
        val installed = env.isPackageInstalled()
        val alive = if (installed) env.isBinderAlive() else false
        val granted = if (alive) env.hasPermission() else false
        return resolveState(installed, alive, granted)
    }

    fun isReadySilently(context: Context): Boolean =
        queryCurrentState(context) == ShizukuAvailabilityState.INSTALLED_ALIVE_GRANTED

    fun queryDetailedStatus(context: Context): ShizukuStatusSnapshot {
        val prefs = ShizukuPackageResolver.loadPreferences(context)
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val detected = ShizukuPackageResolver.detectInstalledPackages(
            packageManager = context.packageManager,
            extraCandidates = listOfNotNull(prefs.selectedPackage, prefs.customPackage),
        )
        val activePkg = ShizukuPackageResolver.resolveActivePackage(context, isBinderAlive = binderAlive)
        val state = queryCurrentState(context)
        return ShizukuStatusSnapshot(
            state = state,
            activePackage = activePkg,
            detectedPackages = detected,
            selectedPackage = prefs.selectedPackage,
            customPackage = prefs.customPackage,
        )
    }

    fun requestPermissionIfNeeded(
        context: Context,
        requestCode: Int = DEFAULT_PERMISSION_REQUEST_CODE,
    ): ShizukuAvailabilityState {
        val env = AndroidShizukuEnvironment(context)
        val state = queryCurrentState(context)
        when (state) {
            ShizukuAvailabilityState.INSTALLED_ALIVE_UNGRANTED -> env.requestPermission(requestCode)
            ShizukuAvailabilityState.INSTALLED_STOPPED -> env.showToast(MSG_INSTALLED_STOPPED)
            ShizukuAvailabilityState.NOT_INSTALLED -> env.showToast(MSG_NOT_INSTALLED)
            ShizukuAvailabilityState.INSTALLED_ALIVE_GRANTED -> Unit
        }
        return state
    }

    fun resolveAndDispatch(
        environment: ShizukuEnvironment,
        requestCode: Int = DEFAULT_PERMISSION_REQUEST_CODE,
    ): ShizukuResolution {
        val installed = environment.isPackageInstalled()
        val alive = if (installed) environment.isBinderAlive() else false
        val granted = if (alive) environment.hasPermission() else false
        val state = resolveState(installed, alive, granted)

        return when (state) {
            ShizukuAvailabilityState.INSTALLED_ALIVE_GRANTED -> {
                val outcome = environment.runScreencap()
                ShizukuResolution(
                    state = state,
                    action = ShizukuDispatchAction.RUN_SCREENCAP,
                    outcome = outcome,
                )
            }
            ShizukuAvailabilityState.INSTALLED_ALIVE_UNGRANTED -> {
                environment.requestPermission(requestCode)
                ShizukuResolution(
                    state = state,
                    action = ShizukuDispatchAction.REQUEST_PERMISSION,
                )
            }
            ShizukuAvailabilityState.INSTALLED_STOPPED -> {
                environment.showToast(MSG_INSTALLED_STOPPED)
                ShizukuResolution(
                    state = state,
                    action = ShizukuDispatchAction.TOAST_STOPPED,
                    toastMessage = MSG_INSTALLED_STOPPED,
                )
            }
            ShizukuAvailabilityState.NOT_INSTALLED -> {
                environment.showToast(MSG_NOT_INSTALLED)
                ShizukuResolution(
                    state = state,
                    action = ShizukuDispatchAction.TOAST_NOT_INSTALLED,
                    toastMessage = MSG_NOT_INSTALLED,
                )
            }
        }
    }

    fun handleShizukuScreencapRequest(
        context: Context,
        requestCode: Int = DEFAULT_PERMISSION_REQUEST_CODE,
        onScreencapOutcome: (QrPipeOutcome) -> Unit,
    ): ShizukuResolution {
        val resolution = resolveAndDispatch(AndroidShizukuEnvironment(context), requestCode)
        resolution.outcome?.let(onScreencapOutcome)
        return resolution
    }

    internal fun isShizukuPackageInstalled(packageManager: PackageManager): Boolean =
        ShizukuPackageResolver.detectInstalledPackages(packageManager).isNotEmpty()
}

private class AndroidShizukuEnvironment(
    private val context: Context,
) : ShizukuEnvironment {

    override fun isPackageInstalled(): Boolean {
        val prefs = ShizukuPackageResolver.loadPreferences(context)
        val detected = ShizukuPackageResolver.detectInstalledPackages(
            packageManager = context.packageManager,
            extraCandidates = listOfNotNull(prefs.selectedPackage, prefs.customPackage),
        )
        return detected.isNotEmpty() || isBinderAlive()
    }

    override fun isBinderAlive(): Boolean =
        runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    override fun hasPermission(): Boolean = runCatching {
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    override fun requestPermission(requestCode: Int) {
        runCatching { Shizuku.requestPermission(requestCode) }
    }

    override fun runScreencap(): QrPipeOutcome = ShizukuScreencapHook.tryCaptureAndDecode()

    override fun showToast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }
}
