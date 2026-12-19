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
import java.util.Locale
import kotlinx.coroutines.flow.Flow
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
    val trackedUsageBytes: Long = 0L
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
            trackedUsageBytes = (prefs[Keys.TRACKED_USAGE_BYTES] ?: 0L).coerceAtLeast(0L)
        )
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

    suspend fun clearTrackedBandwidthUsage() {
        context.aegisDataStore.edit { prefs ->
            prefs.remove(Keys.TRACKED_USAGE_SCOPE_KEY)
            prefs.remove(Keys.TRACKED_USAGE_BYTES)
        }
    }
}
