package com.example.vpn

import com.example.data.preferences.UdpForwardMode
import com.example.data.preferences.UserPreferences

object UdpForwarderHelper {

    val STANDARD_HELPER_PORTS: Set<Int> = setOf(37, 49, 53, 67, 68, 69, 137, 138)

    sealed class UdpRoutingDecision {
        data object DnsQuery : UdpRoutingDecision()
        data object RejectIcmp : UdpRoutingDecision()
        data object DropSilently : UdpRoutingDecision()
        data class ForwardUnicast(
            val targetIp: ByteArray,
            val targetPort: Int,
            val isHelperRedirect: Boolean
        ) : UdpRoutingDecision()
    }

    fun parseIpv4Address(address: String): ByteArray? {
        val trimmed = address.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split('.')
        if (parts.size != 4) return null

        val bytes = ByteArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || part.any { !it.isDigit() }) {
                return null
            }
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
            bytes[i] = value.toByte()
        }
        return bytes
    }

    fun isValidIpv4Unicast(address: String): Boolean {
        val ip = parseIpv4Address(address) ?: return false
        val a = ip[0].toInt() and 0xFF
        val b = ip[1].toInt() and 0xFF
        val c = ip[2].toInt() and 0xFF
        val d = ip[3].toInt() and 0xFF
        if (a == 0) return false
        if (a in 224..255) return false
        if (a == 169 && b == 254) return false
        if (d == 255 && a == 10 && b == 8 && c == 0) return false
        return true
    }

    fun isBroadcastOrSubnetBroadcast(dstIp: ByteArray): Boolean {
        if (dstIp.size != 4) return false
        val a = dstIp[0].toInt() and 0xFF
        val b = dstIp[1].toInt() and 0xFF
        val c = dstIp[2].toInt() and 0xFF
        val d = dstIp[3].toInt() and 0xFF
        if (a == 255 && b == 255 && c == 255 && d == 255) return true
        if (d == 255 && a !in 224..239) return true
        if (c == 255 && d == 255 && a !in 224..239) return true
        return false
    }

    fun isMulticastOrLinkLocal(dstIp: ByteArray): Boolean {
        if (dstIp.size != 4) return false
        val first = dstIp[0].toInt() and 0xFF
        val second = dstIp[1].toInt() and 0xFF
        return (first in 224..239) || (first == 169 && second == 254) || first == 0
    }

    fun decideRouting(
        udpPacket: IpPacketHelper.UdpPacket,
        prefs: UserPreferences
    ): UdpRoutingDecision {
        val dstIp = udpPacket.dstIp
        val dstPort = udpPacket.dstPort

        if (isBroadcastOrSubnetBroadcast(dstIp)) {
            if (prefs.udpForwardMode == UdpForwardMode.DNS_ONLY) {
                return UdpRoutingDecision.DropSilently
            }
            val helperIp = if (prefs.udpHelperEnabled && isValidIpv4Unicast(prefs.udpHelperAddress)) {
                parseIpv4Address(prefs.udpHelperAddress)
            } else {
                null
            }
            if (helperIp != null && (prefs.udpHelperAllPorts || dstPort in STANDARD_HELPER_PORTS)) {
                return UdpRoutingDecision.ForwardUnicast(
                    targetIp = helperIp,
                    targetPort = dstPort,
                    isHelperRedirect = true
                )
            }
            return UdpRoutingDecision.DropSilently
        }

        if (isMulticastOrLinkLocal(dstIp)) {
            return UdpRoutingDecision.DropSilently
        }

        if (dstPort == 53) {
            return UdpRoutingDecision.DnsQuery
        }

        if (prefs.blockQuicUdp && (dstPort == 443 || dstPort == 80 || dstPort == 8443)) {
            return UdpRoutingDecision.RejectIcmp
        }

        if (prefs.udpForwardMode == UdpForwardMode.DNS_ONLY) {
            return UdpRoutingDecision.RejectIcmp
        }

        return UdpRoutingDecision.ForwardUnicast(
            targetIp = dstIp,
            targetPort = dstPort,
            isHelperRedirect = false
        )
    }

    fun buildEffectiveReplyPacket(
        request: IpPacketHelper.UdpPacket,
        targetIp: ByteArray,
        targetPort: Int,
        responsePayload: ByteArray,
        responseLength: Int
    ): ByteArray {
        val effectiveRequest = if (isBroadcastOrSubnetBroadcast(request.dstIp)) {
            request.copy(
                dstIp = targetIp.copyOf(4),
                dstPort = targetPort
            )
        } else {
            request
        }
        return IpPacketHelper.buildIpv4UdpResponse(effectiveRequest, responsePayload, responseLength)
    }
}
