package com.example.vpn

import android.net.VpnService
import com.example.data.api.VpnServerDto
import com.example.data.preferences.UdpForwardMode
import com.example.data.preferences.UserPreferences
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

class UdpForwarderEngine(
    private val vpnService: VpnService,
    private val server: VpnServerDto,
    private val scope: CoroutineScope,
    private val writeToTun: (ByteArray) -> Unit,
    private val socketPool: UpgradedSocketPool? = null
) {
    private val bindings = ConcurrentHashMap<UdpNatKey, UdpBinding>()
    private val helperLogged = AtomicBoolean(false)

    @Volatile
    private var engineClosed: Boolean = false

    private data class UdpNatKey(
        val srcIp: Int,
        val srcPort: Int,
        val targetIp: Int,
        val targetPort: Int
    )

    private inner class UdpBinding(
        val key: UdpNatKey,
        val templateRequest: IpPacketHelper.UdpPacket,
        val targetIp: ByteArray,
        val targetPort: Int,
        val isHelperRedirect: Boolean,
        val useTunnel: Boolean,
        val timeoutMs: Int
    ) {
        val writeQueue = Channel<ByteArray>(Channel.UNLIMITED)

        @Volatile
        var lastActivityMs: Long = System.currentTimeMillis()

        @Volatile
        private var closed: Boolean = false

        private var tunnelStream: UpstreamTunnelStream? = null
        private var directSocket: DatagramSocket? = null

        fun start() {
            scope.launch(Dispatchers.IO) {
                if (useTunnel) {
                    runTunnelBinding()
                } else {
                    runDirectBinding()
                }
            }
        }

        private fun runTunnelBinding() {
            val stream = createUdpTunnelStream()
            if (stream == null || !stream.connect(targetIp, targetPort)) {
                runCatching { stream?.close() }
                close()
                return
            }
            if (closed) {
                runCatching { stream.close() }
                return
            }
            stream.setReadTimeout(timeoutMs)
            tunnelStream = stream

            val writerJob = scope.launch(Dispatchers.IO) {
                try {
                    for (payload in writeQueue) {
                        if (closed) break
                        lastActivityMs = System.currentTimeMillis()
                        stream.write(payload, 0, payload.size)
                    }
                } catch (_: Exception) {
                    close()
                }
            }

            try {
                val buf = ByteArray(4096)
                while (!closed) {
                    try {
                        val n = stream.read(buf)
                        if (n <= 0) break
                        lastActivityMs = System.currentTimeMillis()
                        val ipResp = UdpForwarderHelper.buildEffectiveReplyPacket(
                            request = templateRequest,
                            targetIp = targetIp,
                            targetPort = targetPort,
                            responsePayload = buf,
                            responseLength = n
                        )
                        writeToTun(ipResp)
                        VpnStateHolder.recordRx(ipResp.size, dnsRelayed = false)
                    } catch (_: SocketTimeoutException) {
                        if (System.currentTimeMillis() - lastActivityMs >= timeoutMs) {
                            break
                        }
                    }
                }
            } catch (_: Exception) {
                // Binding terminated
            } finally {
                writerJob.cancel()
                close()
            }
        }

        private fun runDirectBinding() {
            try {
                val sock = DatagramSocket()
                vpnService.protect(sock)
                sock.soTimeout = timeoutMs
                if (closed) {
                    runCatching { sock.close() }
                    return
                }
                directSocket = sock

                val targetInet = runCatching { InetAddress.getByAddress(targetIp) }.getOrNull()
                if (targetInet == null) {
                    close()
                    return
                }

                val writerJob = scope.launch(Dispatchers.IO) {
                    try {
                        for (payload in writeQueue) {
                            if (closed) break
                            lastActivityMs = System.currentTimeMillis()
                            sock.send(DatagramPacket(payload, payload.size, targetInet, targetPort))
                        }
                    } catch (_: Exception) {
                        close()
                    }
                }

                try {
                    val respBuf = ByteArray(4096)
                    val inPacket = DatagramPacket(respBuf, respBuf.size)
                    while (!closed) {
                        try {
                            sock.receive(inPacket)
                            val n = inPacket.length
                            if (n > 0) {
                                lastActivityMs = System.currentTimeMillis()
                                val ipResp = UdpForwarderHelper.buildEffectiveReplyPacket(
                                    request = templateRequest,
                                    targetIp = targetIp,
                                    targetPort = targetPort,
                                    responsePayload = respBuf,
                                    responseLength = n
                                )
                                writeToTun(ipResp)
                                VpnStateHolder.recordRx(ipResp.size, dnsRelayed = false)
                            }
                        } catch (_: SocketTimeoutException) {
                            if (System.currentTimeMillis() - lastActivityMs >= timeoutMs) {
                                break
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Binding terminated
                } finally {
                    writerJob.cancel()
                    close()
                }
            } catch (_: Exception) {
                close()
            }
        }

        fun send(payload: ByteArray): Boolean {
            if (closed) return false
            lastActivityMs = System.currentTimeMillis()
            return writeQueue.trySend(payload).isSuccess
        }

        fun close() {
            if (closed) return
            closed = true
            bindings.remove(key, this)
            writeQueue.close()
            runCatching { tunnelStream?.close() }
            runCatching { directSocket?.close() }
            tunnelStream = null
            directSocket = null
        }
    }

    private val supportsTunnelUdp: Boolean
        get() {
            val isSsh = server.protocol.contains("ssh", ignoreCase = true) ||
                server.category.equals("SSH", ignoreCase = true)
            if (isSsh) return false

            val validUuid = runCatching { UUID.fromString(server.uuidOrUsername.trim()) }.isSuccess
            val isVless = server.protocol.contains("vless", ignoreCase = true) ||
                server.protocolLabel.contains("vless", ignoreCase = true)
            val isVmess = server.protocol.contains("vmess", ignoreCase = true) ||
                server.protocolLabel.contains("vmess", ignoreCase = true)
            return (isVless || isVmess) && validUuid
        }

    private fun createUdpTunnelStream(): UpstreamTunnelStream? {
        val isVmess = server.protocol.contains("vmess", ignoreCase = true) ||
            server.protocolLabel.contains("vmess", ignoreCase = true)
        return if (isVmess) {
            VmessWsStream(
                vpnService = vpnService,
                server = server,
                socketPool = socketPool,
                command = 2.toByte()
            )
        } else {
            VlessWsStream(
                vpnService = vpnService,
                server = server,
                socketPool = socketPool,
                command = 2.toByte()
            )
        }
    }

    fun forward(
        request: IpPacketHelper.UdpPacket,
        targetIp: ByteArray,
        targetPort: Int,
        isHelperRedirect: Boolean,
        prefs: UserPreferences
    ) {
        if (engineClosed) return

        val key = UdpNatKey(
            srcIp = ipToInt(request.srcIp),
            srcPort = request.srcPort,
            targetIp = ipToInt(targetIp),
            targetPort = targetPort
        )

        if (isHelperRedirect && helperLogged.compareAndSet(false, true)) {
            VpnStateHolder.appendDiagnostic("UDP Helper forwarding active")
        }

        val existing = bindings[key]
        if (existing != null && existing.send(request.payload)) {
            VpnStateHolder.recordUdpForwarded(isHelperRedirect)
            return
        }

        if (bindings.size >= 128) {
            val oldest = bindings.values.minByOrNull { it.lastActivityMs }
            oldest?.close()
        }

        val useTunnel = prefs.udpForwardMode == UdpForwardMode.TUNNEL && supportsTunnelUdp
        val timeoutMs = prefs.udpSessionTimeoutSec.coerceIn(10, 120) * 1000
        val created = UdpBinding(
            key = key,
            templateRequest = request,
            targetIp = targetIp.copyOf(4),
            targetPort = targetPort,
            isHelperRedirect = isHelperRedirect,
            useTunnel = useTunnel,
            timeoutMs = timeoutMs
        )

        val prev = bindings.putIfAbsent(key, created)
        val active = if (prev == null) {
            created.start()
            created
        } else {
            prev
        }

        if (active.send(request.payload)) {
            VpnStateHolder.recordUdpForwarded(isHelperRedirect)
        }
    }

    fun sweepIdleBindings(nowMs: Long = System.currentTimeMillis()) {
        for (binding in bindings.values) {
            if (nowMs - binding.lastActivityMs > binding.timeoutMs) {
                binding.close()
            }
        }
    }

    fun closeAll() {
        engineClosed = true
        for (binding in bindings.values) {
            binding.close()
        }
        bindings.clear()
    }

    private fun ipToInt(ip: ByteArray): Int {
        return ((ip[0].toInt() and 0xFF) shl 24) or
            ((ip[1].toInt() and 0xFF) shl 16) or
            ((ip[2].toInt() and 0xFF) shl 8) or
            (ip[3].toInt() and 0xFF)
    }
}
