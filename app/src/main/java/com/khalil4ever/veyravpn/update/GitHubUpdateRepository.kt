package com.khalil4ever.veyravpn.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import com.squareup.moshi.Types
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

sealed interface GitHubUpdateCheckResult {
    data class UpdateAvailable(val update: ResolvedGitHubUpdate) : GitHubUpdateCheckResult
    data class UpToDate(
        val currentVersionCode: Int,
        val currentVersionName: String,
        val latestVersionName: String
    ) : GitHubUpdateCheckResult

    data class Error(val code: String, val message: String) : GitHubUpdateCheckResult
}

sealed interface VerifiedApkDownloadResult {
    data class VerifiedSuccess(
        val file: File,
        val totalBytes: Long,
        val sha256Hex: String,
        val signerSha256Hex: String
    ) : VerifiedApkDownloadResult

    data object Cancelled : VerifiedApkDownloadResult
    data class Failure(val code: String, val message: String) : VerifiedApkDownloadResult
}

/**
 * GitHub Releases-based application updater for Godki 5.0 VPN.
 *
 * Completely independent from the VPN server configuration feed.
 * Enforces HTTPS-only downloads, SHA-256 integrity verification, and Android APK signing
 * certificate identity matching against the installed application before invoking the
 * system PackageInstaller UI.
 */
class GitHubUpdateRepository(
    private val owner: String = BuildConfig.GITHUB_RELEASES_OWNER,
    private val repo: String = BuildConfig.GITHUB_RELEASES_REPO,
    private val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    private val currentVersionName: String = BuildConfig.VERSION_NAME,
    private val httpClient: OkHttpClient = createDefaultClient()
) {
    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val releaseAdapter = moshi.adapter(GitHubReleaseDto::class.java)
    private val releaseListAdapter = moshi.adapter<List<GitHubReleaseDto>>(
        Types.newParameterizedType(List::class.java, GitHubReleaseDto::class.java)
    )
    private val manifestAdapter = moshi.adapter(ReleaseVersionManifestDto::class.java)

    suspend fun checkForUpdate(
        onProgress: suspend (Float, String) -> Unit = { _, _ -> }
    ): GitHubUpdateCheckResult = withContext(Dispatchers.IO) {
        val latestApiUrl = "https://api.github.com/repos/$owner/$repo/releases/latest"
        try {
            onProgress(0.25f, "Checking GitHub Releases…")
            val req = Request.Builder()
                .url(latestApiUrl)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "VeyraVPN/$currentVersionName")
                .build()

            var release: GitHubReleaseDto? = httpClient.newCall(req).execute().use { resp ->
                when (resp.code) {
                    404 -> null
                    403, 429 -> return@withContext GitHubUpdateCheckResult.Error(
                        code = "RATE_LIMITED",
                        message = "GitHub update service rate limit reached. Try again later."
                    )
                    in 500..599 -> return@withContext GitHubUpdateCheckResult.Error(
                        code = "GITHUB_UNAVAILABLE",
                        message = "GitHub Releases is temporarily unavailable (HTTP ${resp.code})."
                    )
                    else -> {
                        if (!resp.isSuccessful) {
                            return@withContext GitHubUpdateCheckResult.Error(
                                code = "HTTP_${resp.code}",
                                message = "Unable to check GitHub Releases (HTTP ${resp.code})."
                            )
                        }
                        val bodyStr = resp.body?.string().orEmpty()
                        releaseAdapter.fromJson(bodyStr)
                    }
                }
            }

            // If /releases/latest returned 404 or a release with no APK asset attached, scan recent releases
            // to locate the newest published release that actually carries a downloadable APK.
            val latestHasApk = release?.assets?.any { it.name.endsWith(".apk", ignoreCase = true) } == true
            if (release == null || release.draft || release.prerelease || !latestHasApk) {
                onProgress(0.45f, "Scanning published releases…")
                val fallback = fetchNewestReleaseWithApk()
                if (fallback != null) {
                    release = fallback
                }
            }

            val resolvedRelease = release
                ?: return@withContext GitHubUpdateCheckResult.UpToDate(
                    currentVersionCode = currentVersionCode,
                    currentVersionName = currentVersionName,
                    latestVersionName = currentVersionName
                )

            if (resolvedRelease.draft || resolvedRelease.prerelease) {
                return@withContext GitHubUpdateCheckResult.UpToDate(
                    currentVersionCode = currentVersionCode,
                    currentVersionName = currentVersionName,
                    latestVersionName = currentVersionName
                )
            }

            onProgress(0.6f, "Validating release manifest…")
            val manifestAsset = resolvedRelease.assets.firstOrNull {
                it.name.equals("version.json", ignoreCase = true)
            }
            val manifest = manifestAsset?.let { fetchJsonManifest(it.browserDownloadUrl) }

            val remoteVersionCode = manifest?.versionCode?.takeIf { it > 0 }
                ?: parseVersionCodeFromMetadata(resolvedRelease.tagName, resolvedRelease.body)

            if (remoteVersionCode <= 0) {
                return@withContext GitHubUpdateCheckResult.Error(
                    code = "INVALID_METADATA",
                    message = "Latest GitHub release is missing a valid versionCode."
                )
            }

            val remoteVersionName = manifest?.versionName?.takeIf { it.isNotBlank() }
                ?: resolvedRelease.tagName.removePrefix("v").substringBefore("+").ifBlank { resolvedRelease.name }

            if (remoteVersionCode <= currentVersionCode) {
                onProgress(1f, "Godki 5.0 VPN v$currentVersionName is up to date")
                return@withContext GitHubUpdateCheckResult.UpToDate(
                    currentVersionCode = currentVersionCode,
                    currentVersionName = currentVersionName,
                    latestVersionName = remoteVersionName
                )
            }

            val apkAsset = manifest?.apkAssetName?.takeIf { it.isNotBlank() }?.let { desired ->
                resolvedRelease.assets.firstOrNull { it.name == desired }
            } ?: resolvedRelease.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }

            if (apkAsset == null || !apkAsset.browserDownloadUrl.startsWith("https://")) {
                return@withContext GitHubUpdateCheckResult.Error(
                    code = "MISSING_APK",
                    message = "Release v$remoteVersionName does not contain a valid HTTPS APK asset."
                )
            }

            onProgress(0.85f, "Fetching SHA-256 release checksum…")
            val sha256Asset = resolvedRelease.assets.firstOrNull {
                it.name.endsWith(".sha256", ignoreCase = true) ||
                    it.name.equals("SHA256SUMS.txt", ignoreCase = true)
            }
            val expectedSha256 = manifest?.sha256?.trim()?.lowercase(Locale.ROOT)?.takeIf(::isValidSha256)
                ?: sha256Asset?.let { fetchSha256FromAsset(it.browserDownloadUrl, apkAsset.name) }
                ?: parseSha256FromReleaseBody(resolvedRelease.body)

            if (expectedSha256 == null) {
                return@withContext GitHubUpdateCheckResult.Error(
                    code = "MISSING_CHECKSUM",
                    message = "Release v$remoteVersionName is missing a verified SHA-256 checksum."
                )
            }

            val isMandatory = (manifest?.mandatory == true) ||
                ((manifest?.minSupportedVersionCode ?: 0) > currentVersionCode)

            val notes = manifest?.releaseNotes?.takeIf { it.isNotBlank() } ?: resolvedRelease.body.trim()

            onProgress(1f, "Update v$remoteVersionName ready")
            GitHubUpdateCheckResult.UpdateAvailable(
                ResolvedGitHubUpdate(
                    tagName = resolvedRelease.tagName,
                    versionCode = remoteVersionCode,
                    versionName = remoteVersionName,
                    releaseTitle = resolvedRelease.name.ifBlank { "Godki 5.0 VPN v$remoteVersionName" },
                    releaseNotes = notes,
                    publishedAt = resolvedRelease.publishedAt,
                    releasePageUrl = resolvedRelease.htmlUrl,
                    apkDownloadUrl = apkAsset.browserDownloadUrl,
                    apkFileName = apkAsset.name,
                    apkSizeBytes = apkAsset.size,
                    expectedSha256 = expectedSha256,
                    isMandatory = isMandatory
                )
            )
        } catch (_: IOException) {
            GitHubUpdateCheckResult.Error(
                code = "NO_NETWORK",
                message = "Unable to reach GitHub Releases. Check your internet connection."
            )
        } catch (e: Exception) {
            GitHubUpdateCheckResult.Error(
                code = "CHECK_FAILED",
                message = "Update check failed: ${e.message ?: "Unexpected error"}"
            )
        }
    }

    private fun fetchNewestReleaseWithApk(): GitHubReleaseDto? {
        val url = "https://api.github.com/repos/$owner/$repo/releases?per_page=10"
        val req = Request.Builder()
            .url(url)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "VeyraVPN/$currentVersionName")
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val raw = resp.body?.string().orEmpty()
                val list = releaseListAdapter.fromJson(raw).orEmpty()
                list.filter { !it.draft && !it.prerelease }
                    .filter { rel -> rel.assets.any { it.name.endsWith(".apk", ignoreCase = true) && it.browserDownloadUrl.startsWith("https://") } }
                    .maxByOrNull { rel -> parseVersionCodeFromMetadata(rel.tagName, rel.body) }
            }
        }.getOrNull()
    }

    suspend fun downloadAndVerifyApk(
        context: Context,
        update: ResolvedGitHubUpdate,
        destinationFile: File,
        onCallCreated: (Call) -> Unit = {},
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long, stage: String) -> Unit = { _, _, _ -> }
    ): VerifiedApkDownloadResult = withContext(Dispatchers.IO) {
        if (!update.apkDownloadUrl.startsWith("https://")) {
            return@withContext VerifiedApkDownloadResult.Failure(
                code = "INSECURE_URL",
                message = "Refused non-HTTPS update URL."
            )
        }

        val parent = destinationFile.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val partFile = File(parent ?: destinationFile.absoluteFile.parentFile, "${destinationFile.name}.part")
        runCatching { partFile.delete() }

        val request = Request.Builder()
            .url(update.apkDownloadUrl)
            .header("User-Agent", "VeyraVPN/$currentVersionName")
            .header("Accept", "application/octet-stream")
            .build()

        val call = httpClient.newCall(request)
        onCallCreated(call)

        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext VerifiedApkDownloadResult.Failure(
                        code = "HTTP_${response.code}",
                        message = "APK download failed (HTTP ${response.code})."
                    )
                }
                val body = response.body
                    ?: return@withContext VerifiedApkDownloadResult.Failure(
                        code = "EMPTY_BODY",
                        message = "Download server returned an empty APK."
                    )

                val totalBytes = body.contentLength().takeIf { it > 0L } ?: update.apkSizeBytes
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                var lastEmit = 0L
                val buffer = ByteArray(16 * 1024)

                onProgress(0L, totalBytes, "Downloading APK…")
                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        while (true) {
                            if (!coroutineContext.isActive || call.isCanceled()) {
                                throw CancellationException("Download cancelled")
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            if (read == 0) continue

                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 80L || (totalBytes > 0L && downloaded >= totalBytes)) {
                                lastEmit = now
                                onProgress(downloaded, totalBytes, "Downloading APK…")
                            }
                        }
                        output.flush()
                    }
                }

                if (downloaded <= 0L) {
                    runCatching { partFile.delete() }
                    return@withContext VerifiedApkDownloadResult.Failure(
                        code = "EMPTY_FILE",
                        message = "Downloaded APK file is empty."
                    )
                }

                // 1. Verify SHA-256 checksum
                onProgress(downloaded, totalBytes, "Verifying SHA-256 checksum…")
                val actualSha256 = digest.digest().toHexLower()
                if (!actualSha256.equals(update.expectedSha256, ignoreCase = true)) {
                    runCatching { partFile.delete() }
                    return@withContext VerifiedApkDownloadResult.Failure(
                        code = "CHECKSUM_MISMATCH",
                        message = "APK integrity check failed (SHA-256 mismatch). Update aborted for your safety."
                    )
                }

                // 2. Verify APK package identity & signing certificate against installed app
                onProgress(downloaded, totalBytes, "Verifying APK signing certificate…")
                val certCheck = verifyApkSignatureMatchesInstalledApp(context, partFile)
                if (certCheck is SignatureVerificationResult.Mismatch) {
                    runCatching { partFile.delete() }
                    return@withContext VerifiedApkDownloadResult.Failure(
                        code = "SIGNATURE_MISMATCH",
                        message = certCheck.reason
                    )
                }

                val matchedSigner = (certCheck as SignatureVerificationResult.Matched).signerSha256

                if (destinationFile.exists()) runCatching { destinationFile.delete() }
                if (!partFile.renameTo(destinationFile)) {
                    partFile.copyTo(destinationFile, overwrite = true)
                    runCatching { partFile.delete() }
                }

                onProgress(downloaded, downloaded, "Verified & ready to install")
                VerifiedApkDownloadResult.VerifiedSuccess(
                    file = destinationFile,
                    totalBytes = downloaded,
                    sha256Hex = actualSha256,
                    signerSha256Hex = matchedSigner
                )
            }
        } catch (_: CancellationException) {
            runCatching { partFile.delete() }
            VerifiedApkDownloadResult.Cancelled
        } catch (e: IOException) {
            runCatching { partFile.delete() }
            if (call.isCanceled() || !coroutineContext.isActive) {
                VerifiedApkDownloadResult.Cancelled
            } else {
                VerifiedApkDownloadResult.Failure(
                    code = "DOWNLOAD_ERROR",
                    message = "Download interrupted. Check your connection and retry."
                )
            }
        } catch (e: Exception) {
            runCatching { partFile.delete() }
            VerifiedApkDownloadResult.Failure(
                code = "VERIFY_ERROR",
                message = "Verification error: ${e.message ?: "Unexpected failure"}"
            )
        }
    }

    private fun fetchJsonManifest(url: String): ReleaseVersionManifestDto? {
        if (!url.startsWith("https://")) return null
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "VeyraVPN/$currentVersionName")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                manifestAdapter.fromJson(resp.body?.string().orEmpty())
            }
        }.getOrNull()
    }

    private fun fetchSha256FromAsset(url: String, apkFileName: String): String? {
        if (!url.startsWith("https://")) return null
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "VeyraVPN/$currentVersionName")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val text = resp.body?.string().orEmpty()
                parseSha256FromChecksumFile(text, apkFileName)
            }
        }.getOrNull()
    }

    sealed interface SignatureVerificationResult {
        data class Matched(val signerSha256: String) : SignatureVerificationResult
        data class Mismatch(val reason: String) : SignatureVerificationResult
    }

    companion object {
        fun createDefaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15L, TimeUnit.SECONDS)
            .readTimeout(30L, TimeUnit.SECONDS)
            .writeTimeout(15L, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        internal fun isValidSha256(candidate: String): Boolean =
            candidate.length == 64 && candidate.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

        internal fun parseVersionCodeFromMetadata(tagName: String, body: String): Int {
            // Convention 1: tag like v1.2.0+3
            Regex("\\+(\\d+)$").find(tagName.trim())?.groupValues?.get(1)?.toIntOrNull()?.let {
                if (it > 0) return it
            }
            // Convention 2: body contains "versionCode: 3" or "versionCode=3"
            Regex("versionCode\\s*[:=]\\s*(\\d+)", RegexOption.IGNORE_CASE)
                .find(body)?.groupValues?.get(1)?.toIntOrNull()?.let {
                    if (it > 0) return it
                }
            return 0
        }

        internal fun parseSha256FromChecksumFile(content: String, apkFileName: String): String? {
            val lines = content.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            val matchingLine = lines.firstOrNull { it.contains(apkFileName, ignoreCase = true) }
                ?: lines.firstOrNull()
                ?: return null
            val token = matchingLine.split(Regex("\\s+")).firstOrNull()?.lowercase(Locale.ROOT) ?: return null
            return token.takeIf(::isValidSha256)
        }

        internal fun parseSha256FromReleaseBody(body: String): String? {
            val match = Regex("sha-?256\\s*[:=]?\\s*`?([0-9a-fA-F]{64})`?", RegexOption.IGNORE_CASE)
                .find(body)
            return match?.groupValues?.get(1)?.lowercase(Locale.ROOT)?.takeIf(::isValidSha256)
        }

        fun computeFileSha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { fis ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val r = fis.read(buf)
                    if (r == -1) break
                    md.update(buf, 0, r)
                }
            }
            return md.digest().toHexLower()
        }

        @Suppress("DEPRECATION")
        fun verifyApkSignatureMatchesInstalledApp(
            context: Context,
            apkFile: File
        ): SignatureVerificationResult {
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }

            val installedInfo: PackageInfo = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
                } else {
                    pm.getPackageInfo(context.packageName, flags)
                }
            }.getOrNull() ?: return SignatureVerificationResult.Mismatch(
                "Unable to inspect installed application signing certificate."
            )

            val archiveInfo: PackageInfo = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
                } else {
                    pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
                }
            }.getOrNull() ?: return SignatureVerificationResult.Mismatch(
                "Downloaded file is not a valid Android APK archive."
            )

            if (archiveInfo.packageName != context.packageName) {
                return SignatureVerificationResult.Mismatch(
                    "APK package ID (${archiveInfo.packageName}) does not match Godki 5.0 VPN (${context.packageName})."
                )
            }

            val installedCerts = extractCertSha256Set(installedInfo)
            val archiveCerts = extractCertSha256Set(archiveInfo)

            if (installedCerts.isEmpty() || archiveCerts.isEmpty()) {
                return SignatureVerificationResult.Mismatch(
                    "APK signing certificate metadata is missing."
                )
            }

            val overlap = installedCerts.intersect(archiveCerts)
            return if (overlap.isNotEmpty()) {
                SignatureVerificationResult.Matched(overlap.first())
            } else {
                SignatureVerificationResult.Mismatch(
                    "APK signing certificate does NOT match the installed Godki 5.0 VPN release key. Installation blocked."
                )
            }
        }

        @Suppress("DEPRECATION")
        private fun extractCertSha256Set(pkgInfo: PackageInfo): Set<String> {
            val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val signingInfo = pkgInfo.signingInfo ?: return emptySet()
                if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo.signingCertificateHistory
                }
            } else {
                pkgInfo.signatures
            } ?: return emptySet()

            val md = MessageDigest.getInstance("SHA-256")
            return sigs.map { sig -> md.digest(sig.toByteArray()).toHexLower() }.toSet()
        }

        fun launchApkInstaller(context: Context, apkFile: File): Result<Unit> = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(permIntent)
                throw IllegalStateException(
                    "Allow 'Install unknown apps' for Godki 5.0 VPN in Android Settings, then tap Install Update again."
                )
            }

            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
        }

        fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 B"
            if (bytes < 1024L) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
            return String.format(Locale.US, "%.1f MB", kb / 1024.0)
        }

        private fun ByteArray.toHexLower(): String =
            joinToString("") { "%02x".format(it) }
    }
}
