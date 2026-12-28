package com.example.smartconnect

import android.content.Context
import com.example.vpn.MobileIpInfo
import com.example.vpn.NetworkIpMonitor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Network-condition snapshot for Smart Connect decisions.
 *
 * This intentionally exposes the transport type (Cellular / Wi-Fi / Ethernet)
 * and connectivity, not the carrier-assigned device IP: that address is
 * allocated by the carrier, cannot be forced by the app, and is not needed
 * to rank authorized VPN server endpoints. It is a different address from
 * the VPN server's destination endpoint and from the VPN exit IP.
 */
data class SmartNetworkSnapshot(
    val networkType: String = "Offline",
    val isConnected: Boolean = false,
    val hasInternet: Boolean = false
) {
    companion object {
        fun from(info: MobileIpInfo): SmartNetworkSnapshot = SmartNetworkSnapshot(
            networkType = info.networkType,
            isConnected = info.isConnected,
            hasInternet = info.hasInternet
        )
    }
}

/**
 * Smart Connect's network monitor. It reuses the app's existing
 * [NetworkIpMonitor] (ConnectivityManager.NetworkCallback over non-VPN
 * cellular/Wi-Fi/Ethernet networks, ACCESS_NETWORK_STATE already declared).
 * The ViewModel feeds its existing monitor emissions through [snapshot] so
 * no second competing callback is registered. The VPN service keeps
 * its own underlying-network callback for live tunnel refresh; this monitor
 * only informs endpoint selection and network-regain reconnection in the UI
 * layer, respecting VPNService lifecycle and background restrictions.
 */
object SmartNetworkMonitor {

    fun observe(context: Context): Flow<SmartNetworkSnapshot> =
        NetworkIpMonitor.observeMobileIp(context)
            .map { SmartNetworkSnapshot.from(it) }
            .distinctUntilChanged()

    fun snapshot(info: MobileIpInfo): SmartNetworkSnapshot =
        SmartNetworkSnapshot.from(info)

    fun current(context: Context): SmartNetworkSnapshot =
        SmartNetworkSnapshot.from(NetworkIpMonitor.resolveCurrentMobileIp(context))
}
