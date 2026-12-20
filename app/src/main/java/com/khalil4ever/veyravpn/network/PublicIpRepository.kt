package com.khalil4ever.veyravpn.network

import com.example.BuildConfig
import com.example.data.api.VpnServerDto
import com.example.vpn.SshWsTunnelManager
import com.example.vpn.UpstreamTunnelStream
import com.example.vpn.VlessWsStream
import com.example.vpn.VmessWsStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.net.SocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

sealed interface PublicIpLookupResult {
    data class Success(
        val ipAddress: String,
        val countryCode: String?,
        val viaVpnTunnel: Boolean
    ) : PublicIpLookupResult

    data class Failure(
        val message: String,
        val viaVpnTunnel: Boolean
    ) : PublicIpLookupResult
}

/**
 * Retrieves the actual public IP address over HTTPS.
 *
 * When the VPN tunnel is connected, routes the HTTPS trace lookup through a short-lived
 * upstream tunnel stream using the active server's existing protocol (VLESS, VMess, or SSH-WS)
 * so the real VPN exit IP is returned even though the app package is excluded from TUN routing.
 */
class PublicIpRepository(
    private val httpClient: OkHttpClient = createDefaultClient()
) {

    suspend fun fetchPublicIp(
        isVpnConnected: Boolean,
        activeServer: VpnServerDto?
    ): PublicIpLookupResult = withContext(Dispatchers.IO) {
        if (isVpnConnected && activeServer != null) {
            fetchExitIpOverVpnTunnel(activeServer)
        } else {
            fetchDirectPublicIp()
        }
    }

    private fun fetchDirectPublicIp(): PublicIpLookupResult {
        // 1. Cloudflare trace (returns both public IP and 2-letter country code)
        runCatching {
            val body = httpGetText("https://1.1.1.1/cdn-cgi/trace")
            val parsed = parseCloudflareTrace(body)
            if (parsed != null) {
                return PublicIpLookupResult.Success(
                    ipAddress = parsed.first,
                    countryCode = parsed.second,
                    viaVpnTunnel = false
                )
            }
        }

        // 2. Plain-text public IP fallbacks
        val fallbackUrls = listOf(
            "https://api.ipify.org",
            "https://icanhazip.com",
            "https://checkip.amazonaws.com"
        )
        for (url in fallbackUrls) {
            runCatching {
                val raw = httpGetText(url).trim()
                if (isValidPublicIpString(raw)) {
                    return PublicIpLookupResult.Success(
                        ipAddress = raw,
                        countryCode = null,
                        viaVpnTunnel = false
                    )
                }
            }
        }

        return PublicIpLookupResult.Failure(
            message = "Unable to resolve public IP address.",
            viaVpnTunnel = false
        )
    }

    private fun fetchExitIpOverVpnTunnel(server: VpnServerDto): PublicIpLookupResult {
        val isSsh = server.protocol.contains("ssh", ignoreCase = true) ||
            server.protocolLabel.contains("ssh", ignoreCase = true)
        val isVmess = server.protocol.contains("vmess", ignoreCase = true) ||
            server.protocolLabel.contains("vmess", ignoreCase = true)

        var sshManager: SshWsTunnelManager? = null
        try {
            if (isSsh) {
                val mgr = SshWsTunnelManager(vpnService = null, server = server)
                if (!mgr.connectSession()) {
                    return PublicIpLookupResult.Failure(
                        message = "Unable to query exit IP through SSH tunnel.",
                        viaVpnTunnel = true
                    )
                }
                sshManager = mgr
            }

            // Try Cloudflare anycast endpoints over TLS directly via IPv4 (no extra DNS hop needed)
            val targets = listOf(
                byteArrayOf(1, 1, 1, 1) to "1.1.1.1",
                byteArrayOf(1, 0, 0, 1) to "1.0.0.1"
            )

            for ((dstIp, hostHeader) in targets) {
                val stream: UpstreamTunnelStream = when {
                    sshManager != null -> sshManager.openDirectTcpStream()
                    isVmess -> VmessWsStream(vpnService = null, server = server)
                    else -> VlessWsStream(vpnService = null, server = server)
                }

                try {
                    val result = queryCloudflareTraceOverStream(stream, dstIp, hostHeader)
                    if (result != null) {
                        return PublicIpLookupResult.Success(
                            ipAddress = result.first,
                            countryCode = result.second,
                            viaVpnTunnel = true
                        )
                    }
                } catch (_: Exception) {
                    // Try next anycast endpoint
                } finally {
                    runCatching { stream.close() }
                }
            }

            return PublicIpLookupResult.Failure(
                message = "Unable to retrieve VPN exit IP right now.",
                viaVpnTunnel = true
            )
        } finally {
            runCatching { sshManager?.disconnect() }
        }
    }

    private fun queryCloudflareTraceOverStream(
        stream: UpstreamTunnelStream,
        dstIp: ByteArray,
        hostHeader: String
    ): Pair<String, String?>? {
        if (!stream.connect(dstIp, 443)) return null
        stream.setReadTimeout(8000)

        val baseSocket = StreamBackedSocket(stream, InetAddress.getByAddress(dstIp), 443)
        val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val sslSocket = sslFactory.createSocket(baseSocket, hostHeader, 443, true) as SSLSocket

        return try {
            sslSocket.soTimeout = 8000
            sslSocket.startHandshake()

            val httpReq = buildString {
                append("GET /cdn-cgi/trace HTTP/1.1\r\n")
                append("Host: ").append(hostHeader).append("\r\n")
                append("User-Agent: VeyraVPN/").append(BuildConfig.VERSION_NAME).append("\r\n")
                append("Accept: text/plain\r\n")
                append("Connection: close\r\n\r\n")
            }.toByteArray(StandardCharsets.US_ASCII)

            val out = sslSocket.outputStream
            out.write(httpReq)
            out.flush()

            val input = sslSocket.inputStream
            val acc = ByteArrayOutputStream(1024)
            val buf = ByteArray(1024)
            while (acc.size() < 8192) {
                val n = input.read(buf)
                if (n <= 0) break
                acc.write(buf, 0, n)
            }

            val rawResponse = String(acc.toByteArray(), StandardCharsets.UTF_8)
            val body = rawResponse.substringAfter("\r\n\r\n", rawResponse)
            parseCloudflareTrace(body)
        } finally {
            runCatching { sslSocket.close() }
            runCatching { baseSocket.close() }
        }
    }

    private fun httpGetText(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "VeyraVPN/${BuildConfig.VERSION_NAME}")
            .header("Cache-Control", "no-cache")
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            return resp.body?.string().orEmpty()
        }
    }

    /** Minimal Socket wrapper over an already-connected UpstreamTunnelStream for TLS layering. */
    private class StreamBackedSocket(
        private val stream: UpstreamTunnelStream,
        private val remoteAddress: InetAddress,
        private val remotePort: Int
    ) : Socket() {
        @Volatile
        private var closed = false
        private var timeoutMs = 8000

        override fun connect(endpoint: SocketAddress?) = Unit
        override fun connect(endpoint: SocketAddress?, timeout: Int) = Unit
        override fun isConnected(): Boolean = !closed
        override fun isClosed(): Boolean = closed
        override fun getInetAddress(): InetAddress = remoteAddress
        override fun getPort(): Int = remotePort

        override fun setSoTimeout(timeout: Int) {
            timeoutMs = timeout
            stream.setReadTimeout(timeout.coerceAtLeast(1000))
        }

        override fun getSoTimeout(): Int = timeoutMs

        override fun getInputStream(): InputStream = object : InputStream() {
            override fun read(): Int {
                val b = ByteArray(1)
                val n = read(b, 0, 1)
                return if (n <= 0) -1 else (b[0].toInt() and 0xFF)
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                val tmp = ByteArray(len)
                val n = stream.read(tmp)
                if (n <= 0) return -1
                System.arraycopy(tmp, 0, b, off, n)
                return n
            }
        }

        override fun getOutputStream(): OutputStream = object : OutputStream() {
            override fun write(b: Int) {
                write(byteArrayOf(b.toByte()), 0, 1)
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                if (len <= 0) return
                stream.write(b, off, len)
            }
        }

        override fun shutdownOutput() {
            stream.halfCloseWrite()
        }

        override fun close() {
            if (!closed) {
                closed = true
                runCatching { stream.close() }
            }
        }
    }

    companion object {
        private val IPV4_REGEX = Regex(
            "^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$"
        )
        private val IPV6_CHARS_REGEX = Regex("^[0-9a-fA-F:]+$")

        fun createDefaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(6L, TimeUnit.SECONDS)
            .readTimeout(8L, TimeUnit.SECONDS)
            .writeTimeout(6L, TimeUnit.SECONDS)
            .cache(null)
            .build()

        internal fun parseCloudflareTrace(body: String): Pair<String, String?>? {
            if (body.isBlank()) return null
            var ip: String? = null
            var loc: String? = null
            body.lineSequence().forEach { line ->
                val trimmed = line.trim()
                when {
                    trimmed.startsWith("ip=", ignoreCase = true) -> {
                        val candidate = trimmed.substringAfter("=").trim()
                        if (isValidPublicIpString(candidate)) ip = candidate
                    }
                    trimmed.startsWith("loc=", ignoreCase = true) -> {
                        val candidate = trimmed.substringAfter("=").trim().uppercase()
                        if (candidate.length == 2 && candidate.all { it in 'A'..'Z' }) {
                            loc = candidate
                        }
                    }
                }
            }
            val resolvedIp = ip ?: return null
            return resolvedIp to loc
        }

        internal fun isValidPublicIpString(candidate: String): Boolean {
            val trimmed = candidate.trim()
            if (trimmed.isEmpty() || trimmed.length > 45) return false
            if (IPV4_REGEX.matches(trimmed)) return true
            return trimmed.contains(":") &&
                trimmed.count { it == ':' } in 2..7 &&
                IPV6_CHARS_REGEX.matches(trimmed)
        }
    }
}
