/*
 * Copyright 2026 Madhu Project Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.madhumangal.qr

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

data class ShizukuPackagePreferences(
    val selectedPackage: String?,
    val customPackage: String?,
)

/**
 * Resolves detected Shizuku-compatible packages and persisted custom/repackaged Shizuku package names
 * without requiring QUERY_ALL_PACKAGES.
 */
object ShizukuPackageResolver {

    const val DEFAULT_PACKAGE_NAME = "moe.shizuku.privileged.api"

    val KNOWN_COMPATIBLE_PACKAGES = listOf(
        "moe.shizuku.privileged.api",
        "rikka.sui",
        "moe.shizuku.privileged.api.debug",
        "com.github.kr328.shizuku",
        "io.github.vvb2060.shizuku",
    )

    private const val PREFS_NAME = "madhu_qr_shizuku_prefs"
    private const val KEY_SELECTED_PACKAGE = "selected_shizuku_package"
    private const val KEY_CUSTOM_PACKAGE = "custom_shizuku_package"
    private val PACKAGE_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

    fun normalizeValidPackageName(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > 128) return null
        return trimmed.takeIf { PACKAGE_REGEX.matches(it) }
    }

    fun isPackageInstalled(packageManager: PackageManager, packageName: String): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(
                packageName,
                PackageManager.PackageInfoFlags.of(0),
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }
        true
    }.getOrDefault(false)

    fun detectInstalledPackages(
        packageManager: PackageManager,
        extraCandidates: Collection<String> = emptyList(),
    ): List<String> = (KNOWN_COMPATIBLE_PACKAGES + extraCandidates)
        .mapNotNull { normalizeValidPackageName(it) }
        .distinct()
        .filter { isPackageInstalled(packageManager, it) }

    fun loadPreferences(context: Context): ShizukuPackagePreferences {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val selected = prefs.getString(KEY_SELECTED_PACKAGE, null)?.let(::normalizeValidPackageName)
        val custom = prefs.getString(KEY_CUSTOM_PACKAGE, null)?.let(::normalizeValidPackageName)
        return ShizukuPackagePreferences(selectedPackage = selected, customPackage = custom)
    }

    fun selectPackage(context: Context, packageName: String?) {
        val normalized = packageName?.let(::normalizeValidPackageName)
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().apply {
            if (normalized == null) remove(KEY_SELECTED_PACKAGE) else putString(KEY_SELECTED_PACKAGE, normalized)
        }.apply()
    }

    fun saveCustomPackage(context: Context, rawPackage: String): Result<String> {
        val normalized = normalizeValidPackageName(rawPackage)
            ?: return Result.failure(IllegalArgumentException("Enter a valid package name (e.g. com.example.shizuku)."))
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CUSTOM_PACKAGE, normalized)
            .putString(KEY_SELECTED_PACKAGE, normalized)
            .apply()
        return Result.success(normalized)
    }

    fun clearCustomPackage(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = loadPreferences(context)
        prefs.edit().apply {
            remove(KEY_CUSTOM_PACKAGE)
            if (current.selectedPackage == current.customPackage) {
                remove(KEY_SELECTED_PACKAGE)
            }
        }.apply()
    }

    fun resolveActivePackage(
        context: Context,
        isBinderAlive: Boolean,
        packageManager: PackageManager = context.packageManager,
    ): String? {
        val prefs = loadPreferences(context)
        val detected = detectInstalledPackages(
            packageManager = packageManager,
            extraCandidates = listOfNotNull(prefs.selectedPackage, prefs.customPackage),
        )
        val selected = prefs.selectedPackage
        if (selected != null) {
            if (selected in detected) return selected
            if (selected == prefs.customPackage && isBinderAlive) return selected
        }
        return detected.firstOrNull() ?: if (isBinderAlive) DEFAULT_PACKAGE_NAME else null
    }
}
