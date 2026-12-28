package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.api.VpnServerDto
import com.example.smartconnect.EndpointHistory
import com.example.smartconnect.EndpointHistoryRecord
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.aegisDataStore: DataStore<Preferences> by preferencesDataStore(name = "aegis_vpn_prefs")

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class DnsProvider(
    val label: String,
    val primaryIp: String,
    val secondaryIp: String
) {
    CLOUDFLARE("Cloudflare", "1.1.1.1", "1.0.0.1"),
    GOOGLE("Google DNS", "8.8.8.8", "8.8.4.4"),
    QUAD9("Quad9", "9.9.9.9", "149.112.112.112")
}

enum class UdpForwardMode(val label: String) {
    TUNNEL("Tunnel"),
    DIRECT("Direct"),
    DNS_ONLY("DNS Only")
}

/** A starred fast connection: exact server + the exit IP it gave. */
data class SavedFastIp(
    val serverId: String,
    val exitIp: String,
    val label: String,
    val savedEpochMs: Long = 0L
)

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val selectedServerId: String? = null,
    val dnsProvider: DnsProvider = DnsProvider.CLOUDFLARE,
    val strictAllTrafficRoute: Boolean = true,
    val verifyHandshakeOnConnect: Boolean = true,
    val autoReconnectEnabled: Boolean = true,
    val reconnectOnNetworkChange: Boolean = true,
    val keepAliveEnabled: Boolean = true,
    val reconnectMaxAttempts: Int = 5,
    val udpForwardMode: UdpForwardMode = UdpForwardMode.TUNNEL,
    val udpHelperEnabled: Boolean = false,
    val udpHelperAddress: String = "",
    val udpHelperAllPorts: Boolean = false,
    val blockQuicUdp: Boolean = true,
    val udpSessionTimeoutSec: Int = 30,
    val cachedFeedJson: String? = null,
    val cachedConfigVersion: Int = 0,
    val cachedSubscriptionJson: String? = null,
    val lastReadNoticeKey: String? = null,
    val firstSeenUpdateVersionCode: Int = 0,
    val firstSeenUpdateEpochMs: Long = 0L,
    val savedAccessKey: String = "",
    val trackedUsageScopeKey: String = "",
    val trackedUsageBytes: Long = 0L,
    // Last known public / VPN-exit IP, kept across restarts and offline periods
    // so the dashboard always shows the IP from its last use.
    val lastKnownPublicIp: String? = null,
    val lastKnownPublicIpCountry: String? = null,
    val lastKnownPublicIpViaVpn: Boolean = false,
    val lastKnownPublicIpEpochMs: Long = 0L,
    // Last server that actually reached CONNECTED (one-tap reconnect target).
    val lastSuccessfulServerId: String? = null,
    val lastSuccessfulExitIp: String? = null,
    val lastSuccessfulEpochMs: Long = 0L,
    // Starred fast connections (Saved Fast IPs), newest first.
    val savedFastIps: List<SavedFastIp> = emptyList(),
    // Smart IP Discovery & Automatic Connection Management. Defaults keep
    // the feature on; turning discovery off restores the original
    // (pre-Smart-Connect) connection behaviour exactly.
    val smartIpDiscoveryEnabled: Boolean = true,
    val smartRememberSuccessfulEnabled: Boolean = true,
    val smartAutoReconnectEnabled: Boolean = true,
    // Verified endpoint outcomes per network type, newest activity first.
    val endpointHistory: List<EndpointHistoryRecord> = emptyList()
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val SELECTED_SERVER_ID = stringPreferencesKey("selected_server_id")
        val DNS_PROVIDER = stringPreferencesKey("dns_provider")
        val STRICT_ROUTE = booleanPreferencesKey("full_device_tunnel_v2")
        val VERIFY_HANDSHAKE = booleanPreferencesKey("verify_handshake_on_connect")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect_enabled")
        val RECONNECT_ON_NETWORK_CHANGE = booleanPreferencesKey("reconnect_on_network_change")
        val KEEP_ALIVE_ENABLED = booleanPreferencesKey("keep_alive_enabled")
        val RECONNECT_MAX_ATTEMPTS = intPreferencesKey("reconnect_max_attempts")
        val UDP_FORWARD_MODE = stringPreferencesKey("udp_forward_mode")
        val UDP_HELPER_ENABLED = booleanPreferencesKey("udp_helper_enabled")
        val UDP_HELPER_ADDRESS = stringPreferencesKey("udp_helper_address")
        val UDP_HELPER_ALL_PORTS = booleanPreferencesKey("udp_helper_all_ports")
        val BLOCK_QUIC_UDP = booleanPreferencesKey("block_quic_udp")
        val UDP_SESSION_TIMEOUT_SEC = intPreferencesKey("udp_session_timeout_sec")
        val CACHED_FEED_JSON = stringPreferencesKey("cached_feed_json")
        val CACHED_CONFIG_VERSION = intPreferencesKey("cached_config_version")
        val CACHED_SUBSCRIPTION_JSON = stringPreferencesKey("cached_subscription_json")
        val LAST_READ_NOTICE_KEY = stringPreferencesKey("last_read_notice_key")
        val FIRST_SEEN_UPDATE_VERSION = intPreferencesKey("first_seen_update_version_code")
        val FIRST_SEEN_UPDATE_EPOCH_MS = longPreferencesKey("first_seen_update_epoch_ms")
        val SAVED_ACCESS_KEY = stringPreferencesKey("saved_access_key")
        val TRACKED_USAGE_SCOPE_KEY = stringPreferencesKey("tracked_usage_scope_key")
        val TRACKED_USAGE_BYTES = longPreferencesKey("tracked_usage_bytes")
        val LAST_KNOWN_PUBLIC_IP = stringPreferencesKey("last_known_public_ip")
        val LAST_KNOWN_PUBLIC_IP_COUNTRY = stringPreferencesKey("last_known_public_ip_country")
        val LAST_KNOWN_PUBLIC_IP_VIA_VPN = booleanPreferencesKey("last_known_public_ip_via_vpn")
        val LAST_KNOWN_PUBLIC_IP_EPOCH_MS = longPreferencesKey("last_known_public_ip_epoch_ms")
        val LAST_SUCCESSFUL_SERVER_ID = stringPreferencesKey("last_successful_server_id")
        val LAST_SUCCESSFUL_EXIT_IP = stringPreferencesKey("last_successful_exit_ip")
        val LAST_SUCCESSFUL_EPOCH_MS = longPreferencesKey("last_successful_epoch_ms")
        val SAVED_FAST_IPS_JSON = stringPreferencesKey("saved_fast_ips_json")
        val SMART_IP_DISCOVERY = booleanPreferencesKey("smart_ip_discovery_enabled")
        val SMART_REMEMBER_SUCCESSFUL = booleanPreferencesKey("smart_remember_successful_enabled")
        val SMART_AUTO_RECONNECT = booleanPreferencesKey("smart_auto_reconnect_enabled")
        val ENDPOINT_HISTORY_JSON = stringPreferencesKey("smart_endpoint_history_json")
    }

    val preferencesFlow: Flow<UserPreferences> = context.aegisDataStore.data.map { prefs ->
        val themeMode = prefs[Keys.THEME_MODE]?.let { raw ->
            ThemeMode.entries.firstOrNull { it.name == raw }
        } ?: ThemeMode.SYSTEM

        val dnsProvider = prefs[Keys.DNS_PROVIDER]?.let { raw ->
            DnsProvider.entries.firstOrNull { it.name == raw }
        } ?: DnsProvider.CLOUDFLARE

        val udpForwardMode = prefs[Keys.UDP_FORWARD_MODE]?.let { raw ->
            UdpForwardMode.entries.firstOrNull { it.name == raw }
        } ?: UdpForwardMode.TUNNEL

        UserPreferences(
            themeMode = themeMode,
            selectedServerId = prefs[Keys.SELECTED_SERVER_ID],
            dnsProvider = dnsProvider,
            strictAllTrafficRoute = prefs[Keys.STRICT_ROUTE] ?: true,
            verifyHandshakeOnConnect = prefs[Keys.VERIFY_HANDSHAKE] ?: true,
            autoReconnectEnabled = prefs[Keys.AUTO_RECONNECT] ?: true,
            reconnectOnNetworkChange = prefs[Keys.RECONNECT_ON_NETWORK_CHANGE] ?: true,
            keepAliveEnabled = prefs[Keys.KEEP_ALIVE_ENABLED] ?: true,
            reconnectMaxAttempts = prefs[Keys.RECONNECT_MAX_ATTEMPTS] ?: 5,
            udpForwardMode = udpForwardMode,
            udpHelperEnabled = prefs[Keys.UDP_HELPER_ENABLED] ?: false,
            udpHelperAddress = prefs[Keys.UDP_HELPER_ADDRESS] ?: "",
            udpHelperAllPorts = prefs[Keys.UDP_HELPER_ALL_PORTS] ?: false,
            blockQuicUdp = prefs[Keys.BLOCK_QUIC_UDP] ?: true,
            udpSessionTimeoutSec = (prefs[Keys.UDP_SESSION_TIMEOUT_SEC] ?: 30).coerceIn(10, 120),
            cachedFeedJson = prefs[Keys.CACHED_FEED_JSON],
            cachedConfigVersion = prefs[Keys.CACHED_CONFIG_VERSION] ?: 0,
            cachedSubscriptionJson = prefs[Keys.CACHED_SUBSCRIPTION_JSON],
            lastReadNoticeKey = prefs[Keys.LAST_READ_NOTICE_KEY],
            firstSeenUpdateVersionCode = prefs[Keys.FIRST_SEEN_UPDATE_VERSION] ?: 0,
            firstSeenUpdateEpochMs = prefs[Keys.FIRST_SEEN_UPDATE_EPOCH_MS] ?: 0L,
            savedAccessKey = prefs[Keys.SAVED_ACCESS_KEY] ?: "",
            trackedUsageScopeKey = prefs[Keys.TRACKED_USAGE_SCOPE_KEY] ?: "",
            trackedUsageBytes = (prefs[Keys.TRACKED_USAGE_BYTES] ?: 0L).coerceAtLeast(0L),
            lastKnownPublicIp = prefs[Keys.LAST_KNOWN_PUBLIC_IP]?.takeIf { it.isNotBlank() },
            lastKnownPublicIpCountry = prefs[Keys.LAST_KNOWN_PUBLIC_IP_COUNTRY]?.takeIf { it.isNotBlank() },
            lastKnownPublicIpViaVpn = prefs[Keys.LAST_KNOWN_PUBLIC_IP_VIA_VPN] ?: false,
            lastKnownPublicIpEpochMs = prefs[Keys.LAST_KNOWN_PUBLIC_IP_EPOCH_MS] ?: 0L,
            lastSuccessfulServerId = prefs[Keys.LAST_SUCCESSFUL_SERVER_ID]?.takeIf { it.isNotBlank() },
            lastSuccessfulExitIp = prefs[Keys.LAST_SUCCESSFUL_EXIT_IP]?.takeIf { it.isNotBlank() },
            lastSuccessfulEpochMs = prefs[Keys.LAST_SUCCESSFUL_EPOCH_MS] ?: 0L,
            savedFastIps = decodeSavedFastIps(prefs[Keys.SAVED_FAST_IPS_JSON]),
            smartIpDiscoveryEnabled = prefs[Keys.SMART_IP_DISCOVERY] ?: true,
            smartRememberSuccessfulEnabled = prefs[Keys.SMART_REMEMBER_SUCCESSFUL] ?: true,
            smartAutoReconnectEnabled = prefs[Keys.SMART_AUTO_RECONNECT] ?: true,
            endpointHistory = decodeEndpointHistory(prefs[Keys.ENDPOINT_HISTORY_JSON])
        )
    }.catch { e ->
        // Corrupted/unreadable DataStore must not crash the UI state flow
        // (this runs on dashboard first render after activation).
        if (e is IOException) emit(UserPreferences()) else throw e
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.aegisDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setSelectedServerId(serverId: String) {
        context.aegisDataStore.edit { it[Keys.SELECTED_SERVER_ID] = serverId }
    }

    suspend fun setDnsProvider(provider: DnsProvider) {
        context.aegisDataStore.edit { it[Keys.DNS_PROVIDER] = provider.name }
    }

    suspend fun setStrictAllTrafficRoute(enabled: Boolean) {
        context.aegisDataStore.edit { it[Keys.STRICT_ROUTE] = enabled }
    }

    suspend fun setVerifyHandshakeOnConnect(enabled: Boolean) {
        context.aegisDataStore.edit { it[Keys.VERIFY_HANDSHAKE] = enabled }
    }

    suspend fun setAutoReconnectEnabled(enabled: Boolean) {
        context.aegisDataStore.edit { it[Keys.AUTO_RECONNECT] = enabled }
    }

    suspend fun setReconnectOnNetworkChange(enabled: Boolean) {
        context.aegisDataStore.edit { it[Keys.RECONNECT_ON_NETWORK_CHANGE] = enabled }
    }

    suspend fun setKeepAliveEnabled(enabled: Boolean) {
        context.aegisDataStore.edit { it[Keys.KEEP_ALIVE_ENABLED] = enabled }
    }

    suspend fun setReconnectMaxAttempts(maxAttempts: Int) {
        context.aegisDataStore.edit { it[Keys.RECONNECT_MAX_ATTEMPTS] = maxAttempts }
    }

    suspend fun setUdpForwardMode(mode: UdpForwardMode) {
        context.aegisDataStore.edit { it[Keys.UDP_FORWARD_MODE] = mode.name }
    }

    suspend fun setUdpHelperEnabled(enabled: Boolean) {
        context.aegisDataStore.edit { it[Keys.UDP_HELPER_ENABLED] = enabled }
    }

    suspend fun setUdpHelperAddress(address: String) {
        context.aegisDataStore.edit { it[Keys.UDP_HELPER_ADDRESS] = address.trim() }
    }

    suspend fun setUdpHelperAllPorts(allPorts: Boolean) {
        context.aegisDataStore.edit { it[Keys.UDP_HELPER_ALL_PORTS] = allPorts }
    }

    suspend fun setBlockQuicUdp(block: Boolean) {
        context.aegisDataStore.edit { it[Keys.BLOCK_QUIC_UDP] = block }
    }

    suspend fun setUdpSessionTimeoutSec(timeoutSec: Int) {
        context.aegisDataStore.edit {
            it[Keys.UDP_SESSION_TIMEOUT_SEC] = timeoutSec.coerceIn(10, 120)
        }
    }

    suspend fun saveCachedFeed(json: String, configVersion: Int) {
        context.aegisDataStore.edit {
            it[Keys.CACHED_FEED_JSON] = json
            it[Keys.CACHED_CONFIG_VERSION] = configVersion
        }
    }

    suspend fun saveCachedSubscriptionJson(json: String) {
        context.aegisDataStore.edit { it[Keys.CACHED_SUBSCRIPTION_JSON] = json }
    }

    suspend fun setLastReadNoticeKey(noticeKey: String) {
        context.aegisDataStore.edit { it[Keys.LAST_READ_NOTICE_KEY] = noticeKey }
    }

    suspend fun recordUpdateFirstSeenIfNeeded(
        versionCode: Int,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Long {
        var resolvedEpochMs = nowEpochMs
        context.aegisDataStore.edit { prefs ->
            val storedVersion = prefs[Keys.FIRST_SEEN_UPDATE_VERSION] ?: 0
            val storedEpoch = prefs[Keys.FIRST_SEEN_UPDATE_EPOCH_MS] ?: 0L
            if (storedVersion != versionCode || storedEpoch <= 0L) {
                prefs[Keys.FIRST_SEEN_UPDATE_VERSION] = versionCode
                prefs[Keys.FIRST_SEEN_UPDATE_EPOCH_MS] = nowEpochMs
                resolvedEpochMs = nowEpochMs
            } else {
                resolvedEpochMs = storedEpoch
            }
        }
        return resolvedEpochMs
    }

    suspend fun clearUpdateFirstSeen() {
        context.aegisDataStore.edit { prefs ->
            prefs.remove(Keys.FIRST_SEEN_UPDATE_VERSION)
            prefs.remove(Keys.FIRST_SEEN_UPDATE_EPOCH_MS)
        }
    }

    suspend fun setSavedAccessKey(accessKey: String) {
        context.aegisDataStore.edit { prefs ->
            val trimmed = accessKey.trim().uppercase(Locale.ROOT)
            if (trimmed.isEmpty()) {
                prefs.remove(Keys.SAVED_ACCESS_KEY)
            } else {
                prefs[Keys.SAVED_ACCESS_KEY] = trimmed
            }
        }
    }

    suspend fun addTrackedBandwidthBytes(scopeKey: String, deltaBytes: Long): Long {
        if (scopeKey.isBlank() || deltaBytes <= 0L) return 0L
        var updatedTotal = 0L
        context.aegisDataStore.edit { prefs ->
            val existingScope = prefs[Keys.TRACKED_USAGE_SCOPE_KEY] ?: ""
            val baseBytes = if (existingScope == scopeKey) {
                (prefs[Keys.TRACKED_USAGE_BYTES] ?: 0L).coerceAtLeast(0L)
            } else {
                0L
            }
            updatedTotal = baseBytes + deltaBytes
            prefs[Keys.TRACKED_USAGE_SCOPE_KEY] = scopeKey
            prefs[Keys.TRACKED_USAGE_BYTES] = updatedTotal
        }
        return updatedTotal
    }

    /** Persist every successful public-IP lookup; never cleared on network loss. */
    suspend fun saveLastKnownPublicIp(
        ipAddress: String,
        countryCode: String?,
        viaVpn: Boolean,
        epochMs: Long = System.currentTimeMillis()
    ) {
        if (ipAddress.isBlank()) return
        context.aegisDataStore.edit { prefs ->
            prefs[Keys.LAST_KNOWN_PUBLIC_IP] = ipAddress.trim()
            if (countryCode.isNullOrBlank()) {
                prefs.remove(Keys.LAST_KNOWN_PUBLIC_IP_COUNTRY)
            } else {
                prefs[Keys.LAST_KNOWN_PUBLIC_IP_COUNTRY] = countryCode.trim()
            }
            prefs[Keys.LAST_KNOWN_PUBLIC_IP_VIA_VPN] = viaVpn
            prefs[Keys.LAST_KNOWN_PUBLIC_IP_EPOCH_MS] = epochMs
        }
    }

    /**
     * Remember the last server that reached CONNECTED. A null [exitIp] keeps
     * any previously recorded exit IP for that same server.
     */
    suspend fun saveLastSuccessfulServer(
        serverId: String,
        exitIp: String? = null,
        epochMs: Long = System.currentTimeMillis()
    ) {
        if (serverId.isBlank()) return
        context.aegisDataStore.edit { prefs ->
            val sameServer = prefs[Keys.LAST_SUCCESSFUL_SERVER_ID] == serverId
            prefs[Keys.LAST_SUCCESSFUL_SERVER_ID] = serverId
            when {
                !exitIp.isNullOrBlank() -> prefs[Keys.LAST_SUCCESSFUL_EXIT_IP] = exitIp.trim()
                !sameServer -> prefs.remove(Keys.LAST_SUCCESSFUL_EXIT_IP)
            }
            prefs[Keys.LAST_SUCCESSFUL_EPOCH_MS] = epochMs
        }
    }


    /** Star a fast connection. Dedupes by serverId; re-saving updates exit IP/label. */
    suspend fun saveFastIp(favorite: SavedFastIp) {
        if (favorite.serverId.isBlank()) return
        context.aegisDataStore.edit { prefs ->
            val existing = decodeSavedFastIps(prefs[Keys.SAVED_FAST_IPS_JSON])
            val updated = listOf(favorite) + existing.filter { it.serverId != favorite.serverId }
            prefs[Keys.SAVED_FAST_IPS_JSON] = encodeSavedFastIps(updated)
        }
    }

    /** Refresh a saved favorite's exit IP in place (order preserved). */
    suspend fun updateFastIpExitIp(serverId: String, exitIp: String) {
        if (serverId.isBlank() || exitIp.isBlank()) return
        context.aegisDataStore.edit { prefs ->
            val existing = decodeSavedFastIps(prefs[Keys.SAVED_FAST_IPS_JSON])
            if (existing.any { it.serverId == serverId && it.exitIp != exitIp }) {
                prefs[Keys.SAVED_FAST_IPS_JSON] = encodeSavedFastIps(
                    existing.map { if (it.serverId == serverId) it.copy(exitIp = exitIp.trim()) else it }
                )
            }
        }
    }

    suspend fun removeFastIp(serverId: String) {
        if (serverId.isBlank()) return
        context.aegisDataStore.edit { prefs ->
            val updated = decodeSavedFastIps(prefs[Keys.SAVED_FAST_IPS_JSON])
                .filter { it.serverId != serverId }
            if (updated.isEmpty()) {
                prefs.remove(Keys.SAVED_FAST_IPS_JSON)
            } else {
                prefs[Keys.SAVED_FAST_IPS_JSON] = encodeSavedFastIps(updated)
            }
        }
    }

    suspend fun setSmartIpDiscoveryEnabled(enabled: Boolean) {
        context.aegisDataStore.edit { it[Keys.SMART_IP_DISCOVERY] = enabled }
    }

    suspend fun setSmartRememberSuccessfulEnabled(enabled: Boolean) {
        context.aegisDataStore.edit { it[Keys.SMART_REMEMBER_SUCCESSFUL] = enabled }
    }

    suspend fun setSmartAutoReconnectEnabled(enabled: Boolean) {
        context.aegisDataStore.edit { it[Keys.SMART_AUTO_RECONNECT] = enabled }
    }

    /**
     * Persist one verified endpoint outcome (tunnel CONNECTED, or a real
     * endpoint/handshake/timeout failure) for Smart endpoint ranking.
     * Only endpoint + network-type metadata is stored, never credentials,
     * payloads, or the carrier-assigned device IP.
     */
    suspend fun recordEndpointOutcome(
        server: VpnServerDto,
        networkType: String,
        success: Boolean,
        latencyMs: Int? = null,
        epochMs: Long = System.currentTimeMillis()
    ) {
        context.aegisDataStore.edit { prefs ->
            val updated = EndpointHistory.recordOutcome(
                existing = decodeEndpointHistory(prefs[Keys.ENDPOINT_HISTORY_JSON]),
                server = server,
                networkType = networkType,
                success = success,
                nowEpochMs = epochMs,
                latencyMs = latencyMs
            )
            prefs[Keys.ENDPOINT_HISTORY_JSON] = encodeEndpointHistory(updated)
        }
    }

    suspend fun clearTrackedBandwidthUsage() {
        context.aegisDataStore.edit { prefs ->
            prefs.remove(Keys.TRACKED_USAGE_SCOPE_KEY)
            prefs.remove(Keys.TRACKED_USAGE_BYTES)
        }
    }

    private companion object {
        fun encodeSavedFastIps(list: List<SavedFastIp>): String {
            val array = JSONArray()
            list.forEach { fav ->
                array.put(
                    JSONObject()
                        .put("serverId", fav.serverId)
                        .put("exitIp", fav.exitIp)
                        .put("label", fav.label)
                        .put("savedEpochMs", fav.savedEpochMs)
                )
            }
            return array.toString()
        }

        fun encodeEndpointHistory(list: List<EndpointHistoryRecord>): String {
            val array = JSONArray()
            list.forEach { record ->
                array.put(
                    JSONObject()
                        .put("serverId", record.serverId)
                        .put("endpointHost", record.endpointHost)
                        .put("endpointPort", record.endpointPort)
                        .put("protocol", record.protocol)
                        .put("networkType", record.networkType)
                        .put("successCount", record.successCount)
                        .put("failureCount", record.failureCount)
                        .put("lastSuccessEpochMs", record.lastSuccessEpochMs)
                        .put("lastFailureEpochMs", record.lastFailureEpochMs)
                        .put("lastLatencyMs", record.lastLatencyMs ?: JSONObject.NULL)
                )
            }
            return array.toString()
        }

        fun decodeEndpointHistory(json: String?): List<EndpointHistoryRecord> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                val array = JSONArray(json)
                buildList {
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        val serverId = obj.optString("serverId")
                        val host = obj.optString("endpointHost")
                        if (serverId.isBlank() || host.isBlank()) continue
                        add(
                            EndpointHistoryRecord(
                                serverId = serverId,
                                endpointHost = host,
                                endpointPort = obj.optInt("endpointPort", 0),
                                protocol = obj.optString("protocol"),
                                networkType = obj.optString("networkType"),
                                successCount = obj.optInt("successCount", 0).coerceAtLeast(0),
                                failureCount = obj.optInt("failureCount", 0).coerceAtLeast(0),
                                lastSuccessEpochMs = obj.optLong("lastSuccessEpochMs", 0L),
                                lastFailureEpochMs = obj.optLong("lastFailureEpochMs", 0L),
                                lastLatencyMs = if (obj.isNull("lastLatencyMs")) {
                                    null
                                } else {
                                    obj.optInt("lastLatencyMs").takeIf { it > 0 }
                                }
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

        fun decodeSavedFastIps(json: String?): List<SavedFastIp> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                val array = JSONArray(json)
                buildList {
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        val serverId = obj.optString("serverId")
                        if (serverId.isBlank()) continue
                        add(
                            SavedFastIp(
                                serverId = serverId,
                                exitIp = obj.optString("exitIp"),
                                label = obj.optString("label"),
                                savedEpochMs = obj.optLong("savedEpochMs", 0L)
                            )
                        )
                    }
                }.distinctBy { it.serverId }
            }.getOrDefault(emptyList())
        }
    }
}
