package com.example.data.api

import com.squareup.moshi.Json
import java.util.Locale

private fun isPlaceholderHost(host: String): Boolean {
    val h = host.trim().lowercase(Locale.ROOT)
    return h.isBlank() ||
        h == "example.com" ||
        h.endsWith(".example.com") ||
        h == "example.org" ||
        h.endsWith(".example.org") ||
        h == "example.net" ||
        h.endsWith(".example.net")
}

data class VpnFeedResponse(
    @Json(name = "_streamVaultVpnFeed")
    val streamVaultVpnFeed: Boolean = false,
    val versionCode: Int = 1,
    val versionName: String = "",
    val latestVersion: String = "",
    val releaseChannel: String = "stable",
    val minSupportedAppVersion: Int = 1,
    val releaseNotes: String = "",
    val notice: String = "",
    val message: String = "",
    val announcement: String = "",
    val publishedAtEpochMs: Long = 0L,
    val updatedAt: String = "",
    val totalServers: Int = 0,
    val activeServers: Int = 0,
    val servers: List<VpnServerDto> = emptyList(),
    val activeConfigs: List<VpnServerDto> = emptyList()
) {
    val effectiveNotice: String
        get() = listOf(notice, message, announcement, releaseNotes)
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
}

data class VpnServerDto(
    val id: String,
    val profileName: String = "",
    val enabled: Boolean = true,
    val regionCode: String = "",
    val regionName: String = "",
    val regionFlag: String = "",
    val protocol: String = "",
    val protocolLabel: String = "",
    val category: String = "",
    val serverHost: String = "",
    val serverPort: Int = 80,
    val uuidOrUsername: String = "",
    val passwordOrSecret: String = "",
    val alterId: Int = 0,
    val vlessFlow: String = "",
    val transport: String = "",
    val tlsMode: String = "none",
    val sniHost: String = "",
    val wsPath: String = "",
    val wsHostHeader: String = "",
    val grpcServiceName: String = "",
    val alpn: String = "",
    val fingerprint: String = "",
    val allowInsecureTls: Boolean = false,
    val httpProxyHost: String = "",
    val httpProxyPort: Int = 0,
    val httpMethod: String = "GET",
    val payloadMode: String = "",
    val customPayloadTemplate: String = "",
    val useSslSniTunnel: Boolean = false,
    val localStunnelPort: Int = 11940,
    val openvpnCipher: String = "",
    val openvpnCustomDirectives: String = "",
    val notes: String = "",
    val updatedAt: String = "",
    val generated: GeneratedConfigDto? = null
) {
    private fun cleanHttpProxyHost(): String =
        httpProxyHost.trim().takeUnless(::isPlaceholderHost).orEmpty()

    val effectiveEndpointHost: String
        get() = cleanHttpProxyHost().ifBlank { serverHost.trim() }

    val effectiveEndpointPort: Int
        get() = if (cleanHttpProxyHost().isNotBlank() && httpProxyPort > 0) {
            httpProxyPort
        } else {
            serverPort
        }

    val effectiveSniHost: String
        get() {
            val cleanSni = sniHost.trim().takeUnless(::isPlaceholderHost).orEmpty()
            if (cleanSni.isNotBlank()) return cleanSni

            val cleanWsHost = wsHostHeader.trim().takeUnless(::isPlaceholderHost).orEmpty()
            if (cleanWsHost.isNotBlank()) return cleanWsHost

            val cleanServerHost = serverHost.trim().takeUnless(::isPlaceholderHost).orEmpty()
            return cleanServerHost.ifBlank { effectiveEndpointHost }
        }

    val isTlsEnabled: Boolean
        get() = tlsMode.equals("tls", ignoreCase = true) || useSslSniTunnel
}

data class GeneratedConfigDto(
    val primaryTitle: String = "",
    val primaryContent: String = "",
    val secondaryTitle: String = "",
    val secondaryContent: String = "",
    val payloadAndSniContent: String = "",
    val httpPayload: String = "",
    val stunnelSslSni: String = ""
)
