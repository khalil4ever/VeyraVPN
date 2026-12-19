package com.example.vpn

import android.net.VpnService
import com.example.data.api.VpnServerDto
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.UUID

interface UpstreamTunnelStream {
    val isGatewayReachable: Boolean
        get() = true

    fun connect(dstIp: ByteArray, dstPort: Int): Boolean

    fun write(data: ByteArray, offset: Int, len: Int)

    fun read(out: ByteArray): Int

    fun setReadTimeout(timeoutMs: Int) {}

    fun halfCloseWrite() {}

    fun close()
}

class DirectProtectedStream(
    private val vpnService: VpnService,
) : UpstreamTunnelStream {
    private var socket: Socket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    override fun connect(dstIp: ByteArray, dstPort: Int): Boolean {
        return try {
            val s = Socket()
            vpnService.protect(s)
            s.tcpNoDelay = true
            s.soTimeout = 120_000
            s.connect(InetSocketAddress(InetAddress.getByAddress(dstIp), dstPort), 5000)
            socket = s
            input = s.getInputStream()
            output = s.getOutputStream()
            true
        } catch (_: Exception) {
            close()
            false
        }
    }

    override fun write(data: ByteArray, offset: Int, len: Int) {
        val os = output ?: throw EOFException("Socket closed")
        os.write(data, offset, len)
        os.flush()
    }

    override fun read(out: ByteArray): Int {
        val ins = input ?: return -1
        return ins.read(out)
    }

    override fun halfCloseWrite() {
        runCatching { socket?.shutdownOutput() }
    }

    override fun close() {
        runCatching { socket?.close() }
        socket = null
        input = null
        output = null
    }
}

class VlessWsStream(
    private val vpnService: VpnService?,
    private val server: VpnServerDto,
    private var preUpgradedConnection: PayloadHandshakeHelper.UpgradedConnection? = null,
    private val socketPool: UpgradedSocketPool? = null,
    private val command: Byte = 0x01,
) : UpstreamTunnelStream {
    private var socket: Socket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    @Volatile
    private var gatewayUpgraded: Boolean = false

    override val isGatewayReachable: Boolean
        get() = gatewayUpgraded

    private var dstIp: ByteArray = ByteArray(4)
    private var dstPort: Int = 0
    private var vlessHeaderSent: Boolean = false
    private var vlessResponseHeaderParsed: Boolean = false
    private var leftoverFrameBytes: ByteArray = ByteArray(0)
    private var leftoverOffset: Int = 0
    private val writeLock = Any()
    private val rng = SecureRandom()

    override fun setReadTimeout(timeoutMs: Int) {
        runCatching {
            socket?.soTimeout = timeoutMs
        }
    }

    override fun connect(dstIp: ByteArray, dstPort: Int): Boolean {
        this.dstIp = dstIp.copyOf(4)
        this.dstPort = dstPort
        this.gatewayUpgraded = false

        val pre = preUpgradedConnection
        preUpgradedConnection = null

        return try {
            val upgraded = pre
                ?: socketPool?.acquireOrOpen(7000)
                ?: PayloadHandshakeHelper.openUpgradedSocket(server, vpnService, 7000)
                ?: return false

            val activeSocket = upgraded.socket
            activeSocket.keepAlive = true
            activeSocket.soTimeout = 120_000
            socket = activeSocket
            input = upgraded.inputStream
            output = activeSocket.getOutputStream()
            gatewayUpgraded = true
            true
        } catch (_: Exception) {
            close()
            false
        }
    }

    override fun write(data: ByteArray, offset: Int, len: Int) {
        if (len <= 0) return
        val os = output ?: throw EOFException("Stream closed")

        synchronized(writeLock) {
            val framePayload = if (!vlessHeaderSent) {
                vlessHeaderSent = true
                val header = buildVlessRequestHeader()
                ByteArray(header.size + len).apply {
                    System.arraycopy(header, 0, this, 0, header.size)
                    System.arraycopy(data, offset, this, header.size, len)
                }
            } else {
                data.copyOfRange(offset, offset + len)
            }
            sendWebSocketFrame(os, 0x82, framePayload)
        }
    }

    private fun buildVlessRequestHeader(): ByteArray {
        val uuid = UUID.fromString(server.uuidOrUsername.trim())
        val bb = ByteBuffer.allocate(26)
        bb.put(0x00)
        bb.putLong(uuid.mostSignificantBits)
        bb.putLong(uuid.leastSignificantBits)
        bb.put(0x00)
        bb.put(command)
        bb.putShort(dstPort.toShort())
        bb.put(0x01)
        bb.put(dstIp, 0, 4)
        return bb.array()
    }

    private fun sendWebSocketFrame(os: OutputStream, opcode: Int, payload: ByteArray) {
        val len = payload.size
        val mask = ByteArray(4)
        rng.nextBytes(mask)

        val hdr = ByteArrayOutputStream(14)
        hdr.write(opcode)
        when {
            len < 126 -> hdr.write(len or 0x80)
            len <= 65535 -> {
                hdr.write(126 or 0x80)
                hdr.write((len ushr 8) and 0xFF)
                hdr.write(len and 0xFF)
            }

            else -> {
                hdr.write(127 or 0x80)
                val longLen = len.toLong()
                for (shift in 56 downTo 0 step 8) {
                    hdr.write(((longLen ushr shift) and 0xFFL).toInt())
                }
            }
        }
        hdr.write(mask)

        val maskedPayload = ByteArray(len)
        for (i in 0 until len) {
            maskedPayload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
        }

        os.write(hdr.toByteArray())
        os.write(maskedPayload)
        os.flush()
    }

    override fun read(out: ByteArray): Int {
        if (leftoverOffset < leftoverFrameBytes.size) {
            val avail = leftoverFrameBytes.size - leftoverOffset
            val copyLen = minOf(avail, out.size)
            System.arraycopy(leftoverFrameBytes, leftoverOffset, out, 0, copyLen)
            leftoverOffset += copyLen
            if (leftoverOffset >= leftoverFrameBytes.size) {
                leftoverFrameBytes = ByteArray(0)
                leftoverOffset = 0
            }
            return copyLen
        }

        val bis = input ?: return -1
        while (true) {
            val b1 = bis.read()
            if (b1 == -1) return -1
            val b2 = bis.read()
            if (b2 == -1) return -1

            val opcode = b1 and 0x0F
            val masked = (b2 and 0x80) != 0
            var frameLen = (b2 and 0x7F).toLong()
            if (frameLen == 126L) {
                val hi = bis.read()
                val lo = bis.read()
                if (hi == -1 || lo == -1) return -1
                frameLen = ((hi shl 8) or lo).toLong()
            } else if (frameLen == 127L) {
                var acc = 0L
                for (i in 0 until 8) {
                    val b = bis.read()
                    if (b == -1) return -1
                    acc = (acc shl 8) or b.toLong()
                }
                frameLen = acc
            }

            if (frameLen < 0L || frameLen > 4L * 1024L * 1024L) {
                return -1
            }

            val maskKey = if (masked) {
                ByteArray(4).also { readFully(bis, it) }
            } else {
                null
            }

            val payload = ByteArray(frameLen.toInt())
            if (payload.isNotEmpty()) {
                readFully(bis, payload)
                if (maskKey != null) {
                    for (i in payload.indices) {
                        payload[i] = (payload[i].toInt() xor maskKey[i and 3].toInt()).toByte()
                    }
                }
            }

            when (opcode) {
                0, 1, 2 -> {
                    var startOffset = 0
                    if (!vlessResponseHeaderParsed) {
                        if (payload.size < 2) continue
                        val addonLen = payload[1].toInt() and 0xFF
                        startOffset = 2 + addonLen
                        vlessResponseHeaderParsed = true
                        if (startOffset >= payload.size) continue
                    }
                    val usefulLen = payload.size - startOffset
                    if (usefulLen <= 0) continue
                    val copyLen = minOf(usefulLen, out.size)
                    System.arraycopy(payload, startOffset, out, 0, copyLen)
                    if (copyLen < usefulLen) {
                        leftoverFrameBytes = payload
                        leftoverOffset = startOffset + copyLen
                    }
                    return copyLen
                }

                8 -> return -1
                9 -> {
                    output?.let { os ->
                        synchronized(writeLock) {
                            sendWebSocketFrame(os, 0x8A, payload)
                        }
                    }
                }

                10 -> Unit
            }
        }
    }

    private fun readFully(ins: InputStream, dest: ByteArray) {
        var off = 0
        while (off < dest.size) {
            val r = ins.read(dest, off, dest.size - off)
            if (r == -1) {
                throw EOFException("Unexpected EOF in WebSocket frame")
            }
            off += r
        }
    }

    override fun halfCloseWrite() {}

    override fun close() {
        runCatching { socket?.close() }
        socket = null
        input = null
        output = null
    }
}
