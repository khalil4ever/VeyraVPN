package com.example.data.api

import com.squareup.moshi.Json

data class AppUpdateResponse(
    @Json(name = "_streamVaultAppUpdate")
    val streamVaultAppUpdate: Boolean = false,
    val slot: String = "",
    val enabled: Boolean = true,
    val appName: String = "",
    val packageName: String = "",
    val versionCode: Int = 0,
    val versionName: String = "",
    val latestVersionCode: Int = 0,
    val latestVersion: String = "",
    val minSupportedVersionCode: Int = 1,
    val forceUpdate: Boolean = false,
    val apkUrl: String = "",
    val downloadUrl: String = "",
    val fileSize: String = "",
    val releaseNotes: String = "",
    val changelog: String = "",
    val publishedAtEpochMs: Long = 0L,
    val updatedAt: String = ""
) {
    val effectiveVersionCode: Int
        get() = maxOf(versionCode, latestVersionCode)

    val effectiveVersionName: String
        get() = latestVersion.trim().ifBlank { versionName.trim() }

    val effectiveReleaseNotes: String
        get() = releaseNotes.trim().ifBlank { changelog.trim() }

    val effectiveDownloadUrl: String
        get() = downloadUrl.trim().ifBlank { apkUrl.trim() }

    val formattedFileSize: String
        get() {
            val raw = fileSize.trim()
            if (raw.isEmpty()) return ""
            return if (raw.any { it.isLetter() }) raw else "$raw MB"
        }

    fun isUpdateAvailableFor(currentVersionCode: Int, currentPackageName: String): Boolean {
        if (!enabled) return false
        if (packageName.isNotBlank() && packageName != currentPackageName) return false
        return effectiveVersionCode > currentVersionCode
    }

    fun isMandatoryFor(currentVersionCode: Int): Boolean {
        if (forceUpdate) return true
        return minSupportedVersionCode > 1 && currentVersionCode < minSupportedVersionCode
    }
}
