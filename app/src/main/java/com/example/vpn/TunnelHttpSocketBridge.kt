package com.example.vpn

import android.net.VpnService
import com.example.data.api.VpnFeedApiService
import com.example.data.api.VpnServerDto
import com.example.data.preferences.DnsProvider
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.UnknownHostException
import javax.net.SocketFactory
import okhttp3.Dns

object TunnelHttpSocketBridge {

    fun createApiServiceOverTunnel(
        vpnService: VpnService?,
        server: VpnServerDto,
        dns: DnsProvider,
        sshManager: SshWsTunnelManager?
    ): VpnFeedApiService {
        val isVmess = server.protocol.contains("vmess", ignoreCase = true) ||
            server.protocolLabel.contains("vmess", ignoreCase = true)

        val streamFactory: () -> UpstreamTunnelStream = {
            when {
                sshManager != null -> sshManager.openDirectTcpStream()
                isVmess -> VmessWsStream(vpnService, server)
                else -> VlessWsStream(vpnService, server)
            }
        }

        val dnsIp = dns.primaryIp.trim().ifBlank { "1.1.1.1" }

        val tunnelDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                return resolveARecordOverTunnel(hostname, dnsIp, streamFactory)
                    ?: runCatching { InetAddress.getAllByName(hostname).toList() }.getOrNull()
                    ?: throw UnknownHostException("Unable to resolve $hostname over tunnel")
            }
        }

        val socketFactory = object : SocketFactory() {
            override fun createSocket(): Socket = TunnelBackedSocket(streamFactory)

            override fun createSocket(host: String, port: Int): Socket {
                val resolved = tunnelDns.lookup(host)
                val target = resolved.firstOrNull { it is Inet4Address } ?: resolved.first()
                return TunnelBackedSocket(streamFactory).apply {
                    connect(InetSocketAddress(target, port), 7000)
                }
            }

            override fun createSocket(
                host: String,
                port: Int,
                localHost: InetAddress?,
                localPort: Int
            ): Socket = createSocket(host, port)

            override fun createSocket(host: InetAddress, port: Int): Socket {
                return TunnelBackedSocket(streamFactory).apply {
                    connect(InetSocketAddress(host, port), 7000)
                }
            }

            override fun createSocket(
                address: InetAddress,
                port: Int,
                localAddress: InetAddress?,
                localPort: Int
            ): Socket = createSocket(address, port)
        }

        return VpnFeedApiService.create(
            socketFactory = socketFactory,
            dns = tunnelDns
        )
    }

    private fun resolveARecordOverTunnel(
        hostname: String,
        dnsIp: String,
        streamFactory: () -> UpstreamTunnelStream
    ): List<InetAddress>? {
        if (hostname.all { it.isDigit() || it == '.' }) {
            return runCatching { listOf(InetAddress.getByName(hostname)) }.getOrNull()
        }

        val dnsIpBytes = runCatching { InetAddress.getByName(dnsIp).address }
            .getOrNull()
            ?.takeIf { it.size == 4 }
            ?: byteArrayOf(1, 1, 1, 1)

        val txId = ((System.nanoTime().toInt()) and 0xFFFF).coerceAtLeast(1)
        val dnsQuery = TunnelConnectionVerifier.buildDnsAQuery(hostname, txId)
        val framedQuery = TunnelConnectionVerifier.buildTcpFramedDnsQuery(dnsQuery)

        val stream = streamFactory()
        try {
            if (!stream.connect(dnsIpBytes, 53)) {
                return null
            }
            stream.setReadTimeout(4000)
            stream.write(framedQuery, 0, framedQuery.size)

            val buf = ByteArray(2048)
            val acc = ArrayList<Byte>(512)
            var expectedLen = -1

            while (true) {
                val n = stream.read(buf)
                if (n <= 0) return null
                for (i in 0 until n) {
                    acc.add(buf[i])
                }
                if (expectedLen == -1 && acc.size >= 2) {
                    expectedLen = ((acc[0].toInt() and 0xFF) shl 8) or (acc[1].toInt() and 0xFF)
                    if (expectedLen <= 0 || expectedLen > 4096) return null
                }
                if (expectedLen != -1 && acc.size >= expectedLen + 2) {
                    val resp = ByteArray(expectedLen)
                    for (i in 0 until expectedLen) {
                        resp[i] = acc[i + 2]
                    }
                    return parseARecordsFromDnsResponse(hostname, resp)
                }
            }
        } catch (_: Exception) {
            return null
        } finally {
            runCatching { stream.close() }
        }
    }

    private fun parseARecordsFromDnsResponse(hostname: String, resp: ByteArray): List<InetAddress>? {
        if (resp.size < 12) return null
        val rcode = resp[3].toInt() and 0x0F
        if (rcode != 0) return null

        val qdCount = ((resp[4].toInt() and 0xFF) shl 8) or (resp[5].toInt() and 0xFF)
        val anCount = ((resp[6].toInt() and 0xFF) shl 8) or (resp[7].toInt() and 0xFF)
        if (anCount <= 0) return null

        var pos = 12
        for (i in 0 until qdCount) {
            pos = skipDnsName(resp, pos) ?: return null
            pos += 4
            if (pos > resp.size) return null
        }

        val addresses = ArrayList<InetAddress>()
        for (i in 0 until anCount) {
            val nextPos = skipDnsName(resp, pos) ?: break
            pos = nextPos
            if (pos + 10 > resp.size) break
            val type = ((resp[pos].toInt() and 0xFF) shl 8) or (resp[pos + 1].toInt() and 0xFF)
            val rdLength = ((resp[pos + 8].toInt() and 0xFF) shl 8) or (resp[pos + 9].toInt() and 0xFF)
            pos += 10
            if (pos + rdLength > resp.size) break
            if (type == 1 && rdLength == 4) {
                val ipBytes = resp.copyOfRange(pos, pos + 4)
                val addr = runCatching { InetAddress.getByAddress(hostname, ipBytes) }.getOrNull()
                if (addr != null) {
                    addresses.add(addr)
                }
            }
            pos += rdLength
        }

        return addresses.ifEmpty { null }
    }

    private fun skipDnsName(msg: ByteArray, start: Int): Int? {
        var pos = start
        for (jumps in 0 until 64) {
            if (pos >= msg.size) return null
            val len = msg[pos].toInt() and 0xFF
            if (len == 0) return pos + 1
            if ((len and 0xC0) == 0xC0) {
                return if (pos + 2 <= msg.size) pos + 2 else null
            }
            pos += len + 1
        }
        return null
    }

    private class TunnelBackedSocket(
        private val streamFactory: () -> UpstreamTunnelStream
    ) : Socket() {
        private var stream: UpstreamTunnelStream? = null
        private var connected: Boolean = false
        private var closed: Boolean = false
        private var readTimeoutMs: Int = 10_000
        private var remoteAddr: InetAddress? = null
        private var remotePort: Int = 0

        override fun connect(endpoint: SocketAddress?) {
            connect(endpoint, 7000)
        }

        override fun connect(endpoint: SocketAddress?, timeout: Int) {
            val inet = endpoint as? InetSocketAddress
                ?: throw IOException("Unsupported endpoint: $endpoint")
            val addr = inet.address
                ?: throw UnknownHostException(inet.hostString)
            val raw = addr.address
            if (raw.size != 4) {
                throw IOException("IPv4 target required for tunnel socket")
            }

            val created = streamFactory()
            if (!created.connect(raw, inet.port)) {
                runCatching { created.close() }
                throw IOException("Tunnel connect failed for ${inet.hostString}:${inet.port}")
            }
            created.setReadTimeout(readTimeoutMs.coerceAtLeast(1000))
            stream = created
            remoteAddr = addr
            remotePort = inet.port
            connected = true
        }

        override fun isConnected(): Boolean = connected && !closed

        override fun isClosed(): Boolean = closed

        override fun getInetAddress(): InetAddress? = remoteAddr

        override fun getPort(): Int = remotePort

        override fun setSoTimeout(timeout: Int) {
            readTimeoutMs = timeout
            stream?.setReadTimeout(timeout.coerceAtLeast(1000))
        }

        override fun getSoTimeout(): Int = readTimeoutMs

        override fun getInputStream(): InputStream {
            val s = stream ?: throw IOException("Socket not connected")
            return object : InputStream() {
                override fun read(): Int {
                    val one = ByteArray(1)
                    val n = read(one, 0, 1)
                    return if (n <= 0) -1 else (one[0].toInt() and 0xFF)
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (len == 0) return 0
                    val tmp = ByteArray(len)
                    val n = s.read(tmp)
                    if (n <= 0) return -1
                    System.arraycopy(tmp, 0, b, off, n)
                    return n
                }
            }
        }

        override fun getOutputStream(): OutputStream {
            val s = stream ?: throw IOException("Socket not connected")
            return object : OutputStream() {
                override fun write(b: Int) {
                    write(byteArrayOf(b.toByte()), 0, 1)
                }

                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (len <= 0) return
                    s.write(b, off, len)
                }
            }
        }

        override fun shutdownOutput() {
            stream?.halfCloseWrite()
        }

        override fun close() {
            if (!closed) {
                closed = true
                runCatching { stream?.close() }
                stream = null
            }
        }
    }
}
