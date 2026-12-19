package com.example.vpn

import android.net.VpnService
import com.example.data.api.VpnServerDto
import com.example.data.preferences.DnsProvider
import java.io.EOFException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object TunnelConnectionVerifier {
    private val rng = SecureRandom()

    sealed class Result {
        data class Success(val latencyMs: Int, val detail: String) : Result()
        data class Failure(val reason: String, val diagnostic: String) : Result()
    }

    private enum class ProbeErrorKind {
        NONE,
        GATEWAY_UNREACHABLE,
        CONNECT_FAILED,
        REJECTED_OR_CLOSED,
        TIMED_OUT,
        INVALID_RESPONSE
    }

    private data class ProbeOutcome(
        val success: Boolean,
        val latencyMs: Int = 0,
        val errorKind: ProbeErrorKind = ProbeErrorKind.NONE
    )

    fun verifyV2Ray(
        vpnService: VpnService?,
        server: VpnServerDto,
        dns: DnsProvider,
        scope: CoroutineScope,
        timeoutMs: Long = 5500L,
        isCancelled: () -> Boolean = { false },
        onStageUpdate: (String) -> Unit = {}
    ): Result {
        val label = server.regionName
            .ifBlank { server.profileName }
            .ifBlank { "Selected" }
        val protocolLabel = server.protocolLabel.ifBlank { server.protocol }

        val validUuid = runCatching { UUID.fromString(server.uuidOrUsername.trim()) }.isSuccess
        if (!validUuid) {
            return Result.Failure(
                reason = "Not connected — V2Ray server ($label) has invalid session credentials.",
                diagnostic = "Invalid UUID • Protocol: $protocolLabel"
            )
        }
        if (isCancelled()) {
            return Result.Failure("Connection cancelled.", "Cancelled")
        }

        val wsStartNs = System.nanoTime()
        val preUpgraded = PayloadHandshakeHelper.openUpgradedSocket(
            server = server,
            vpnService = vpnService,
            timeoutMs = 6000
        ) ?: return Result.Failure(
            reason = "Not connected — V2Ray server ($label) is unreachable or did not respond.",
            diagnostic = "Handshake failed • Protocol: $protocolLabel"
        )

        if (isCancelled()) {
            runCatching { preUpgraded.socket.close() }
            return Result.Failure("Connection cancelled.", "Cancelled")
        }

        onStageUpdate("Checking V2Ray server response…")

        val isVmess = server.protocol.contains("vmess", ignoreCase = true) ||
            server.protocolLabel.contains("vmess", ignoreCase = true)
        var firstAttemptConnection: PayloadHandshakeHelper.UpgradedConnection? = preUpgraded

        val dnsTargets = listOf(dns.primaryIp, dns.secondaryIp)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .ifEmpty { listOf("1.1.1.1", "8.8.8.8") }

        val streamFactory: () -> UpstreamTunnelStream = {
            val reused = firstAttemptConnection
            firstAttemptConnection = null
            if (isVmess) {
                VmessWsStream(vpnService, server, preUpgradedConnection = reused)
            } else {
                VlessWsStream(vpnService, server, preUpgradedConnection = reused)
            }
        }

        val perProbeTimeoutMs = timeoutMs.coerceIn(1500L, 3800L)
        var probe = probeStreamWithDns(
            dnsIps = dnsTargets.take(1),
            scope = scope,
            timeoutMs = perProbeTimeoutMs,
            isCancelled = isCancelled,
            streamFactory = streamFactory
        )

        runCatching { firstAttemptConnection?.socket?.close() }
        firstAttemptConnection = null

        if (!probe.success && !isCancelled() && probe.errorKind != ProbeErrorKind.GATEWAY_UNREACHABLE) {
            val httpProbe = probeStreamWithHttpResponse(
                scope = scope,
                timeoutMs = minOf(perProbeTimeoutMs, 3200L),
                isCancelled = isCancelled,
                streamFactory = streamFactory
            )
            if (httpProbe.success) {
                probe = httpProbe
            } else if (dnsTargets.size > 1 && !isCancelled()) {
                val secondaryDnsProbe = probeStreamWithDns(
                    dnsIps = dnsTargets.drop(1).take(1),
                    scope = scope,
                    timeoutMs = minOf(perProbeTimeoutMs, 3000L),
                    isCancelled = isCancelled,
                    streamFactory = streamFactory
                )
                if (secondaryDnsProbe.success) {
                    probe = secondaryDnsProbe
                }
            }
        }

        if (probe.success) {
            val totalRtt = ((System.nanoTime() - wsStartNs) / 1_000_000L)
                .toInt()
                .coerceAtLeast(preUpgraded.rttMs.coerceAtLeast(1))
            return Result.Success(
                latencyMs = probe.latencyMs.coerceAtLeast(1).coerceAtMost(totalRtt),
                detail = "V2Ray verified • Server receiving data • Protocol: $protocolLabel"
            )
        }

        val userMessage = when (probe.errorKind) {
            ProbeErrorKind.TIMED_OUT ->
                "Not connected — V2Ray server ($label) is not receiving or returning data."
            ProbeErrorKind.REJECTED_OR_CLOSED,
            ProbeErrorKind.INVALID_RESPONSE ->
                "Not connected — V2Ray server ($label) is not receiving data or rejected the session."
            ProbeErrorKind.GATEWAY_UNREACHABLE,
            ProbeErrorKind.CONNECT_FAILED,
            ProbeErrorKind.NONE ->
                "Not connected — V2Ray server ($label) is unreachable or cannot forward data."
        }
        return Result.Failure(
            reason = userMessage,
            diagnostic = "No valid server data response (${probe.errorKind.name.lowercase(Locale.ROOT)}) • Protocol: $protocolLabel"
        )
    }

    fun authenticateSsh(
        server: VpnServerDto,
        sshManager: SshWsTunnelManager,
        isCancelled: () -> Boolean = { false },
        onStageUpdate: (String) -> Unit = {}
    ): Result {
        val label = server.regionName
            .ifBlank { server.profileName }
            .ifBlank { "Selected" }
        val protocolLabel = server.protocolLabel.ifBlank { server.protocol }

        if (isCancelled()) {
            return Result.Failure("Connection cancelled.", "Cancelled")
        }

        onStageUpdate("Authenticating with SSH server…")
        if (!sshManager.connectSession()) {
            val detail = sshManager.lastErrorMessage ?: "SSH authentication or handshake failed."
            sshManager.disconnect()
            return Result.Failure(
                reason = "Not connected — $label: $detail",
                diagnostic = "SSH authentication failed • Protocol: $protocolLabel"
            )
        }

        if (isCancelled()) {
            sshManager.disconnect()
            return Result.Failure("Connection cancelled.", "Cancelled")
        }

        val latency = (sshManager.lastLatencyMs ?: 1).coerceAtLeast(1)
        return Result.Success(latency, "SSH authenticated • Protocol: $protocolLabel")
    }

    fun verifySsh(
        server: VpnServerDto,
        dns: DnsProvider,
        sshManager: SshWsTunnelManager,
        scope: CoroutineScope,
        timeoutMs: Long = 4500L,
        isCancelled: () -> Boolean = { false },
        onStageUpdate: (String) -> Unit = {}
    ): Result {
        return authenticateSsh(server, sshManager, isCancelled, onStageUpdate)
    }

    private fun probeStreamWithHttpResponse(
        scope: CoroutineScope,
        timeoutMs: Long,
        isCancelled: () -> Boolean,
        streamFactory: () -> UpstreamTunnelStream
    ): ProbeOutcome {
        if (isCancelled()) {
            return ProbeOutcome(success = false, errorKind = ProbeErrorKind.REJECTED_OR_CLOSED)
        }

        val targetIp = byteArrayOf(1, 1, 1, 1)
        val httpReq = (
            "GET /generate_204 HTTP/1.1\r\n" +
                "Host: cp.cloudflare.com\r\n" +
                "User-Agent: ZedVPN/1.0\r\n" +
                "Connection: close\r\n\r\n"
            ).toByteArray(Charsets.US_ASCII)

        val stream = streamFactory()
        val probeStartNs = System.nanoTime()
        val watchdog = scope.launch(Dispatchers.IO) {
            delay(timeoutMs)
            runCatching { stream.close() }
        }

        return try {
            if (!stream.connect(targetIp, 80)) {
                val errKind = if (!stream.isGatewayReachable) {
                    ProbeErrorKind.GATEWAY_UNREACHABLE
                } else {
                    ProbeErrorKind.CONNECT_FAILED
                }
                return ProbeOutcome(success = false, errorKind = errKind)
            }
            stream.setReadTimeout(timeoutMs.toInt().coerceAtLeast(1000))
            stream.write(httpReq, 0, httpReq.size)
            val buf = ByteArray(512)
            val n = stream.read(buf)
            if (n > 0) {
                val preview = String(buf, 0, n, Charsets.US_ASCII)
                if (preview.startsWith("HTTP/1.", ignoreCase = true)) {
                    val rtt = ((System.nanoTime() - probeStartNs) / 1_000_000L)
                        .toInt()
                        .coerceAtLeast(1)
                    ProbeOutcome(success = true, latencyMs = rtt)
                } else {
                    ProbeOutcome(success = false, errorKind = ProbeErrorKind.INVALID_RESPONSE)
                }
            } else {
                val elapsedMs = (System.nanoTime() - probeStartNs) / 1_000_000L
                val errKind = if (elapsedMs >= timeoutMs - 100L) {
                    ProbeErrorKind.TIMED_OUT
                } else {
                    ProbeErrorKind.REJECTED_OR_CLOSED
                }
                ProbeOutcome(success = false, errorKind = errKind)
            }
        } catch (_: SocketTimeoutException) {
            ProbeOutcome(success = false, errorKind = ProbeErrorKind.TIMED_OUT)
        } catch (_: Exception) {
            val elapsedMs = (System.nanoTime() - probeStartNs) / 1_000_000L
            val errKind = if (elapsedMs >= timeoutMs - 100L) {
                ProbeErrorKind.TIMED_OUT
            } else {
                ProbeErrorKind.REJECTED_OR_CLOSED
            }
            ProbeOutcome(success = false, errorKind = errKind)
        } finally {
            watchdog.cancel()
            runCatching { stream.close() }
        }
    }

    internal fun verifyStreamConnectivity(
        streamFactory: () -> UpstreamTunnelStream,
        dnsIps: List<String>,
        scope: CoroutineScope,
        timeoutMs: Long = 4500L,
        isCancelled: () -> Boolean = { false }
    ): Result {
        val probe = probeStreamWithDns(dnsIps, scope, timeoutMs, isCancelled, streamFactory)
        if (probe.success) {
            return Result.Success(probe.latencyMs.coerceAtLeast(1), "Tunnel verified")
        }
        return Result.Failure(
            reason = "Not connected — server is not receiving data (${probe.errorKind.name.lowercase(Locale.ROOT)}).",
            diagnostic = "Tunnel check failed: ${probe.errorKind}"
        )
    }

    private fun probeStreamWithDns(
        dnsIps: List<String>,
        scope: CoroutineScope,
        timeoutMs: Long,
        isCancelled: () -> Boolean,
        streamFactory: () -> UpstreamTunnelStream
    ): ProbeOutcome {
        var lastError = ProbeErrorKind.CONNECT_FAILED
        for (dnsIp in dnsIps) {
            if (isCancelled()) {
                return ProbeOutcome(success = false, errorKind = ProbeErrorKind.REJECTED_OR_CLOSED)
            }
            val ipBytes = runCatching { InetAddress.getByName(dnsIp).address }.getOrNull()
            if (ipBytes == null || ipBytes.size != 4) continue

            val txId = rng.nextInt(0xFFFF)
            val dnsQuery = buildDnsAQuery("google.com", txId)
            val framedQuery = buildTcpFramedDnsQuery(dnsQuery)
            val stream = streamFactory()
            val probeStartNs = System.nanoTime()
            val watchdog = scope.launch(Dispatchers.IO) {
                delay(timeoutMs)
                runCatching { stream.close() }
            }

            try {
                if (!stream.connect(ipBytes, 53)) {
                    lastError = if (stream.isGatewayReachable) {
                        ProbeErrorKind.CONNECT_FAILED
                    } else {
                        ProbeErrorKind.GATEWAY_UNREACHABLE
                    }
                    continue
                }
                stream.setReadTimeout(timeoutMs.toInt().coerceAtLeast(1000))
                stream.write(framedQuery, 0, framedQuery.size)
                val elapsedBeforeReadMs = (System.nanoTime() - probeStartNs) / 1_000_000L
                val response = readTcpDnsFrame(stream)
                if (response != null && isValidDnsResponse(dnsQuery, response)) {
                    val rtt = ((System.nanoTime() - probeStartNs) / 1_000_000L)
                        .toInt()
                        .coerceAtLeast(1)
                    return ProbeOutcome(success = true, latencyMs = rtt)
                }
                val totalElapsedMs = (System.nanoTime() - probeStartNs) / 1_000_000L
                lastError = if (totalElapsedMs >= timeoutMs - 50L || elapsedBeforeReadMs >= timeoutMs) {
                    ProbeErrorKind.TIMED_OUT
                } else {
                    ProbeErrorKind.INVALID_RESPONSE
                }
            } catch (_: SocketTimeoutException) {
                lastError = ProbeErrorKind.TIMED_OUT
            } catch (_: EOFException) {
                val elapsedMs = (System.nanoTime() - probeStartNs) / 1_000_000L
                lastError = if (elapsedMs >= timeoutMs - 100L) {
                    ProbeErrorKind.TIMED_OUT
                } else {
                    ProbeErrorKind.REJECTED_OR_CLOSED
                }
            } catch (_: Exception) {
                val elapsedMs = (System.nanoTime() - probeStartNs) / 1_000_000L
                lastError = if (elapsedMs >= timeoutMs - 100L) {
                    ProbeErrorKind.TIMED_OUT
                } else {
                    ProbeErrorKind.REJECTED_OR_CLOSED
                }
            } finally {
                watchdog.cancel()
                runCatching { stream.close() }
            }
        }
        return ProbeOutcome(success = false, errorKind = lastError)
    }

    private fun readTcpDnsFrame(stream: UpstreamTunnelStream): ByteArray? {
        val buf = ByteArray(2048)
        val acc = ArrayList<Byte>(512)
        var expectedLen = -1
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) {
                throw EOFException("Verification DNS stream closed")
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

    fun buildDnsAQuery(domain: String = "google.com", txId: Int = 0x4A2B): ByteArray {
        val labels = domain.trim('.').split('.').filter { it.isNotEmpty() }
        val qnameLen = labels.sumOf { it.length + 1 } + 1
        val out = ByteArray(12 + qnameLen + 4)
        out[0] = ((txId ushr 8) and 0xFF).toByte()
        out[1] = (txId and 0xFF).toByte()
        out[2] = 0x01 // RD = 1
        out[5] = 0x01 // QDCOUNT = 1

        var pos = 12
        for (label in labels) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            out[pos++] = (bytes.size and 0x3F).toByte()
            System.arraycopy(bytes, 0, out, pos, bytes.size)
            pos += bytes.size
        }
        out[pos++] = 0x00 // Root label
        out[pos++] = 0x00
        out[pos++] = 0x01 // QTYPE = A
        out[pos++] = 0x00
        out[pos] = 0x01   // QCLASS = IN
        return out
    }

    fun buildTcpFramedDnsQuery(query: ByteArray): ByteArray {
        val framed = ByteArray(query.size + 2)
        framed[0] = ((query.size ushr 8) and 0xFF).toByte()
        framed[1] = (query.size and 0xFF).toByte()
        System.arraycopy(query, 0, framed, 2, query.size)
        return framed
    }

    fun isValidDnsResponse(query: ByteArray, response: ByteArray): Boolean {
        if (query.size < 12 || response.size < 12) return false
        if (response[0] != query[0] || response[1] != query[1]) return false
        val isResponse = (response[2].toInt() and 0x80) != 0
        if (!isResponse) return false
        val rcode = response[3].toInt() and 0x0F
        return rcode == 0
    }
}
