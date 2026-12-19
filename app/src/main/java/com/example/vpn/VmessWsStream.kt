package com.example.vpn

import android.net.VpnService
import com.example.data.api.VpnServerDto
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.security.SecureRandom
import java.util.UUID

class VmessWsStream(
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
    private var sealedRequest: VmessCrypto.SealedVmessRequest? = null
    private var vmessHeaderSent: Boolean = false
    private var writeChunkIndex: Int = 0
    private var writeClosed: Boolean = false
    private var respHeaderParsed: Boolean = false
    private var respKey: ByteArray = ByteArray(0)
    private var respIv: ByteArray = ByteArray(0)
    private var readChunkIndex: Int = 0
    private var wsCarry: ByteArray = ByteArray(0)
    private var wsCarryOff: Int = 0
    private var plainLeftover: ByteArray = ByteArray(0)
    private var plainLeftoverOff: Int = 0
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

        val uuid = runCatching {
            UUID.fromString(server.uuidOrUsername.trim())
        }.getOrNull()
        if (uuid == null) {
            runCatching { pre?.socket?.close() }
            return false
        }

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

            val req = VmessCrypto.buildAeadTcpRequestHeader(
                uuid = uuid,
                dstIp = this.dstIp,
                dstPort = this.dstPort,
                rng = rng,
                command = command,
            )
            sealedRequest = req
            respKey = VmessCrypto.sha256(req.reqBodyKey).copyOf(16)
            respIv = VmessCrypto.sha256(req.reqBodyIv).copyOf(16)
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
        val req = sealedRequest ?: throw EOFException("VMess session not initialized")

        synchronized(writeLock) {
            if (writeClosed) {
                throw EOFException("Stream write closed")
            }

            val buf = ByteArrayOutputStream(len + 128)
            if (!vmessHeaderSent) {
                vmessHeaderSent = true
                buf.write(req.sealedHeaderBytes)
            }

            var pos = offset
            val end = offset + len
            while (pos < end) {
                val chunkSize = minOf(8192, end - pos)
                val plainChunk = data.copyOfRange(pos, pos + chunkSize)
                val nonce = VmessCrypto.chunkNonce(req.reqBodyIv, writeChunkIndex)
                writeChunkIndex = (writeChunkIndex + 1) and 0xFFFF
                val encrypted = VmessCrypto.aesGcmEncrypt(req.reqBodyKey, nonce, plainChunk)
                buf.write((encrypted.size ushr 8) and 0xFF)
                buf.write(encrypted.size and 0xFF)
                buf.write(encrypted)
                pos += chunkSize
            }

            sendWebSocketFrame(os, 0x82, buf.toByteArray())
        }
    }

    override fun halfCloseWrite() {
        val os = output ?: return
        val req = sealedRequest ?: return
        synchronized(writeLock) {
            if (!writeClosed && vmessHeaderSent) {
                writeClosed = true
                runCatching {
                    val nonce = VmessCrypto.chunkNonce(req.reqBodyIv, writeChunkIndex)
                    writeChunkIndex = (writeChunkIndex + 1) and 0xFFFF
                    val eofTag = VmessCrypto.aesGcmEncrypt(req.reqBodyKey, nonce, ByteArray(0))
                    val frame = ByteArray(2 + eofTag.size)
                    frame[0] = ((eofTag.size ushr 8) and 0xFF).toByte()
                    frame[1] = (eofTag.size and 0xFF).toByte()
                    System.arraycopy(eofTag, 0, frame, 2, eofTag.size)
                    sendWebSocketFrame(os, 0x82, frame)
                }
            }
        }
    }

    override fun read(out: ByteArray): Int {
        if (plainLeftoverOff < plainLeftover.size) {
            val avail = plainLeftover.size - plainLeftoverOff
            val copyLen = minOf(avail, out.size)
            System.arraycopy(plainLeftover, plainLeftoverOff, out, 0, copyLen)
            plainLeftoverOff += copyLen
            if (plainLeftoverOff >= plainLeftover.size) {
                plainLeftover = ByteArray(0)
                plainLeftoverOff = 0
            }
            return copyLen
        }

        val req = sealedRequest ?: return -1
        if (!respHeaderParsed) {
            if (!readAndVerifyResponseHeader(req.respAuth)) {
                return -1
            }
            respHeaderParsed = true
        }

        val lenBytes = readStreamBytes(2) ?: return -1
        val chunkLen = ((lenBytes[0].toInt() and 0xFF) shl 8) or (lenBytes[1].toInt() and 0xFF)
        if (chunkLen <= 0 || chunkLen > 65535) return -1
        val encChunk = readStreamBytes(chunkLen) ?: return -1

        val nonce = VmessCrypto.chunkNonce(respIv, readChunkIndex)
        readChunkIndex = (readChunkIndex + 1) and 0xFFFF

        return try {
            val plain = VmessCrypto.aesGcmDecrypt(respKey, nonce, encChunk)
            if (plain.isEmpty()) return -1
            val copyLen = minOf(plain.size, out.size)
            System.arraycopy(plain, 0, out, 0, copyLen)
            if (copyLen < plain.size) {
                plainLeftover = plain
                plainLeftoverOff = copyLen
            }
            copyLen
        } catch (_: Exception) {
            -1
        }
    }

    private fun readAndVerifyResponseHeader(expectedAuth: Byte): Boolean {
        val encLen = readStreamBytes(18) ?: return false
        val lenKey = VmessCrypto.kdf16(respKey, VmessCrypto.SALT_RESP_LEN_KEY)
        val lenIv = VmessCrypto.kdf12(respIv, VmessCrypto.SALT_RESP_LEN_IV)
        val lenPlain = try {
            VmessCrypto.aesGcmDecrypt(lenKey, lenIv, encLen)
        } catch (_: Exception) {
            return false
        }
        if (lenPlain.size != 2) return false

        val hdrLen = ((lenPlain[0].toInt() and 0xFF) shl 8) or (lenPlain[1].toInt() and 0xFF)
        if (hdrLen < 4 || hdrLen > 4096) return false
        val encHdr = readStreamBytes(hdrLen + 16) ?: return false

        val hdrKey = VmessCrypto.kdf16(respKey, VmessCrypto.SALT_RESP_KEY)
        val hdrIv = VmessCrypto.kdf12(respIv, VmessCrypto.SALT_RESP_IV)
        val hdrPlain = try {
            VmessCrypto.aesGcmDecrypt(hdrKey, hdrIv, encHdr)
        } catch (_: Exception) {
            return false
        }
        return hdrPlain.isNotEmpty() && hdrPlain[0] == expectedAuth
    }

    private fun readStreamBytes(count: Int): ByteArray? {
        val out = ByteArray(count)
        var filled = 0
        while (filled < count) {
            if (wsCarryOff >= wsCarry.size) {
                val nextFrame = readNextWebSocketDataFrame() ?: return null
                wsCarry = nextFrame
                wsCarryOff = 0
            }
            val avail = wsCarry.size - wsCarryOff
            val take = minOf(avail, count - filled)
            System.arraycopy(wsCarry, wsCarryOff, out, filled, take)
            wsCarryOff += take
            filled += take
        }
        return out
    }

    private fun readNextWebSocketDataFrame(): ByteArray? {
        val bis = input ?: return null
        while (true) {
            val b1 = bis.read()
            if (b1 == -1) return null
            val b2 = bis.read()
            if (b2 == -1) return null

            val opcode = b1 and 0x0F
            val masked = (b2 and 0x80) != 0
            var frameLen = (b2 and 0x7F).toLong()
            if (frameLen == 126L) {
                val hi = bis.read()
                val lo = bis.read()
                if (hi == -1 || lo == -1) return null
                frameLen = ((hi shl 8) or lo).toLong()
            } else if (frameLen == 127L) {
                var acc = 0L
                for (i in 0 until 8) {
                    val b = bis.read()
                    if (b == -1) return null
                    acc = (acc shl 8) or b.toLong()
                }
                frameLen = acc
            }

            if (frameLen < 0L || frameLen > 4L * 1024L * 1024L) {
                return null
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
                    if (payload.isNotEmpty()) return payload
                }

                8 -> return null
                9 -> {
                    output?.let { os ->
                        synchronized(writeLock) {
                            sendWebSocketFrame(os, 0x8A, payload)
                        }
                    }
                }
            }
        }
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

    override fun close() {
        runCatching { socket?.close() }
        socket = null
        input = null
        output = null
    }
}
