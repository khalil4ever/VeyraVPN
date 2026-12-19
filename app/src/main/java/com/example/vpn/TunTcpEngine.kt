package com.example.vpn

import android.net.VpnService
import com.example.data.api.VpnServerDto
import java.util.TreeMap
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

class TunTcpEngine(
    private val vpnService: VpnService,
    private val server: VpnServerDto,
    private val scope: CoroutineScope,
    private val writeToTun: (ByteArray) -> Unit,
    private val sshTunnelManager: SshWsTunnelManager? = null,
    private val socketPool: UpgradedSocketPool? = null,
    private val onGatewayUnreachable: () -> Unit = {}
) {
    private var consecutiveGatewayFailures: Int = 0
    private val failureLock = Any()
    private val sessions = ConcurrentHashMap<TcpKey, TcpSession>()

    private enum class TcpState {
        SYN_RECEIVED,
        ESTABLISHED,
        CLOSING,
        CLOSED
    }

    private data class TcpKey(
        val srcIp: Int,
        val srcPort: Int,
        val dstIp: Int,
        val dstPort: Int
    )

    fun resetGatewayFailures() {
        synchronized(failureLock) {
            consecutiveGatewayFailures = 0
        }
    }

    private inner class TcpSession(
        val key: TcpKey,
        val clientIp: ByteArray,
        val remoteIp: ByteArray,
        val clientPort: Int,
        val remotePort: Int,
        val initialClientSeq: Long
    ) {
        @Volatile
        var state: TcpState = TcpState.SYN_RECEIVED

        var clientNextSeq: Long = (initialClientSeq + 1L) and 0xFFFFFFFFL
        val initialServerSeq: Long = Random.nextLong(1000L, 1_879_048_192L)
        var serverSeq: Long = initialServerSeq
        var lastActivityMs: Long = System.currentTimeMillis()
        var clientFinProcessed: Boolean = false
        val outOfOrder = TreeMap<Long, ByteArray>()
        val sessionLock = Any()
        var upstream: UpstreamTunnelStream? = null
        val writeQueue = Channel<ByteArray>(Channel.UNLIMITED)

        fun startConnect() {
            scope.launch(Dispatchers.IO) {
                val stream = createUpstreamStream()
                val ok = stream.connect(remoteIp, remotePort)
                if (!ok || state == TcpState.CLOSED) {
                    val wasClosed = state == TcpState.CLOSED
                    val gatewayAlive = stream.isGatewayReachable
                    stream.close()
                    writeQueue.close()
                    if (!wasClosed) {
                        sendRstAck()
                    }
                    removeSession()
                    if (
                        !wasClosed &&
                        !ok &&
                        !gatewayAlive &&
                        (stream is VlessWsStream || stream is VmessWsStream || sshTunnelManager != null)
                    ) {
                        val dropped = synchronized(failureLock) {
                            consecutiveGatewayFailures++
                            consecutiveGatewayFailures >= 15
                        }
                        if (dropped) {
                            onGatewayUnreachable()
                        }
                    } else if (gatewayAlive) {
                        synchronized(failureLock) {
                            consecutiveGatewayFailures = 0
                        }
                    }
                    return@launch
                }

                if (stream is VlessWsStream || stream is VmessWsStream || sshTunnelManager != null) {
                    synchronized(failureLock) {
                        consecutiveGatewayFailures = 0
                    }
                }

                val closedDuringConnect = synchronized(sessionLock) {
                    if (state == TcpState.CLOSED) {
                        stream.close()
                        writeQueue.close()
                        true
                    } else {
                        upstream = stream
                        val synAck = IpPacketHelper.buildIpv4TcpPacket(
                            srcIp = remoteIp,
                            dstIp = clientIp,
                            srcPort = remotePort,
                            dstPort = clientPort,
                            seqNum = serverSeq,
                            ackNum = clientNextSeq,
                            flags = IpPacketHelper.TCP_SYN or IpPacketHelper.TCP_ACK,
                            mss = 1360
                        )
                        serverSeq = (serverSeq + 1L) and 0xFFFFFFFFL
                        state = TcpState.ESTABLISHED
                        writeToTun(synAck)
                        VpnStateHolder.recordRx(synAck.size)
                        false
                    }
                }
                if (closedDuringConnect) {
                    removeSession()
                    return@launch
                }

                scope.launch(Dispatchers.IO) {
                    try {
                        for (chunk in writeQueue) {
                            if (chunk.isEmpty()) {
                                stream.halfCloseWrite()
                                break
                            }
                            stream.write(chunk, 0, chunk.size)
                        }
                    } catch (_: Exception) {
                        synchronized(sessionLock) {
                            if (state != TcpState.CLOSED) {
                                sendRstAck()
                            }
                            closeInternal()
                            removeSession()
                        }
                    }
                }

                readFromUpstreamLoop(stream)
            }
        }

        fun resendSynAck() {
            synchronized(sessionLock) {
                if (state == TcpState.ESTABLISHED && serverSeq == ((initialServerSeq + 1L) and 0xFFFFFFFFL)) {
                    val synAck = IpPacketHelper.buildIpv4TcpPacket(
                        srcIp = remoteIp,
                        dstIp = clientIp,
                        srcPort = remotePort,
                        dstPort = clientPort,
                        seqNum = initialServerSeq,
                        ackNum = clientNextSeq,
                        flags = IpPacketHelper.TCP_SYN or IpPacketHelper.TCP_ACK,
                        mss = 1360
                    )
                    writeToTun(synAck)
                }
            }
        }

        private fun readFromUpstreamLoop(stream: UpstreamTunnelStream) {
            val buf = ByteArray(1360)
            try {
                while (state == TcpState.ESTABLISHED || state == TcpState.CLOSING) {
                    val n = stream.read(buf)
                    if (n == -1) break
                    if (n == 0) continue

                    val shouldBreak = synchronized(sessionLock) {
                        if (state == TcpState.CLOSED) {
                            true
                        } else {
                            lastActivityMs = System.currentTimeMillis()
                            val dataPkt = IpPacketHelper.buildIpv4TcpPacket(
                                srcIp = remoteIp,
                                dstIp = clientIp,
                                srcPort = remotePort,
                                dstPort = clientPort,
                                seqNum = serverSeq,
                                ackNum = clientNextSeq,
                                flags = IpPacketHelper.TCP_PSH or IpPacketHelper.TCP_ACK,
                                payload = buf,
                                payloadOffset = 0,
                                payloadLength = n
                            )
                            serverSeq = (serverSeq + n.toLong()) and 0xFFFFFFFFL
                            writeToTun(dataPkt)
                            VpnStateHolder.recordRx(dataPkt.size)
                            false
                        }
                    }
                    if (shouldBreak) break
                }
            } catch (_: Exception) {
                // Upstream read ended
            } finally {
                synchronized(sessionLock) {
                    if (state != TcpState.CLOSED) {
                        val finPkt = IpPacketHelper.buildIpv4TcpPacket(
                            srcIp = remoteIp,
                            dstIp = clientIp,
                            srcPort = remotePort,
                            dstPort = clientPort,
                            seqNum = serverSeq,
                            ackNum = clientNextSeq,
                            flags = IpPacketHelper.TCP_FIN or IpPacketHelper.TCP_ACK
                        )
                        serverSeq = (serverSeq + 1L) and 0xFFFFFFFFL
                        state = TcpState.CLOSING
                        writeToTun(finPkt)
                        VpnStateHolder.recordRx(finPkt.size)
                    }
                    closeInternal()
                }
                removeSession()
            }
        }

        fun onClientPacket(pkt: IpPacketHelper.TcpPacket) {
            synchronized(sessionLock) {
                lastActivityMs = System.currentTimeMillis()
                if (state == TcpState.CLOSED) return

                if ((pkt.flags and IpPacketHelper.TCP_RST) != 0) {
                    closeInternal()
                    removeSession()
                    return
                }

                if (pkt.payload.isNotEmpty() && upstream != null && !clientFinProcessed) {
                    val cmp = compareSeq(pkt.seqNum, clientNextSeq)
                    if (cmp == 0) {
                        writeQueue.trySend(pkt.payload)
                        clientNextSeq = (clientNextSeq + pkt.payload.size.toLong()) and 0xFFFFFFFFL
                        drainOutOfOrder()
                        sendAck()
                    } else {
                        if (cmp > 0 && outOfOrder.size < 32) {
                            outOfOrder[pkt.seqNum] = pkt.payload
                        }
                        sendAck()
                    }
                }

                if ((pkt.flags and IpPacketHelper.TCP_FIN) != 0) {
                    if (
                        !clientFinProcessed &&
                        ((pkt.seqNum + pkt.payload.size.toLong()) and 0xFFFFFFFFL) == clientNextSeq
                    ) {
                        clientNextSeq = (clientNextSeq + 1L) and 0xFFFFFFFFL
                        clientFinProcessed = true
                        writeQueue.trySend(ByteArray(0))
                    }
                    sendAck()
                    if (state == TcpState.ESTABLISHED) {
                        state = TcpState.CLOSING
                    }
                }
            }
        }

        private fun drainOutOfOrder() {
            while (outOfOrder.isNotEmpty()) {
                val first = outOfOrder.firstEntry() ?: return
                val seqKey = first.key
                val payload = first.value
                if (seqKey == clientNextSeq && payload != null) {
                    outOfOrder.remove(seqKey)
                    writeQueue.trySend(payload)
                    clientNextSeq = (clientNextSeq + payload.size.toLong()) and 0xFFFFFFFFL
                } else {
                    return
                }
            }
        }

        private fun sendAck() {
            val ackPkt = IpPacketHelper.buildIpv4TcpPacket(
                srcIp = remoteIp,
                dstIp = clientIp,
                srcPort = remotePort,
                dstPort = clientPort,
                seqNum = serverSeq,
                ackNum = clientNextSeq,
                flags = IpPacketHelper.TCP_ACK
            )
            writeToTun(ackPkt)
        }

        private fun sendRstAck() {
            val rstPkt = IpPacketHelper.buildIpv4TcpPacket(
                srcIp = remoteIp,
                dstIp = clientIp,
                srcPort = remotePort,
                dstPort = clientPort,
                seqNum = serverSeq,
                ackNum = clientNextSeq,
                flags = IpPacketHelper.TCP_RST or IpPacketHelper.TCP_ACK
            )
            writeToTun(rstPkt)
        }

        fun closeInternal() {
            state = TcpState.CLOSED
            outOfOrder.clear()
            writeQueue.close()
            runCatching { upstream?.close() }
            upstream = null
        }

        private fun removeSession() {
            sessions.remove(key, this)
        }
    }

    fun handlePacket(pkt: IpPacketHelper.TcpPacket) {
        val key = TcpKey(
            srcIp = ipToInt(pkt.srcIp),
            srcPort = pkt.srcPort,
            dstIp = ipToInt(pkt.dstIp),
            dstPort = pkt.dstPort
        )
        val isSynOnly = (pkt.flags and IpPacketHelper.TCP_SYN) != 0 &&
            (pkt.flags and IpPacketHelper.TCP_ACK) == 0

        if (isSynOnly) {
            val existing = sessions[key]
            if (existing != null && existing.initialClientSeq == pkt.seqNum && existing.state != TcpState.CLOSED) {
                if (existing.state == TcpState.ESTABLISHED) {
                    existing.resendSynAck()
                }
                return
            }
            sessions.remove(key)?.closeInternal()
            val session = TcpSession(
                key = key,
                clientIp = pkt.srcIp,
                remoteIp = pkt.dstIp,
                clientPort = pkt.srcPort,
                remotePort = pkt.dstPort,
                initialClientSeq = pkt.seqNum
            )
            sessions[key] = session
            session.startConnect()
            return
        }

        sessions[key]?.onClientPacket(pkt)
    }

    fun sweepIdleSessions(maxIdleMs: Long = 180_000L) {
        val cutoff = System.currentTimeMillis() - maxIdleMs
        val it = sessions.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            if (entry.value.lastActivityMs < cutoff) {
                entry.value.closeInternal()
                it.remove()
            }
        }
    }

    fun closeAll() {
        for (session in sessions.values) {
            session.closeInternal()
        }
        sessions.clear()
    }

    private fun createUpstreamStream(): UpstreamTunnelStream {
        if (sshTunnelManager != null) {
            return sshTunnelManager.openDirectTcpStream()
        }
        val isVless = server.protocol.contains("vless", ignoreCase = true) ||
            server.protocolLabel.contains("vless", ignoreCase = true)
        val isVmess = server.protocol.contains("vmess", ignoreCase = true) ||
            server.protocolLabel.contains("vmess", ignoreCase = true)
        val validUuid = runCatching { UUID.fromString(server.uuidOrUsername.trim()) }.isSuccess

        return when {
            isVless && validUuid -> VlessWsStream(
                vpnService = vpnService,
                server = server,
                socketPool = socketPool
            )
            isVmess && validUuid -> VmessWsStream(
                vpnService = vpnService,
                server = server,
                socketPool = socketPool
            )
            else -> DirectProtectedStream(vpnService)
        }
    }

    private fun ipToInt(ip: ByteArray): Int {
        return ((ip[0].toInt() and 0xFF) shl 24) or
            ((ip[1].toInt() and 0xFF) shl 16) or
            ((ip[2].toInt() and 0xFF) shl 8) or
            (ip[3].toInt() and 0xFF)
    }

    private fun compareSeq(a: Long, b: Long): Int {
        val diff = ((a - b) and 0xFFFFFFFFL).toInt()
        return when {
            diff == 0 -> 0
            diff > 0 -> 1
            else -> -1
        }
    }
}
