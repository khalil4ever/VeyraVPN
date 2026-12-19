package com.example.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.Collections
import java.util.Locale
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

data class MobileIpInfo(
    val ipAddress: String? = null,
    val networkType: String = "Checking",
    val isConnected: Boolean = false,
    val hasInternet: Boolean = false,
) {
    val statusLabel: String
        get() = when {
            !isConnected -> "No Network Connection"
            !hasInternet -> "$networkType Connected (No Internet)"
            else -> "Network Connected • $networkType"
        }
}

object NetworkIpMonitor {
    fun observeMobileIp(context: Context): Flow<MobileIpInfo> = callbackFlow {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        trySend(resolveCurrentMobileIp(context))
        if (cm == null) {
            close()
            return@callbackFlow
        }

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(resolveCurrentMobileIp(context))
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                trySend(resolveCurrentMobileIp(context))
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                trySend(resolveCurrentMobileIp(context))
            }

            override fun onLost(network: Network) {
                trySend(resolveCurrentMobileIp(context, excludedNetwork = network))
            }

            override fun onUnavailable() {
                trySend(resolveCurrentMobileIp(context))
            }
        }

        runCatching { cm.registerNetworkCallback(request, callback) }

        awaitClose {
            runCatching { cm.unregisterNetworkCallback(callback) }
        }
    }.distinctUntilChanged()

    @Suppress("DEPRECATION")
    fun resolveCurrentMobileIp(
        context: Context,
        excludedNetwork: Network? = null,
    ): MobileIpInfo {
        val cm = context.getSystemService(ConnectivityManager::class.java)
            ?: return resolveFromNetworkInterfaces()

        val activeNet = cm.activeNetwork
        if (activeNet != null && activeNet != excludedNetwork) {
            inspectNetwork(cm, activeNet)?.let { return it }
        }

        val candidates = cm.allNetworks
            .filter { it != excludedNetwork }
            .mapNotNull { inspectNetwork(cm, it) }

        if (candidates.isEmpty()) {
            return MobileIpInfo(
                ipAddress = null,
                networkType = "Offline",
                isConnected = false,
                hasInternet = false,
            )
        }

        val comparator = compareBy<MobileIpInfo> { it.hasInternet }
            .thenBy { !it.ipAddress.isNullOrBlank() }
            .thenBy {
                when (it.networkType) {
                    "Wi-Fi" -> 3
                    "Ethernet" -> 2
                    "Cellular" -> 1
                    else -> 0
                }
            }

        return candidates.maxWithOrNull(comparator) ?: candidates.first()
    }

    @Suppress("DEPRECATION")
    fun resolveBestPhysicalNetwork(
        context: Context,
        excludedNetwork: Network? = null,
    ): Network? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null

        val active = cm.activeNetwork
        if (active != null && active != excludedNetwork) {
            if (inspectNetwork(cm, active) != null) {
                return active
            }
        }

        val candidates = cm.allNetworks
            .filter { it != excludedNetwork }
            .mapNotNull { net -> inspectNetwork(cm, net)?.let { net to it } }

        val comparator = compareBy<Pair<Network, MobileIpInfo>> { it.second.hasInternet }
            .thenBy { !it.second.ipAddress.isNullOrBlank() }
            .thenBy {
                when (it.second.networkType) {
                    "Wi-Fi" -> 3
                    "Ethernet" -> 2
                    "Cellular" -> 1
                    else -> 0
                }
            }

        return candidates.maxWithOrNull(comparator)?.first
    }

    private fun inspectNetwork(cm: ConnectivityManager, network: Network): MobileIpInfo? {
        val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull() ?: return null
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
            return null
        }

        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val isEthernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        if (!isWifi && !isCellular && !isEthernet) {
            return null
        }

        val hasInternetCap = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val isCarrierInternalOnly = !hasInternetCap && (
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_IMS) ||
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_EIMS) ||
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_MMS) ||
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_SUPL) ||
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_FOTA) ||
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CBS)
            )
        if (isCarrierInternalOnly) {
            return null
        }

        val lp = runCatching { cm.getLinkProperties(network) }.getOrNull()
        val ip = lp?.let { linkProps ->
            selectBestDeviceIp(linkProps.linkAddresses.map { it.address })
        }

        val isCaptiveOrUnbundledData =
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) ||
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED) ||
                isCellular ||
                !ip.isNullOrBlank()

        if (!hasInternetCap && !isCaptiveOrUnbundledData) {
            return null
        }

        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val label = when {
            isWifi -> "Wi-Fi"
            isCellular -> "Cellular"
            isEthernet -> "Ethernet"
            else -> "Network"
        }
        return MobileIpInfo(
            ipAddress = ip,
            networkType = label,
            isConnected = true,
            hasInternet = validated,
        )
    }

    private fun resolveFromNetworkInterfaces(): MobileIpInfo {
        val interfaces = runCatching {
            Collections.list(NetworkInterface.getNetworkInterfaces())
        }.getOrElse { emptyList() }

        var wifiIp: String? = null
        var cellularIp: String? = null
        var otherIp: String? = null
        var otherLabel = "Network"

        for (nif in interfaces) {
            val name = nif.name.lowercase(Locale.ROOT)
            val isUp = runCatching { nif.isUp }.getOrDefault(false)
            if (!isUp) continue
            val isLoopback = runCatching { nif.isLoopback }.getOrDefault(false)
            if (isLoopback) continue
            if (
                name.startsWith("tun") ||
                name.startsWith("tap") ||
                name.startsWith("ppp") ||
                name.startsWith("dummy")
            ) {
                continue
            }

            val ip = selectBestDeviceIp(Collections.list(nif.inetAddresses)) ?: continue
            when {
                name.startsWith("wlan") -> {
                    if (wifiIp == null) wifiIp = ip
                }

                name.startsWith("rmnet") ||
                    name.startsWith("ccmni") ||
                    name.startsWith("pdp") ||
                    name.startsWith("wwan") -> {
                    if (cellularIp == null) cellularIp = ip
                }

                else -> {
                    if (otherIp == null) {
                        otherIp = ip
                        otherLabel = if (name.startsWith("eth")) "Ethernet" else "Network"
                    }
                }
            }
        }

        return when {
            wifiIp != null -> MobileIpInfo(wifiIp, "Wi-Fi", isConnected = true, hasInternet = true)
            cellularIp != null -> MobileIpInfo(cellularIp, "Cellular", isConnected = true, hasInternet = true)
            otherIp != null -> MobileIpInfo(otherIp, otherLabel, isConnected = true, hasInternet = true)
            else -> MobileIpInfo(null, "Offline", isConnected = false, hasInternet = false)
        }
    }

    fun selectBestDeviceIp(addresses: List<InetAddress>): String? {
        val valid = addresses.filter { addr ->
            !addr.isLoopbackAddress && !addr.isLinkLocalAddress && !addr.isMulticastAddress
        }
        val ipv4 = valid.firstOrNull { it is Inet4Address }?.hostAddress
        if (!ipv4.isNullOrBlank()) {
            return ipv4
        }
        return valid.firstOrNull()?.hostAddress?.substringBefore('%')
    }
}
