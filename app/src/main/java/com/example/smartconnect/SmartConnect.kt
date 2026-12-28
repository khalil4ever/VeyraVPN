package com.example.smartconnect

import com.example.data.api.VpnServerDto
import com.example.data.repository.ProbeResult
import java.util.Locale
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Smart IP Discovery & Automatic Connection Management.
 *
 * Scope and honesty notes:
 * - "Endpoint" always means an authorized VPN server endpoint that already
 *   exists in the app's server feed (host + port + protocol). This code never
 *   invents, scans for, or generates IP addresses or hosts.
 * - The phone's carrier-assigned IP (MTN, Zamtel, ...) is controlled by the
 *   carrier. Nothing here can or claims to force a particular mobile IP.
 *   What this layer does is remember which authorized endpoints worked under
 *   which network conditions (e.g. Cellular vs Wi-Fi), test endpoints with
 *   the app's existing protocol handshake probe, and pick/retry endpoints
 *   automatically when one fails.
 * - Existing VPN configurations, payloads, headers, credentials, protocols
 *   and the tunnel engine are untouched. Selection happens before the
 *   existing connection path is invoked with a chosen server id.
 */

enum class SmartConnectStatus(val label: String) {
    DISABLED("Smart Connect is off"),
    IDLE("Ready"),
    TESTING_ENDPOINTS("Testing endpoints…"),
    CONNECTING("Connecting…"),
    CONNECTED("Connected"),
    RECONNECTING("Reconnecting…"),
    WAITING_FOR_NETWORK("Waiting for network…"),
    FAILED("Connection failed")
}

/** How cross-server failover behaves for a user-initiated connect attempt. */
enum class SmartFailoverMode {
    /** Smart Connect off: exact pre-existing (v1.2.3) failover ordering. */
    ORIGINAL,

    /** Smart Connect on: history/probe-ranked endpoint selection. */
    SMART,

    /** Smart on but automatic reconnection off: single chosen endpoint only. */
    NONE
}

object SmartConnectPolicy {

    fun failoverMode(
        smartDiscoveryEnabled: Boolean,
        smartAutoReconnectEnabled: Boolean
    ): SmartFailoverMode = when {
        !smartDiscoveryEnabled -> SmartFailoverMode.ORIGINAL
        smartAutoReconnectEnabled -> SmartFailoverMode.SMART
        else -> SmartFailoverMode.NONE
    }

    fun shouldRecordHistory(
        smartDiscoveryEnabled: Boolean,
        rememberSuccessfulEnabled: Boolean
    ): Boolean = smartDiscoveryEnabled && rememberSuccessfulEnabled

    /**
     * Network-regain reconnect is only for a session the user started that
     * was interrupted by losing the network. It must never auto-connect on
     * app launch, after a user disconnect, or while the VPN service's own
     * reconnect/network-change handling is already working (tunnel not idle).
     */
    fun shouldAutoReconnectOnNetworkRegain(
        smartDiscoveryEnabled: Boolean,
        smartAutoReconnectEnabled: Boolean,
        armedByInterruptedSession: Boolean,
        userDisconnected: Boolean,
        tunnelIdle: Boolean,
        licenseActivated: Boolean
    ): Boolean =
        smartDiscoveryEnabled &&
            smartAutoReconnectEnabled &&
            armedByInterruptedSession &&
            !userDisconnected &&
            tunnelIdle &&
            licenseActivated
}

/**
 * One endpoint's track record under one kind of network condition.
 * The carrier-assigned device IP is deliberately not stored: it is neither
 * controllable nor needed to rank server endpoints.
 */
data class EndpointHistoryRecord(
    val serverId: String,
    val endpointHost: String,
    val endpointPort: Int,
    val protocol: String,
    val networkType: String,
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val lastSuccessEpochMs: Long = 0L,
    val lastFailureEpochMs: Long = 0L,
    val lastLatencyMs: Int? = null
) {
    val lastActivityEpochMs: Long
        get() = max(lastSuccessEpochMs, lastFailureEpochMs)

    /** Higher is better. Recent success on this network type wins. */
    fun score(nowEpochMs: Long, currentNetworkType: String): Double {
        val total = successCount + failureCount
        if (total == 0) return 0.0
        val successRate = successCount.toDouble() / total.toDouble()
        var score = successCount * 12.0 - failureCount * 9.0 + successRate * 40.0

        if (lastSuccessEpochMs > 0L) {
            val ageDays = (nowEpochMs - lastSuccessEpochMs).coerceAtLeast(0L) / DAY_MS.toDouble()
            // Success memory fades over ~2 weeks so stale endpoints do not
            // permanently outrank currently-working ones.
            score += 30.0 * exp(-ageDays / 14.0)
            if (networkType.equals(currentNetworkType, ignoreCase = true)) {
                score += 15.0
            }
        }
        if (lastFailureEpochMs > lastSuccessEpochMs && lastFailureEpochMs > 0L) {
            val ageDays = (nowEpochMs - lastFailureEpochMs).coerceAtLeast(0L) / DAY_MS.toDouble()
            // A fresh failure is a strong signal, but it also fades: an
            // endpoint that failed last month may work on today's network.
            score -= 25.0 * exp(-ageDays / 3.0)
        }
        lastLatencyMs?.let { latency ->
            score += max(0.0, 10.0 - latency / 100.0)
        }
        return score
    }

    companion object {
        const val DAY_MS: Long = 24L * 60L * 60L * 1000L
    }
}

object EndpointHistory {

    const val MAX_RECORDS: Int = 60

    private fun recordKey(
        serverId: String,
        endpointHost: String,
        endpointPort: Int,
        protocol: String,
        networkType: String
    ): String = listOf(
        serverId,
        endpointHost.trim().lowercase(Locale.ROOT),
        endpointPort.toString(),
        protocol.trim().lowercase(Locale.ROOT),
        networkType.trim().lowercase(Locale.ROOT)
    ).joinToString("|")

    /**
     * Fold one verified outcome into history. Success is only recorded when
     * the tunnel actually reached CONNECTED; failure only for a real
     * endpoint/handshake/timeout failure, never for license or no-network
     * errors (the caller enforces that distinction).
     */
    fun recordOutcome(
        existing: List<EndpointHistoryRecord>,
        server: VpnServerDto,
        networkType: String,
        success: Boolean,
        nowEpochMs: Long,
        latencyMs: Int? = null,
        maxRecords: Int = MAX_RECORDS
    ): List<EndpointHistoryRecord> {
        val host = server.effectiveEndpointHost.trim()
        if (server.id.isBlank() || host.isBlank()) return existing
        val key = recordKey(server.id, host, server.effectiveEndpointPort, server.protocol, networkType)
        val current = existing.firstOrNull {
            recordKey(it.serverId, it.endpointHost, it.endpointPort, it.protocol, it.networkType) == key
        }
        val updated = (current ?: EndpointHistoryRecord(
            serverId = server.id,
            endpointHost = host,
            endpointPort = server.effectiveEndpointPort,
            protocol = server.protocol,
            networkType = networkType
        )).let { record ->
            if (success) {
                record.copy(
                    successCount = record.successCount + 1,
                    lastSuccessEpochMs = nowEpochMs,
                    lastLatencyMs = latencyMs ?: record.lastLatencyMs
                )
            } else {
                record.copy(
                    failureCount = record.failureCount + 1,
                    lastFailureEpochMs = nowEpochMs
                )
            }
        }
        return (listOf(updated) + existing.filter { it !== current })
            .sortedByDescending { it.lastActivityEpochMs }
            .take(maxRecords.coerceAtLeast(1))
    }

    /**
     * History score for a server. Records for the same server id count fully;
     * records for the same endpoint host:port under a different id (feed
     * re-issued the config) count at half weight.
     */
    fun scoreFor(
        server: VpnServerDto,
        history: List<EndpointHistoryRecord>,
        networkType: String,
        nowEpochMs: Long
    ): Double {
        val host = server.effectiveEndpointHost.trim()
        return history.sumOf { record ->
            when {
                record.serverId == server.id ->
                    record.score(nowEpochMs, networkType)
                host.isNotBlank() &&
                    record.endpointHost.equals(host, ignoreCase = true) &&
                    record.endpointPort == server.effectiveEndpointPort ->
                    record.score(nowEpochMs, networkType) * 0.5
                else -> 0.0
            }
        }
    }
}

data class SmartEndpointCandidate(
    val server: VpnServerDto,
    val endpointHost: String,
    val endpointPort: Int,
    val protocol: String,
    val score: Double,
    val reasons: List<String> = emptyList()
)

/**
 * Endpoint discovery = discovering which of the already-authorized feed
 * endpoints are usable right now, ranked for automatic selection. It does
 * not discover new hosts or addresses.
 */
object SmartEndpointDiscovery {

    fun isValidEndpoint(server: VpnServerDto): Boolean =
        server.enabled &&
            server.effectiveEndpointHost.isNotBlank() &&
            server.effectiveEndpointPort in 1..65535

    fun candidates(
        servers: List<VpnServerDto>,
        history: List<EndpointHistoryRecord> = emptyList(),
        networkType: String = "",
        nowEpochMs: Long = System.currentTimeMillis(),
        savedFastIpServerIds: List<String> = emptyList(),
        lastSuccessfulServerId: String? = null,
        origin: VpnServerDto? = null,
        probeResults: Map<String, ProbeResult> = emptyMap(),
        excludedServerIds: Set<String> = emptySet(),
        excludedHosts: Set<String> = emptySet()
    ): List<SmartEndpointCandidate> {
        val excluded = excludedHosts.map { it.trim().lowercase(Locale.ROOT) }.toSet()
        val scored = servers.withIndex()
            .filter { (_, server) ->
                isValidEndpoint(server) &&
                    server.id !in excludedServerIds &&
                    server.effectiveEndpointHost.trim().lowercase(Locale.ROOT) !in excluded &&
                    server.serverHost.trim().lowercase(Locale.ROOT) !in excluded
            }
            .map { (index, server) ->
                val reasons = mutableListOf<String>()
                var score = EndpointHistory.scoreFor(server, history, networkType, nowEpochMs)
                if (score != 0.0) reasons += "history"

                val savedIndex = savedFastIpServerIds.indexOf(server.id)
                if (savedIndex >= 0) {
                    score += max(20.0, 60.0 - savedIndex * 5.0)
                    reasons += "saved-fast-ip"
                }
                if (server.id == lastSuccessfulServerId) {
                    score += 45.0
                    reasons += "last-successful"
                }
                if (origin != null && server.id != origin.id) {
                    val sameRegion = (origin.regionCode.isNotBlank() &&
                        server.regionCode.equals(origin.regionCode, ignoreCase = true)) ||
                        (origin.regionName.isNotBlank() &&
                            server.regionName.equals(origin.regionName, ignoreCase = true))
                    val sameProtocol = origin.protocol.isNotBlank() &&
                        server.protocol.equals(origin.protocol, ignoreCase = true)
                    score += when {
                        sameRegion && sameProtocol -> 25.0
                        sameRegion -> 15.0
                        sameProtocol -> 10.0
                        else -> 0.0
                    }
                    if (sameRegion || sameProtocol) reasons += "similar-to-origin"
                }
                probeResults[server.id]?.let { probe ->
                    if (probe.reachable) {
                        score += 35.0
                        probe.latencyMs?.let { score += max(0.0, 15.0 - it / 100.0) }
                        reasons += "probe-reachable"
                    } else {
                        // A failed probe deprioritizes but never permanently
                        // bans an endpoint: carrier conditions change.
                        score -= 30.0
                        reasons += "probe-unreachable"
                    }
                }
                index to SmartEndpointCandidate(
                        server = server,
                        endpointHost = server.effectiveEndpointHost.trim(),
                        endpointPort = server.effectiveEndpointPort,
                        protocol = server.protocol,
                        score = score,
                        reasons = reasons
                    )
            }

        // One candidate per physical endpoint: duplicate feed entries for the
        // same host:port:protocol must not burn multiple failover attempts.
        val bestByEndpoint = linkedMapOf<String, Pair<Int, SmartEndpointCandidate>>()
        for ((index, candidate) in scored) {
            val key = listOf(
                candidate.endpointHost.lowercase(Locale.ROOT),
                candidate.endpointPort.toString(),
                candidate.protocol.lowercase(Locale.ROOT)
            ).joinToString("|")
            val current = bestByEndpoint[key]
            if (current == null || candidate.score > current.second.score) {
                bestByEndpoint[key] = index to candidate
            }
        }

        return bestByEndpoint.values
            .sortedWith(
                compareByDescending<Pair<Int, SmartEndpointCandidate>> { it.second.score }
                    .thenBy { it.first }
            )
            .map { it.second }
    }

    fun bestCandidate(
        servers: List<VpnServerDto>,
        history: List<EndpointHistoryRecord> = emptyList(),
        networkType: String = "",
        nowEpochMs: Long = System.currentTimeMillis(),
        savedFastIpServerIds: List<String> = emptyList(),
        lastSuccessfulServerId: String? = null,
        origin: VpnServerDto? = null,
        probeResults: Map<String, ProbeResult> = emptyMap(),
        excludedServerIds: Set<String> = emptySet(),
        excludedHosts: Set<String> = emptySet()
    ): SmartEndpointCandidate? = candidates(
        servers = servers,
        history = history,
        networkType = networkType,
        nowEpochMs = nowEpochMs,
        savedFastIpServerIds = savedFastIpServerIds,
        lastSuccessfulServerId = lastSuccessfulServerId,
        origin = origin,
        probeResults = probeResults,
        excludedServerIds = excludedServerIds,
        excludedHosts = excludedHosts
    ).firstOrNull()
}

enum class EndpointTestFailure {
    NONE,
    INVALID_ENDPOINT,
    UNREACHABLE,
    HANDSHAKE_FAILED
}

data class SmartEndpointTestResult(
    val serverId: String,
    val reachable: Boolean,
    val latencyMs: Int?,
    val detail: String,
    val failure: EndpointTestFailure
)

/**
 * Endpoint connectivity tester. The actual probe is injected so production
 * uses the app's existing payload-handshake probe (DNS resolution +
 * reachability + protocol compatibility, payloads unchanged) while unit
 * tests use fakes. Probing is sequential and capped to avoid excessive
 * network requests and battery use.
 */
class SmartEndpointTester(
    private val probe: suspend (VpnServerDto) -> ProbeResult
) {

    suspend fun test(server: VpnServerDto): SmartEndpointTestResult {
        if (!SmartEndpointDiscovery.isValidEndpoint(server)) {
            return SmartEndpointTestResult(
                serverId = server.id,
                reachable = false,
                latencyMs = null,
                detail = "Invalid endpoint",
                failure = EndpointTestFailure.INVALID_ENDPOINT
            )
        }
        val result = probe(server)
        return if (result.reachable) {
            SmartEndpointTestResult(
                serverId = server.id,
                reachable = true,
                latencyMs = result.latencyMs,
                detail = result.detail,
                failure = EndpointTestFailure.NONE
            )
        } else {
            SmartEndpointTestResult(
                serverId = server.id,
                reachable = false,
                latencyMs = null,
                detail = result.detail,
                failure = if (result.detail.contains("handshake", ignoreCase = true)) {
                    EndpointTestFailure.HANDSHAKE_FAILED
                } else {
                    EndpointTestFailure.UNREACHABLE
                }
            )
        }
    }

    /**
     * Probe ranked candidates in order until one passes its handshake.
     * Returns the winner (or null) plus every result, so the caller can
     * update its latency map and still fall back to the best-ranked
     * candidate if probing itself is inconclusive on this network.
     */
    suspend fun firstReachable(
        candidates: List<SmartEndpointCandidate>,
        maxProbes: Int = DEFAULT_MAX_PROBES,
        onTesting: (SmartEndpointCandidate) -> Unit = {}
    ): Pair<SmartEndpointCandidate?, List<SmartEndpointTestResult>> {
        val results = mutableListOf<SmartEndpointTestResult>()
        for (candidate in candidates.take(maxProbes.coerceAtLeast(0))) {
            onTesting(candidate)
            val result = test(candidate.server)
            results += result
            if (result.reachable) return candidate to results
        }
        return null to results
    }

    companion object {
        const val DEFAULT_MAX_PROBES: Int = 3
    }
}

/** Bounded reconnect timing: debounce flapping networks, cap total attempts. */
object SmartReconnectPolicy {

    const val NETWORK_REGAIN_DEBOUNCE_MS: Long = 1_500L
    const val MAX_AUTO_RECONNECT_ATTEMPTS: Int = 10

    fun backoffMs(attempt: Int): Long {
        val safeAttempt = attempt.coerceAtLeast(1)
        // 1.2s, 2.4s, 4.8s, ... capped at 30s. No infinite tight loop.
        return min(30_000L, 1_200L shl min(safeAttempt - 1, 5))
    }

    fun shouldAttempt(attempt: Int, maxAttempts: Int = MAX_AUTO_RECONNECT_ATTEMPTS): Boolean =
        attempt in 1..maxAttempts.coerceAtLeast(1)
}
