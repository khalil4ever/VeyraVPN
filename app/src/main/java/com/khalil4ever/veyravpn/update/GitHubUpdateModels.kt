package com.khalil4ever.veyravpn.update

import com.squareup.moshi.Json

data class GitHubReleaseDto(
    @Json(name = "tag_name") val tagName: String = "",
    @Json(name = "name") val name: String = "",
    @Json(name = "body") val body: String = "",
    @Json(name = "draft") val draft: Boolean = false,
    @Json(name = "prerelease") val prerelease: Boolean = false,
    @Json(name = "published_at") val publishedAt: String = "",
    @Json(name = "html_url") val htmlUrl: String = "",
    @Json(name = "assets") val assets: List<GitHubAssetDto> = emptyList()
)

data class GitHubAssetDto(
    @Json(name = "name") val name: String = "",
    @Json(name = "size") val size: Long = 0L,
    @Json(name = "content_type") val contentType: String = "",
    @Json(name = "browser_download_url") val browserDownloadUrl: String = ""
)

data class ReleaseVersionManifestDto(
    @Json(name = "versionCode") val versionCode: Int = 0,
    @Json(name = "versionName") val versionName: String = "",
    @Json(name = "apkAssetName") val apkAssetName: String = "",
    @Json(name = "sha256") val sha256: String = "",
    @Json(name = "mandatory") val mandatory: Boolean = false,
    @Json(name = "minSupportedVersionCode") val minSupportedVersionCode: Int = 0,
    @Json(name = "releaseNotes") val releaseNotes: String = ""
)

data class ResolvedGitHubUpdate(
    val tagName: String,
    val versionCode: Int,
    val versionName: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val publishedAt: String,
    val releasePageUrl: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val expectedSha256: String,
    val isMandatory: Boolean
)
