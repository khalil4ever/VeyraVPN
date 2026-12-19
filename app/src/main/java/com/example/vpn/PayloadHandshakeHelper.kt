package com.example.vpn

import android.annotation.SuppressLint
import android.net.VpnService
import android.os.Build
import com.example.data.api.VpnServerDto
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

object PayloadHandshakeHelper {
    private val rng = SecureRandom()
    private val hostCache = ConcurrentHashMap<String, ResolvedHost>()

    private data class ResolvedHost(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long,
    )

    data class UpgradedConnection(
        val socket: Socket,
        val inputStream: InputStream,
        val rttMs: Int,
    )

    private val standardSslSocketFactory: SSLSocketFactory by lazy {
        runCatching {
            SSLContext.getInstance("TLS").apply {
                init(null, null, SecureRandom())
                runCatching {
                    clientSessionContext.sessionCacheSize = 32
                    clientSessionContext.sessionTimeout = 300
                }
            }.socketFactory
        }.getOrElse {
            SSLSocketFactory.getDefault() as SSLSocketFactory
        }
    }

    private val insecureSslSocketFactory: SSLSocketFactory by lazy {
        createInsecureSslSocketFactory()
    }

    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private fun createInsecureSslSocketFactory(): SSLSocketFactory {
        val trustAll = arrayOf<TrustManager>(
            object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            },
        )
        return SSLContext.getInstance("TLS").apply {
            init(null, trustAll, SecureRandom())
            runCatching {
                clientSessionContext.sessionCacheSize = 32
                clientSessionContext.sessionTimeout = 300
            }
        }.socketFactory
    }

    private fun resolveEndpointAddresses(
        host: String,
        vpnService: VpnService? = null,
    ): List<InetAddress> {
        val now = System.currentTimeMillis()
        val cached = hostCache[host]
        if (cached != null && now < cached.expiresAtMs && cached.addresses.isNotEmpty()) {
            return cached.addresses
        }

        val physicalNet = vpnService?.let { svc ->
            runCatching { NetworkIpMonitor.resolveBestPhysicalNetwork(svc) }.getOrNull()
        }

        val rawResolved = runCatching { InetAddress.getAllByName(host) }
            .getOrElse { primaryError ->
                if (physicalNet != null) {
                    runCatching { physicalNet.getAllByName(host) }.getOrNull() ?: throw primaryError
                } else {
                    throw primaryError
                }
            }

        val sorted = rawResolved.sortedBy { addr -> if (addr is Inet4Address) 0 else 1 }
        if (sorted.isEmpty()) {
            throw UnknownHostException(host)
        }
        if (hostCache.size > 64) {
            hostCache.clear()
        }
        hostCache[host] = ResolvedHost(sorted, now + 120_000L)
        return sorted
    }

    fun clearHostCache() {
        hostCache.clear()
    }

    fun openUpgradedSocket(
        server: VpnServerDto,
        vpnService: VpnService? = null,
        timeoutMs: Int = 5000,
        onSocketCreated: ((Socket) -> Unit)? = null,
    ): UpgradedConnection? {
        val isSsh = server.protocol.contains("ssh", ignoreCase = true) ||
            server.category.equals("SSH", ignoreCase = true)

        val proxyHost = server.httpProxyHost.trim().takeUnless { isPlaceholderHost(it) }.orEmpty()

        if (isSsh && proxyHost.isNotBlank() && server.httpProxyPort > 0 && server.customPayloadTemplate.isNotBlank()) {
            tryConnectWithCustomPayload(
                host = proxyHost,
                port = server.httpProxyPort,
                server = server,
                vpnService = vpnService,
                timeoutMs = timeoutMs,
                onSocketCreated = onSocketCreated,
            )?.let { return it }
        }

        val effHost = server.effectiveEndpointHost
        val effPort = server.effectiveEndpointPort
        if (effHost.isNotBlank() && effPort > 0) {
            tryConnectWithStandardWs(
                host = effHost,
                port = effPort,
                server = server,
                vpnService = vpnService,
                timeoutMs = timeoutMs,
                onSocketCreated = onSocketCreated,
            )?.let { return it }
        }

        val directHost = server.serverHost.trim().ifBlank { effHost }
        val directPort = if (server.serverHost.isNotBlank() && server.serverPort > 0) {
            server.serverPort
        } else {
            effPort
        }
        if (directHost != effHost || directPort != effPort) {
            tryConnectWithStandardWs(
                host = directHost,
                port = directPort,
                server = server,
                vpnService = vpnService,
                timeoutMs = timeoutMs,
                onSocketCreated = onSocketCreated,
            )?.let { return it }
        }

        if (!isSsh && proxyHost.isNotBlank() && server.httpProxyPort > 0 && server.customPayloadTemplate.isNotBlank()) {
            tryConnectWithCustomPayload(
                host = proxyHost,
                port = server.httpProxyPort,
                server = server,
                vpnService = vpnService,
                timeoutMs = timeoutMs,
                onSocketCreated = onSocketCreated,
            )?.let { return it }
        }

        return null
    }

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

    private fun isIpLiteral(host: String): Boolean {
        val h = host.trim()
        if (h.isEmpty()) return false
        if (h.contains(':')) return true
        return h.all { it.isDigit() || it == '.' }
    }

    private fun createProtectedSocket(
        host: String,
        port: Int,
        server: VpnServerDto,
        vpnService: VpnService?,
        timeoutMs: Int,
        onSocketCreated: ((Socket) -> Unit)?,
    ): Socket {
        val physicalNet = vpnService?.let { svc ->
            runCatching { NetworkIpMonitor.resolveBestPhysicalNetwork(svc) }.getOrNull()
        }

        val addresses = resolveEndpointAddresses(host, vpnService)
        val perAddrTimeout = if (addresses.size > 1) minOf(timeoutMs, 3500) else timeoutMs

        var connectedBase: Socket? = null
        var lastError: Exception? = null
        for (addr in addresses) {
            val candidate = Socket()
            try {
                onSocketCreated?.invoke(candidate)
                vpnService?.protect(candidate)
                physicalNet?.let { net -> runCatching { net.bindSocket(candidate) } }
                candidate.tcpNoDelay = true
                candidate.soTimeout = timeoutMs
                candidate.connect(InetSocketAddress(addr, port), perAddrTimeout)
                connectedBase = candidate
                break
            } catch (e: Exception) {
                lastError = e
                runCatching { candidate.close() }
            }
        }

        val base = connectedBase ?: throw (lastError ?: ConnectException("Unable to reach $host:$port"))
        if (!server.isTlsEnabled) {
            return base
        }

        val sni = server.effectiveSniHost.ifBlank { host }
        val factory = if (server.allowInsecureTls) insecureSslSocketFactory else standardSslSocketFactory
        val ssl = factory.createSocket(base, sni, port, true) as SSLSocket
        val params = ssl.sslParameters
        if (!isIpLiteral(sni)) {
            params.serverNames = listOf(SNIHostName(sni))
        }
        params.endpointIdentificationAlgorithm = if (server.allowInsecureTls) null else "HTTPS"

        val parsedAlpn = server.alpn
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val requestedAlpn = if (server.transport.equals("ws", ignoreCase = true)) {
            parsedAlpn
                .filterNot { it.equals("h2", ignoreCase = true) }
                .ifEmpty { listOf("http/1.1") }
        } else {
            parsedAlpn
        }

        if (requestedAlpn.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                params.applicationProtocols = requestedAlpn.toTypedArray()
            }
        }

        ssl.sslParameters = params
        ssl.startHandshake()
        return ssl
    }

    private fun tryConnectWithCustomPayload(
        host: String,
        port: Int,
        server: VpnServerDto,
        vpnService: VpnService?,
        timeoutMs: Int,
        onSocketCreated: ((Socket) -> Unit)?,
    ): UpgradedConnection? {
        val startNs = System.nanoTime()
        var sock: Socket? = null
        try {
            sock = createProtectedSocket(host, port, server, vpnService, timeoutMs, onSocketCreated)
            val ins = BufferedInputStream(sock.getInputStream(), 8192)
            val os = sock.getOutputStream()

            val expanded = expandPayloadTemplate(server)
            val chunks = splitHttpPayloadChunks(expanded)
            if (chunks.isEmpty()) {
                sock.close()
                return null
            }

            var lastStatusLine = ""
            for (i in chunks.indices) {
                os.write(chunks[i].toByteArray(Charsets.UTF_8))
                os.flush()
                val headers = readHttpHeaders(ins)
                if (headers == null) {
                    sock.close()
                    return null
                }
                lastStatusLine = headers.lineSequence().firstOrNull() ?: ""
                if (i < chunks.lastIndex) {
                    drainIntermediateBody(ins, headers)
                }
            }

            return if (lastStatusLine.contains("101")) {
                val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
                UpgradedConnection(sock, ins, rttMs)
            } else {
                sock.close()
                null
            }
        } catch (_: Exception) {
            runCatching { sock?.close() }
            return null
        }
    }

    private fun tryConnectWithStandardWs(
        host: String,
        port: Int,
        server: VpnServerDto,
        vpnService: VpnService?,
        timeoutMs: Int,
        onSocketCreated: ((Socket) -> Unit)?,
    ): UpgradedConnection? {
        if (host.isBlank() || port <= 0) return null

        val maxAttempts = if (server.isTlsEnabled && server.transport.equals("ws", ignoreCase = true)) {
            5
        } else {
            2
        }

        for (attempt in 1..maxAttempts) {
            val startNs = System.nanoTime()
            var sock: Socket? = null
            try {
                sock = createProtectedSocket(host, port, server, vpnService, timeoutMs, onSocketCreated)
                val ins = BufferedInputStream(sock.getInputStream(), 8192)

                if (!server.transport.equals("ws", ignoreCase = true)) {
                    val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
                    return UpgradedConnection(sock, ins, rttMs)
                }

                val wsPath = server.wsPath.ifBlank { "/" }
                val cleanWsHost = server.wsHostHeader.trim().takeUnless { isPlaceholderHost(it) }.orEmpty()
                val wsHost = cleanWsHost.ifBlank { server.effectiveSniHost.ifBlank { host } }

                val keyBytes = ByteArray(16)
                rng.nextBytes(keyBytes)
                val wsKey = encodeBase64(keyBytes)

                val req = buildString {
                    append("GET ").append(wsPath).append(" HTTP/1.1\r\n")
                    append("Host: ").append(wsHost).append("\r\n")
                    append("Upgrade: websocket\r\n")
                    append("Connection: Upgrade\r\n")
                    append("Sec-WebSocket-Key: ").append(wsKey).append("\r\n")
                    append("Sec-WebSocket-Version: 13\r\n")
                    append("User-Agent: ZedVPN/1.0\r\n\r\n")
                }

                val os = sock.getOutputStream()
                os.write(req.toByteArray(Charsets.UTF_8))
                os.flush()

                val headers = readHttpHeaders(ins)
                if (headers == null) {
                    sock.close()
                    if (attempt < maxAttempts) {
                        Thread.sleep(100L)
                        continue
                    }
                    return null
                }

                val statusLine = headers.lineSequence().firstOrNull() ?: ""
                if (statusLine.contains("101")) {
                    val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
                    return UpgradedConnection(sock, ins, rttMs)
                }

                sock.close()
                val isTransient5xx = statusLine.contains(" 52") ||
                    statusLine.contains(" 502") ||
                    statusLine.contains(" 503") ||
                    statusLine.contains(" 504")
                if (isTransient5xx && attempt < maxAttempts) {
                    Thread.sleep((100L + attempt.toLong() * 30L).coerceAtMost(250L))
                    continue
                }
                return null
            } catch (e: Exception) {
                runCatching { sock?.close() }
                if (e is UnknownHostException || e is ConnectException || e is SocketTimeoutException) {
                    return null
                }
                if (attempt >= maxAttempts) {
                    return null
                }
                runCatching { Thread.sleep(100L) }
            }
        }
        return null
    }

    fun expandPayloadTemplate(server: VpnServerDto): String {
        val targetHost = server.serverHost.ifBlank { server.wsHostHeader }
        val targetPort = if (server.serverPort > 0) server.serverPort else 80
        return server.customPayloadTemplate
            .replace("[crlf]", "\r\n")
            .replace("[lf]", "\n")
            .replace("[cr]", "\r")
            .replace("[host_port]", "$targetHost:$targetPort")
            .replace("[host]", targetHost)
            .replace("[ua]", "Dalvik/2.1.0")
            .replace("[protocol]", "HTTP/1.1")
            .replace("[raw]", "CONNECT $targetHost:$targetPort HTTP/1.1")
    }

    fun splitHttpPayloadChunks(expanded: String): List<String> {
        if (expanded.isBlank()) return emptyList()
        return expanded
            .split("\r\n\r\n")
            .map { it.trimStart('\r', '\n') }
            .filter { it.isNotBlank() }
            .map { "$it\r\n\r\n" }
    }

    private fun readHttpHeaders(ins: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var p3 = 0
        var p2 = 0
        var p1 = 0
        while (buf.size() < 8192) {
            val b = ins.read()
            if (b == -1) break
            buf.write(b)
            if (p3 == 13 && p2 == 10 && p1 == 13 && b == 10) {
                return buf.toString(Charsets.UTF_8.name())
            }
            p3 = p2
            p2 = p1
            p1 = b
        }
        return null
    }

    private fun drainIntermediateBody(ins: InputStream, headers: String) {
        val isChunked = headers.lineSequence().any { line ->
            line.startsWith("Transfer-Encoding:", ignoreCase = true) &&
                line.contains("chunked", ignoreCase = true)
        }
        if (!isChunked) {
            val contentLen = extractContentLength(headers)
            if (contentLen > 0) {
                skipBytes(ins, contentLen)
            }
            return
        }

        while (true) {
            val sizeLine = readLineCrlf(ins) ?: return
            val chunkSize = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: return
            if (chunkSize == 0) {
                readLineCrlf(ins)
                return
            }
            skipBytes(ins, chunkSize)
            readLineCrlf(ins)
        }
    }

    private fun readLineCrlf(ins: InputStream): String? {
        val sb = StringBuilder()
        var prev = 0
        while (sb.length < 1024) {
            val b = ins.read()
            if (b == -1) return null
            if (prev == 13 && b == 10) {
                if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') {
                    sb.setLength(sb.length - 1)
                }
                return sb.toString()
            }
            sb.append(b.toChar())
            prev = b
        }
        return sb.toString()
    }

    private fun extractContentLength(headers: String): Int {
        for (line in headers.lineSequence()) {
            if (line.startsWith("Content-Length:", ignoreCase = true)) {
                return line.substringAfter(':').trim().toIntOrNull() ?: 0
            }
        }
        return 0
    }

    private fun skipBytes(ins: InputStream, count: Int) {
        var remaining = count
        val discard = ByteArray(1024)
        while (remaining > 0) {
            val r = ins.read(discard, 0, minOf(remaining, discard.size))
            if (r <= 0) return
            remaining -= r
        }
    }

    private fun encodeBase64(bytes: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val sb = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
            val block = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(alphabet[(block ushr 18) and 0x3F])
            sb.append(alphabet[(block ushr 12) and 0x3F])
            sb.append(if (i + 1 < bytes.size) alphabet[(block ushr 6) and 0x3F] else '=')
            sb.append(if (i + 2 < bytes.size) alphabet[block and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }
}
