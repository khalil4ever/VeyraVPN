package com.example.vpn

object IpPacketHelper {
    const val TCP_FIN: Int = 0x01
    const val TCP_SYN: Int = 0x02
    const val TCP_RST: Int = 0x04
    const val TCP_PSH: Int = 0x08
    const val TCP_ACK: Int = 0x10

    data class UdpPacket(
        val srcIp: ByteArray,
        val dstIp: ByteArray,
        val srcPort: Int,
        val dstPort: Int,
        val payload: ByteArray,
    )

    data class TcpPacket(
        val srcIp: ByteArray,
        val dstIp: ByteArray,
        val srcPort: Int,
        val dstPort: Int,
        val seqNum: Long,
        val ackNum: Long,
        val flags: Int,
        val window: Int,
        val payload: ByteArray,
    )

    fun parseIpv4Udp(packet: ByteArray, length: Int): UdpPacket? {
        if (length < 28) return null
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null
        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (ihl < 20 || length < ihl + 8) return null
        val protocol = packet[9].toInt() and 0xFF
        if (protocol != 17) return null

        val totalLength = ((packet[2].toInt() and 0xFF) shl 8) or (packet[3].toInt() and 0xFF)
        val effectiveLen = minOf(length, totalLength)
        if (effectiveLen < ihl + 8) return null

        val srcPort = ((packet[ihl].toInt() and 0xFF) shl 8) or (packet[ihl + 1].toInt() and 0xFF)
        val dstPort = ((packet[ihl + 2].toInt() and 0xFF) shl 8) or (packet[ihl + 3].toInt() and 0xFF)
        val udpLen = ((packet[ihl + 4].toInt() and 0xFF) shl 8) or (packet[ihl + 5].toInt() and 0xFF)
        val payloadLen = (udpLen - 8).coerceAtMost(effectiveLen - ihl - 8)
        if (payloadLen <= 0) return null

        return UdpPacket(
            srcIp = packet.copyOfRange(12, 16),
            dstIp = packet.copyOfRange(16, 20),
            srcPort = srcPort,
            dstPort = dstPort,
            payload = packet.copyOfRange(ihl + 8, ihl + 8 + payloadLen),
        )
    }

    fun parseIpv4UdpDns(packet: ByteArray, length: Int): UdpPacket? {
        val udp = parseIpv4Udp(packet, length) ?: return null
        return if (udp.dstPort == 53) udp else null
    }

    fun parseIpv4Tcp(packet: ByteArray, length: Int): TcpPacket? {
        if (length < 40) return null
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null
        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (ihl < 20 || length < ihl + 20) return null
        val protocol = packet[9].toInt() and 0xFF
        if (protocol != 6) return null

        val totalLength = ((packet[2].toInt() and 0xFF) shl 8) or (packet[3].toInt() and 0xFF)
        val effectiveLen = minOf(length, totalLength)
        if (effectiveLen < ihl + 20) return null

        val srcPort = ((packet[ihl].toInt() and 0xFF) shl 8) or (packet[ihl + 1].toInt() and 0xFF)
        val dstPort = ((packet[ihl + 2].toInt() and 0xFF) shl 8) or (packet[ihl + 3].toInt() and 0xFF)
        val seqNum = readUnsignedInt(packet, ihl + 4)
        val ackNum = readUnsignedInt(packet, ihl + 8)
        val dataOffset = ((packet[ihl + 12].toInt() ushr 4) and 0x0F) * 4
        if (dataOffset < 20 || effectiveLen < ihl + dataOffset) return null

        val flags = packet[ihl + 13].toInt() and 0x3F
        val window = ((packet[ihl + 14].toInt() and 0xFF) shl 8) or (packet[ihl + 15].toInt() and 0xFF)
        val payloadOffset = ihl + dataOffset
        val payloadLen = (effectiveLen - payloadOffset).coerceAtLeast(0)
        val payload = if (payloadLen > 0) {
            packet.copyOfRange(payloadOffset, payloadOffset + payloadLen)
        } else {
            ByteArray(0)
        }

        return TcpPacket(
            srcIp = packet.copyOfRange(12, 16),
            dstIp = packet.copyOfRange(16, 20),
            srcPort = srcPort,
            dstPort = dstPort,
            seqNum = seqNum,
            ackNum = ackNum,
            flags = flags,
            window = window,
            payload = payload,
        )
    }

    fun buildIpv4UdpResponse(
        request: UdpPacket,
        udpResponse: ByteArray,
        responseLength: Int,
    ): ByteArray {
        val totalLength = 20 + 8 + responseLength
        val out = ByteArray(totalLength)

        out[0] = 0x45.toByte()
        out[1] = 0
        out[2] = ((totalLength ushr 8) and 0xFF).toByte()
        out[3] = (totalLength and 0xFF).toByte()
        out[4] = 0
        out[5] = 1
        out[6] = 0x40.toByte()
        out[7] = 0
        out[8] = 64
        out[9] = 17
        System.arraycopy(request.dstIp, 0, out, 12, 4)
        System.arraycopy(request.srcIp, 0, out, 16, 4)

        val ipChecksum = computeInternetChecksum(out, 0, 20)
        out[10] = ((ipChecksum ushr 8) and 0xFF).toByte()
        out[11] = (ipChecksum and 0xFF).toByte()

        val udpLen = 8 + responseLength
        out[20] = ((request.dstPort ushr 8) and 0xFF).toByte()
        out[21] = (request.dstPort and 0xFF).toByte()
        out[22] = ((request.srcPort ushr 8) and 0xFF).toByte()
        out[23] = (request.srcPort and 0xFF).toByte()
        out[24] = ((udpLen ushr 8) and 0xFF).toByte()
        out[25] = (udpLen and 0xFF).toByte()
        System.arraycopy(udpResponse, 0, out, 28, responseLength)

        val udpChecksum = computeTransportChecksumIpv4(
            srcIp = request.dstIp,
            dstIp = request.srcIp,
            protocol = 17,
            packet = out,
            transportStart = 20,
            transportLength = udpLen,
        )
        val finalUdpChecksum = if (udpChecksum == 0) 0xFFFF else udpChecksum
        out[26] = ((finalUdpChecksum ushr 8) and 0xFF).toByte()
        out[27] = (finalUdpChecksum and 0xFF).toByte()

        return out
    }

    fun buildIpv4IcmpPortUnreachable(rawPacket: ByteArray, length: Int): ByteArray? {
        if (length < 28) return null
        val version = (rawPacket[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null
        val ihl = (rawPacket[0].toInt() and 0x0F) * 4
        if (ihl < 20 || length < ihl + 8) return null

        val quotedLen = minOf(length, ihl + 8)
        val totalLength = 20 + 8 + quotedLen
        val out = ByteArray(totalLength)

        out[0] = 0x45.toByte()
        out[1] = 0xC0.toByte()
        out[2] = ((totalLength ushr 8) and 0xFF).toByte()
        out[3] = (totalLength and 0xFF).toByte()
        out[6] = 0
        out[7] = 0
        out[8] = 64
        out[9] = 1
        System.arraycopy(rawPacket, 16, out, 12, 4)
        System.arraycopy(rawPacket, 12, out, 16, 4)

        val ipChecksum = computeInternetChecksum(out, 0, 20)
        out[10] = ((ipChecksum ushr 8) and 0xFF).toByte()
        out[11] = (ipChecksum and 0xFF).toByte()

        out[20] = 3
        out[21] = 3
        System.arraycopy(rawPacket, 0, out, 28, quotedLen)

        val icmpChecksum = computeInternetChecksum(out, 20, 8 + quotedLen)
        out[22] = ((icmpChecksum ushr 8) and 0xFF).toByte()
        out[23] = (icmpChecksum and 0xFF).toByte()

        return out
    }

    fun buildIpv6RejectedResponse(rawPacket: ByteArray, length: Int): ByteArray? {
        if (length < 40) return null
        val version = (rawPacket[0].toInt() ushr 4) and 0x0F
        if (version != 6) return null

        val nextHeader = rawPacket[6].toInt() and 0xFF
        if (nextHeader == 6 && length >= 60) {
            val srcPort = ((rawPacket[40].toInt() and 0xFF) shl 8) or (rawPacket[41].toInt() and 0xFF)
            val dstPort = ((rawPacket[42].toInt() and 0xFF) shl 8) or (rawPacket[43].toInt() and 0xFF)
            val seqNum = readUnsignedInt(rawPacket, 44)
            val flags = rawPacket[53].toInt() and 0x3F
            if ((flags and TCP_RST) != 0) return null

            val out = ByteArray(60)
            out[0] = 0x60.toByte()
            out[4] = 0
            out[5] = 20
            out[6] = 6
            out[7] = 64
            System.arraycopy(rawPacket, 24, out, 8, 16)
            System.arraycopy(rawPacket, 8, out, 24, 16)

            out[40] = ((dstPort ushr 8) and 0xFF).toByte()
            out[41] = (dstPort and 0xFF).toByte()
            out[42] = ((srcPort ushr 8) and 0xFF).toByte()
            out[43] = (srcPort and 0xFF).toByte()
            writeUnsignedInt(out, 44, 0L)
            val ackVal = (seqNum + if ((flags and TCP_SYN) != 0) 1L else 0L) and 0xFFFFFFFFL
            writeUnsignedInt(out, 48, ackVal)
            out[52] = 0x50.toByte()
            out[53] = (TCP_RST or TCP_ACK).toByte()

            val cksum = computeTransportChecksumIpv6(out, 6, 40, 20)
            out[56] = ((cksum ushr 8) and 0xFF).toByte()
            out[57] = (cksum and 0xFF).toByte()
            return out
        }

        if (nextHeader == 58) return null

        val quotedLen = minOf(length, 128)
        val icmpLen = 8 + quotedLen
        val out = ByteArray(40 + icmpLen)
        out[0] = 0x60.toByte()
        out[4] = ((icmpLen ushr 8) and 0xFF).toByte()
        out[5] = (icmpLen and 0xFF).toByte()
        out[6] = 58
        out[7] = 64
        System.arraycopy(rawPacket, 24, out, 8, 16)
        System.arraycopy(rawPacket, 8, out, 24, 16)

        out[40] = 1
        out[41] = 1
        System.arraycopy(rawPacket, 0, out, 48, quotedLen)

        val cksum = computeTransportChecksumIpv6(out, 58, 40, icmpLen)
        out[42] = ((cksum ushr 8) and 0xFF).toByte()
        out[43] = (cksum and 0xFF).toByte()
        return out
    }

    fun buildIpv4TcpPacket(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        seqNum: Long,
        ackNum: Long,
        flags: Int,
        window: Int = 65535,
        mss: Int? = null,
        payload: ByteArray = ByteArray(0),
        payloadOffset: Int = 0,
        payloadLength: Int = payload.size,
    ): ByteArray {
        val tcpHeaderLen = if (mss != null) 24 else 20
        val tcpTotalLen = tcpHeaderLen + payloadLength
        val totalLength = 20 + tcpTotalLen
        val out = ByteArray(totalLength)

        out[0] = 0x45.toByte()
        out[1] = 0
        out[2] = ((totalLength ushr 8) and 0xFF).toByte()
        out[3] = (totalLength and 0xFF).toByte()
        out[4] = 0
        out[5] = 1
        out[6] = 0x40.toByte()
        out[7] = 0
        out[8] = 64
        out[9] = 6
        System.arraycopy(srcIp, 0, out, 12, 4)
        System.arraycopy(dstIp, 0, out, 16, 4)

        val ipChecksum = computeInternetChecksum(out, 0, 20)
        out[10] = ((ipChecksum ushr 8) and 0xFF).toByte()
        out[11] = (ipChecksum and 0xFF).toByte()

        out[20] = ((srcPort ushr 8) and 0xFF).toByte()
        out[21] = (srcPort and 0xFF).toByte()
        out[22] = ((dstPort ushr 8) and 0xFF).toByte()
        out[23] = (dstPort and 0xFF).toByte()
        writeUnsignedInt(out, 24, seqNum)
        writeUnsignedInt(out, 28, ackNum)
        out[32] = if (mss != null) 0x60.toByte() else 0x50.toByte()
        out[33] = (flags and 0x3F).toByte()
        out[34] = ((window ushr 8) and 0xFF).toByte()
        out[35] = (window and 0xFF).toByte()
        out[38] = 0
        out[39] = 0

        if (mss != null) {
            out[40] = 2
            out[41] = 4
            out[42] = ((mss ushr 8) and 0xFF).toByte()
            out[43] = (mss and 0xFF).toByte()
        }

        if (payloadLength > 0) {
            System.arraycopy(payload, payloadOffset, out, 20 + tcpHeaderLen, payloadLength)
        }

        val tcpChecksum = computeTransportChecksumIpv4(
            srcIp = srcIp,
            dstIp = dstIp,
            protocol = 6,
            packet = out,
            transportStart = 20,
            transportLength = tcpTotalLen,
        )
        out[36] = ((tcpChecksum ushr 8) and 0xFF).toByte()
        out[37] = (tcpChecksum and 0xFF).toByte()

        return out
    }

    private fun readUnsignedInt(buf: ByteArray, offset: Int): Long {
        return ((buf[offset].toLong() and 0xFFL) shl 24) or
            ((buf[offset + 1].toLong() and 0xFFL) shl 16) or
            ((buf[offset + 2].toLong() and 0xFFL) shl 8) or
            (buf[offset + 3].toLong() and 0xFFL)
    }

    private fun writeUnsignedInt(buf: ByteArray, offset: Int, value: Long) {
        buf[offset] = ((value ushr 24) and 0xFFL).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xFFL).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xFFL).toByte()
        buf[offset + 3] = (value and 0xFFL).toByte()
    }

    private fun computeInternetChecksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0
        var i = 0
        while (i + 1 < length) {
            val word = ((data[offset + i].toInt() and 0xFF) shl 8) or
                (data[offset + i + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        if (i < length) {
            sum += (data[offset + i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }

    private fun computeTransportChecksumIpv4(
        srcIp: ByteArray,
        dstIp: ByteArray,
        protocol: Int,
        packet: ByteArray,
        transportStart: Int,
        transportLength: Int,
    ): Int {
        var sum = 0
        sum += ((srcIp[0].toInt() and 0xFF) shl 8) or (srcIp[1].toInt() and 0xFF)
        sum += ((srcIp[2].toInt() and 0xFF) shl 8) or (srcIp[3].toInt() and 0xFF)
        sum += ((dstIp[0].toInt() and 0xFF) shl 8) or (dstIp[1].toInt() and 0xFF)
        sum += ((dstIp[2].toInt() and 0xFF) shl 8) or (dstIp[3].toInt() and 0xFF)
        sum += protocol
        sum += transportLength

        var i = 0
        while (i + 1 < transportLength) {
            val idx = transportStart + i
            val word = ((packet[idx].toInt() and 0xFF) shl 8) or
                (packet[idx + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        if (i < transportLength) {
            sum += (packet[transportStart + i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }

    private fun computeTransportChecksumIpv6(
        packet: ByteArray,
        protocol: Int,
        transportStart: Int,
        transportLength: Int,
    ): Int {
        var sum = 0
        for (i in 8 until 40 step 2) {
            sum += ((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)
        }
        sum += (transportLength ushr 16) and 0xFFFF
        sum += transportLength and 0xFFFF
        sum += protocol

        var i = 0
        while (i + 1 < transportLength) {
            val idx = transportStart + i
            val word = ((packet[idx].toInt() and 0xFF) shl 8) or
                (packet[idx + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        if (i < transportLength) {
            sum += (packet[transportStart + i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }
}
