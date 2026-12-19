package com.example.vpn

import android.net.VpnService
import com.example.data.api.VpnServerDto
import com.example.data.preferences.DnsProvider
import java.io.EOFException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class TunnelDnsResolver(
    private val vpnService: VpnService,
    private val server: VpnServerDto,
    private val dns: DnsProvider,
    private val sshTunnelManager: SshWsTunnelManager?,
    private val socketPool: UpgradedSocketPool? = null,
    private val onTunnelSuccess: () -> Unit = {}
) {
    private val cache = ConcurrentHashMap<String, CachedEntry>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<ByteArray?>>()
    private val streamPool = ConcurrentLinkedDeque<PooledStream>()
    private val concurrencyLimiter = Semaphore(permits = 4)

    @Volatile
    private var closed: Boolean = false

    private data class CachedEntry(
        val response: ByteArray,
        val expiresAtMs: Long
    )

    private data class PooledStream(
        val stream: UpstreamTunnelStream,
        val dnsIp: String,
        var lastUsedMs: Long = System.currentTimeMillis()
    )

    private val isVlessServer: Boolean
        get() = server.protocol.contains("vless", ignoreCase = true) ||
            server.protocolLabel.contains("vless", ignoreCase = true)

    private val isVmessServer: Boolean
        get() = server.protocol.contains("vmess", ignoreCase = true) ||
            server.protocolLabel.contains("vmess", ignoreCase = true)

    private val usesTunnelStream: Boolean
        get() {
            if (sshTunnelManager != null) return true
            val validUuid = runCatching { UUID.fromString(server.uuidOrUsername.trim()) }.isSuccess
            return (isVlessServer || isVmessServer) && validUuid
        }

    private fun createTunnelStream(
        preUpgradedConnection: PayloadHandshakeHelper.UpgradedConnection? = null
    ): UpstreamTunnelStream {
        if (sshTunnelManager != null) {
            runCatching { preUpgradedConnection?.socket?.close() }
            return sshTunnelManager.openDirectTcpStream()
        }
        return if (isVmessServer) {
            VmessWsStream(
                vpnService = vpnService,
                server = server,
                preUpgradedConnection = preUpgradedConnection,
                socketPool = socketPool
            )
        } else {
            VlessWsStream(
                vpnService = vpnService,
                server = server,
                preUpgradedConnection = preUpgradedConnection,
                socketPool = socketPool
            )
        }
    }

    fun warmUp(preUpgradedConnection: PayloadHandshakeHelper.UpgradedConnection? = null) {
        if (closed || !usesTunnelStream) {
            runCatching { preUpgradedConnection?.socket?.close() }
            return
        }
        val ipBytes = runCatching { InetAddress.getByName(dns.primaryIp).address }.getOrNull()
        if (ipBytes == null || ipBytes.size != 4) {
            runCatching { preUpgradedConnection?.socket?.close() }
            return
        }
        val stream = createTunnelStream(preUpgradedConnection)
        if (closed || !stream.connect(ipBytes, 53)) {
            runCatching { stream.close() }
            return
        }
        stream.setReadTimeout(3500)
        if (!closed) {
            streamPool.offerFirst(PooledStream(stream, dns.primaryIp))
        } else {
            runCatching { stream.close() }
        }
    }

    suspend fun resolve(query: ByteArray): ByteArray? {
        if (closed || query.size < 12) return null

        buildNoDataForUnsupportedQtype(query)?.let { return it }

        val cacheKey = extractQuestionKey(query)
        if (cacheKey != null) {
            val hit = cache[cacheKey]
            if (hit != null && System.currentTimeMillis() < hit.expiresAtMs) {
                return patchTxId(hit.response, query)
            }
            if (hit != null) {
                cache.remove(cacheKey, hit)
            }
        }

        if (cacheKey == null) {
            return performResolve(query, null)
        }

        val newDeferred = CompletableDeferred<ByteArray?>()
        val existing = inFlight.putIfAbsent(cacheKey, newDeferred)
        if (existing != null) {
            val shared = existing.await() ?: return null
            return patchTxId(shared, query)
        }

        return try {
            val result = performResolve(query, cacheKey)
            newDeferred.complete(result)
            result?.let { patchTxId(it, query) }
        } catch (_: Throwable) {
            newDeferred.complete(null)
            null
        } finally {
            inFlight.remove(cacheKey, newDeferred)
        }
    }

    private suspend fun performResolve(query: ByteArray, cacheKey: String?): ByteArray? {
        val answer = if (usesTunnelStream) {
            resolveOverTunnelTcp(query, dns.primaryIp)
                ?: resolveOverTunnelTcp(query, dns.secondaryIp)
                ?: if (
                    sshTunnelManager != null &&
                    NetworkIpMonitor.resolveCurrentMobileIp(vpnService).hasInternet
                ) {
                    resolveOverProtectedUdp(query, dns.primaryIp)
                } else {
                    null
                }
        } else {
            resolveOverProtectedUdp(query, dns.primaryIp)
                ?: resolveOverProtectedUdp(query, dns.secondaryIp)
        }

        if (answer != null && answer.size >= 12 && cacheKey != null) {
            val rcode = answer[3].toInt() and 0x0F
            if (rcode == 0) {
                if (cache.size > 256) {
                    cache.clear()
                }
                cache[cacheKey] = CachedEntry(
                    response = answer.copyOf(),
                    expiresAtMs = System.currentTimeMillis() + 60_000L
                )
            }
        }
        return answer
    }

    private suspend fun resolveOverTunnelTcp(query: ByteArray, dnsIp: String): ByteArray? {
        if (closed) return null
        val ipBytes = runCatching { InetAddress.getByName(dnsIp).address }.getOrNull() ?: return null
        if (ipBytes.size != 4) return null

        val framedQuery = ByteArray(query.size + 2)
        framedQuery[0] = ((query.size ushr 8) and 0xFF).toByte()
        framedQuery[1] = (query.size and 0xFF).toByte()
        System.arraycopy(query, 0, framedQuery, 2, query.size)

        return concurrencyLimiter.withPermit {
            for (attempt in 0 until 2) {
                if (closed) return@withPermit null
                val pooled = checkoutOrOpenStream(dnsIp, ipBytes) ?: continue
                var reusable = false
                try {
                    pooled.stream.write(framedQuery, 0, framedQuery.size)
                    val response = readTcpDnsFrame(pooled.stream)
                    if (response != null) {
                        reusable = true
                        pooled.lastUsedMs = System.currentTimeMillis()
                        onTunnelSuccess()
                        return@withPermit response
                    }
                } catch (_: Exception) {
                    // Retry with a fresh stream on next attempt
                } finally {
                    if (reusable && !closed && streamPool.size < 4) {
                        streamPool.offerFirst(pooled)
                    } else {
                        runCatching { pooled.stream.close() }
                    }
                }
            }
            null
        }
    }

    private fun checkoutOrOpenStream(dnsIp: String, ipBytes: ByteArray): PooledStream? {
        val now = System.currentTimeMillis()
        val it = streamPool.iterator()
        while (it.hasNext()) {
            val candidate = it.next()
            if (now - candidate.lastUsedMs > 25_000L) {
                if (streamPool.remove(candidate)) {
                    runCatching { candidate.stream.close() }
                }
            } else if (candidate.dnsIp == dnsIp && streamPool.remove(candidate)) {
                return candidate
            }
        }

        val created = createTunnelStream()
        if (created.connect(ipBytes, 53)) {
            created.setReadTimeout(3500)
            return PooledStream(created, dnsIp)
        }
        runCatching { created.close() }
        return null
    }

    private fun readTcpDnsFrame(stream: UpstreamTunnelStream): ByteArray? {
        val buf = ByteArray(2048)
        val acc = ArrayList<Byte>(512)
        var expectedLen = -1
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) {
                throw EOFException("DNS TCP stream closed")
            }
            for (i in 0 until n) {
                acc.add(buf[i])
            }
            if (expectedLen == -1 && acc.size >= 2) {
                val hi = acc[0].toInt() and 0xFF
                val lo = acc[1].toInt() and 0xFF
                expectedLen = (hi shl 8) or lo
                if (expectedLen <= 0 || expectedLen > 4096) {
                    return null
                }
            }
            if (expectedLen != -1 && acc.size >= expectedLen + 2) {
                val out = ByteArray(expectedLen)
                for (i in 0 until expectedLen) {
                    out[i] = acc[i + 2]
                }
                return out
            }
        }
    }

    private fun resolveOverProtectedUdp(query: ByteArray, dnsIp: String): ByteArray? {
        return try {
            val targetAddr = InetAddress.getByName(dnsIp)
            DatagramSocket().use { socket ->
                vpnService.protect(socket)
                socket.soTimeout = 1500
                socket.send(DatagramPacket(query, query.size, targetAddr, 53))
                val respBuf = ByteArray(2048)
                val respPacket = DatagramPacket(respBuf, respBuf.size)
                socket.receive(respPacket)
                respBuf.copyOf(respPacket.length)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun patchTxId(template: ByteArray, query: ByteArray): ByteArray {
        val cloned = template.copyOf()
        if (cloned.size >= 2 && query.size >= 2) {
            cloned[0] = query[0]
            cloned[1] = query[1]
        }
        return cloned
    }

    fun close() {
        closed = true
        while (true) {
            val entry = streamPool.poll() ?: break
            runCatching { entry.stream.close() }
        }
        cache.clear()
    }

    companion object {
        fun extractQuestionKey(query: ByteArray): String? {
            if (query.size < 12) return null
            val qdCount = ((query[4].toInt() and 0xFF) shl 8) or (query[5].toInt() and 0xFF)
            if (qdCount != 1) return null

            var idx = 12
            val labels = StringBuilder()
            while (idx < query.size) {
                val len = query[idx].toInt() and 0xFF
                if (len == 0) {
                    idx++
                    break
                }
                if ((len and 0xC0) != 0 || idx + 1 + len > query.size) {
                    return null
                }
                if (labels.isNotEmpty()) {
                    labels.append('.')
                }
                for (i in 1..len) {
                    labels.append((query[idx + i].toInt() and 0xFF).toChar().lowercaseChar())
                }
                idx += len + 1
            }
            if (idx + 4 > query.size) return null
            val qtype = ((query[idx].toInt() and 0xFF) shl 8) or (query[idx + 1].toInt() and 0xFF)
            val qclass = ((query[idx + 2].toInt() and 0xFF) shl 8) or (query[idx + 3].toInt() and 0xFF)
            return "$labels|$qtype|$qclass"
        }

        fun buildNoDataForUnsupportedQtype(query: ByteArray): ByteArray? {
            if (query.size < 17) return null
            val qdCount = ((query[4].toInt() and 0xFF) shl 8) or (query[5].toInt() and 0xFF)
            if (qdCount != 1) return null

            var idx = 12
            while (idx < query.size) {
                val len = query[idx].toInt() and 0xFF
                if (len == 0) {
                    idx++
                    break
                }
                if ((len and 0xC0) != 0 || idx + 1 + len > query.size) {
                    return null
                }
                idx += len + 1
            }
            if (idx + 4 > query.size) return null
            val qtype = ((query[idx].toInt() and 0xFF) shl 8) or (query[idx + 1].toInt() and 0xFF)
            if (qtype != 28) return null

            val qEnd = idx + 4
            val out = ByteArray(qEnd)
            System.arraycopy(query, 0, out, 0, qEnd)
            out[2] = ((query[2].toInt() and 0x01) or 0x80).toByte()
            out[3] = 0x80.toByte()
            out[4] = 0
            out[5] = 1
            for (i in 6 until 12) {
                out[i] = 0
            }
            return out
        }
    }
}
