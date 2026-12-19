package com.example.vpn

import android.net.VpnService
import com.example.data.api.VpnServerDto
import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SocketFactory
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.net.SocketTimeoutException

class SshWsTunnelManager(
    private val vpnService: VpnService?,
    private val server: VpnServerDto,
) {
    @Volatile
    private var session: Session? = null

    @Volatile
    private var activeSocket: Socket? = null

    @Volatile
    private var cancelled: Boolean = false

    private val connectLock = Any()

    var lastLatencyMs: Int? = null
        private set

    @Volatile
    var lastErrorMessage: String? = null
        private set

    fun connectSession(): Boolean {
        synchronized(connectLock) {
            if (cancelled) return false
            val existing = session
            if (existing != null && existing.isConnected) {
                return true
            }

            lastErrorMessage = null
            runCatching { session?.disconnect() }
            runCatching { activeSocket?.close() }
            session = null
            activeSocket = null

            val upgraded = PayloadHandshakeHelper.openUpgradedSocket(
                server = server,
                vpnService = vpnService,
                timeoutMs = 7000,
                onSocketCreated = { sock ->
                    activeSocket = sock
                    if (cancelled) {
                        runCatching { sock.close() }
                    }
                },
            )
            if (upgraded == null) {
                lastErrorMessage = "Could not reach server or WebSocket handshake failed."
                return false
            }

            if (cancelled) {
                runCatching { upgraded.socket.close() }
                return false
            }

            lastLatencyMs = upgraded.rttMs
            val upgradedSocket = upgraded.socket
            val upgradedInput = upgraded.inputStream
            activeSocket = upgradedSocket

            return try {
                upgradedSocket.keepAlive = true
                upgradedSocket.soTimeout = 30_000

                val jsch = JSch()
                val host = server.serverHost.ifBlank { server.effectiveEndpointHost }
                val port = if (server.serverPort > 0) server.serverPort else server.effectiveEndpointPort
                val user = server.uuidOrUsername.ifBlank { "root" }
                val secret = server.passwordOrSecret

                val sshSession = jsch.getSession(user, host, port).apply {
                    setPassword(secret)
                    setConfig("StrictHostKeyChecking", "no")
                    setConfig("PreferredAuthentications", "password,keyboard-interactive")
                    setConfig("compression.s2c", "none")
                    setConfig("compression.c2s", "none")
                    serverAliveInterval = 10_000
                    serverAliveCountMax = 4
                    userInfo = object : UserInfo, UIKeyboardInteractive {
                        override fun getPassphrase(): String? = null
                        override fun getPassword(): String = secret
                        override fun promptPassword(message: String?): Boolean = true
                        override fun promptPassphrase(message: String?): Boolean = false
                        override fun promptYesNo(message: String?): Boolean = true
                        override fun showMessage(message: String?) {}
                        override fun promptKeyboardInteractive(
                            destination: String?,
                            name: String?,
                            instruction: String?,
                            prompt: Array<out String>?,
                            echo: BooleanArray?,
                        ): Array<String> = Array(prompt?.size ?: 0) { secret }
                    }
                    setSocketFactory(
                        object : SocketFactory {
                            override fun createSocket(h: String?, p: Int): Socket = upgradedSocket
                            override fun getInputStream(socket: Socket): InputStream = upgradedInput
                            override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
                        },
                    )
                }

                sshSession.connect(12_000)

                if (cancelled) {
                    runCatching { sshSession.disconnect() }
                    runCatching { upgradedSocket.close() }
                    false
                } else {
                    upgradedSocket.soTimeout = 0
                    session = sshSession
                    true
                }
            } catch (e: Exception) {
                val msg = e.message.orEmpty()
                lastErrorMessage = when {
                    msg.contains("Auth fail", ignoreCase = true) ||
                        msg.contains("authentication", ignoreCase = true) ->
                        "SSH authentication was rejected by the server."

                    msg.contains("timeout", ignoreCase = true) || e is SocketTimeoutException ->
                        "SSH login timed out."

                    else -> "SSH handshake failed or connection was closed."
                }
                runCatching { upgradedSocket.close() }
                activeSocket = null
                session = null
                false
            }
        }
    }

    fun isConnected(): Boolean {
        if (cancelled) return false
        val current = session
        return current != null && current.isConnected
    }

    fun openDirectTcpStream(): UpstreamTunnelStream = SshDirectTcpStream()

    fun disconnect() {
        cancelled = true
        runCatching { session?.disconnect() }
        runCatching { activeSocket?.close() }
        session = null
        activeSocket = null
    }

    private inner class SshDirectTcpStream : UpstreamTunnelStream {
        private var channel: ChannelDirectTCPIP? = null
        private var input: InputStream? = null
        private var output: OutputStream? = null

        override val isGatewayReachable: Boolean
            get() = this@SshWsTunnelManager.isConnected()

        override fun connect(dstIp: ByteArray, dstPort: Int): Boolean {
            if (cancelled) return false
            val targetHost = InetAddress.getByAddress(dstIp).hostAddress ?: return false

            for (attempt in 0 until 2) {
                if (cancelled) break
                val activeSession = session?.takeIf { it.isConnected }
                    ?: if (connectSession()) session else null

                if (activeSession == null || !activeSession.isConnected) {
                    return false
                }

                try {
                    val ch = activeSession.openChannel("direct-tcpip") as ChannelDirectTCPIP
                    ch.setHost(targetHost)
                    ch.setPort(dstPort)
                    val ins = ch.inputStream
                    val os = ch.outputStream
                    ch.connect(8000)
                    channel = ch
                    input = ins
                    output = os
                    return true
                } catch (_: Exception) {
                    close()
                    if (attempt != 0 || activeSession.isConnected) {
                        return false
                    }
                }
            }
            return false
        }

        override fun write(data: ByteArray, offset: Int, len: Int) {
            val os = output ?: throw EOFException("SSH channel closed")
            os.write(data, offset, len)
            os.flush()
        }

        override fun read(out: ByteArray): Int {
            val ins = input ?: return -1
            return ins.read(out)
        }

        override fun halfCloseWrite() {
            runCatching { output?.flush() }
            runCatching { output?.close() }
        }

        override fun close() {
            runCatching { channel?.disconnect() }
            channel = null
            input = null
            output = null
        }
    }
}
