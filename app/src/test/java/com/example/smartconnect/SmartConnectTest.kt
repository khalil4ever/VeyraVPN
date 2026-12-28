package com.example.smartconnect

import com.example.data.api.VpnServerDto
import com.example.data.repository.ProbeResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartConnectTest {

    private val now = 1_800_000_000_000L

    private fun server(
        id: String,
        host: String = "$id.example-vpn.test",
        port: Int = 443,
        protocol: String = "vless",
        regionCode: String = "ZA",
        enabled: Boolean = true
    ) = VpnServerDto(
        id = id,
        profileName = "Server $id",
        enabled = enabled,
        regionCode = regionCode,
        regionName = "Region $regionCode",
        protocol = protocol,
        protocolLabel = protocol.uppercase(),
        serverHost = host,
        serverPort = port,
        sniHost = "sni-$id.example-vpn.test",
        wsPath = "/ws-$id",
        customPayloadTemplate = "payload-$id"
    )

    private fun reachable(id: String, latencyMs: Int = 120) =
        ProbeResult(serverId = id, latencyMs = latencyMs, reachable = true, detail = "OK (${latencyMs}ms)")

    private fun unreachable(id: String) =
        ProbeResult(serverId = id, latencyMs = null, reachable = false, detail = "Unavailable")

    // --- Endpoint tester ---------------------------------------------------

    @Test
    fun reachableEndpointPassesTest() = runBlocking {
        val tester = SmartEndpointTester { reachable(it.id, 90) }
        val result = tester.test(server("a"))
        assertTrue(result.reachable)
        assertEquals(90, result.latencyMs)
        assertEquals(EndpointTestFailure.NONE, result.failure)
    }

    @Test
    fun unreachableEndpointIsRejected() = runBlocking {
        val tester = SmartEndpointTester { unreachable(it.id) }
        val result = tester.test(server("a"))
        assertFalse(result.reachable)
        assertEquals(EndpointTestFailure.UNREACHABLE, result.failure)
    }

    @Test
    fun handshakeFailureIsClassifiedAndSkipped() = runBlocking {
        val bad = server("bad")
        val good = server("good")
        val tester = SmartEndpointTester { srv ->
            if (srv.id == "bad") {
                ProbeResult(srv.id, null, false, "Handshake failed: 403")
            } else {
                reachable(srv.id)
            }
        }
        val single = tester.test(bad)
        assertEquals(EndpointTestFailure.HANDSHAKE_FAILED, single.failure)

        val candidates = SmartEndpointDiscovery.candidates(listOf(bad, good), nowEpochMs = now)
        val (winner, results) = tester.firstReachable(candidates)
        assertEquals("good", winner?.server?.id)
        assertEquals(2, results.size)
    }

    @Test
    fun invalidEndpointIsNeverProbed() = runBlocking {
        var probeCalls = 0
        val tester = SmartEndpointTester { probeCalls++; reachable(it.id) }
        val result = tester.test(server("a", host = "", port = 0))
        assertFalse(result.reachable)
        assertEquals(EndpointTestFailure.INVALID_ENDPOINT, result.failure)
        assertEquals(0, probeCalls)
    }

    @Test
    fun probingIsCappedAndSequential() = runBlocking {
        val servers = (1..8).map { server("s$it") }
        var probeCalls = 0
        val tester = SmartEndpointTester { probeCalls++; unreachable(it.id) }
        val candidates = SmartEndpointDiscovery.candidates(servers, nowEpochMs = now)
        val (winner, results) = tester.firstReachable(candidates, maxProbes = 3)
        assertNull(winner)
        assertEquals(3, probeCalls)
        assertEquals(3, results.size)
    }

    // --- Discovery / selection ---------------------------------------------

    @Test
    fun discoveryOnlyReturnsAuthorizedFeedEndpointsUnchanged() {
        val a = server("a")
        val b = server("b")
        val candidates = SmartEndpointDiscovery.candidates(listOf(a, b), nowEpochMs = now)
        assertEquals(setOf("a", "b"), candidates.map { it.server.id }.toSet())
        // Same objects back: configs, payloads, SNI, paths are never rewritten.
        assertSame(a, candidates.first { it.server.id == "a" }.server)
        assertEquals("payload-a", candidates.first { it.server.id == "a" }.server.customPayloadTemplate)
        assertEquals("sni-a.example-vpn.test", candidates.first { it.server.id == "a" }.server.sniHost)
    }

    @Test
    fun disabledInvalidAndDuplicateEndpointsAreExcluded() {
        val good = server("good", host = "shared.example-vpn.test")
        val duplicate = server("dup", host = "shared.example-vpn.test")
        val disabled = server("off", enabled = false)
        val invalid = server("bad", host = "", port = 0)
        val candidates = SmartEndpointDiscovery.candidates(
            listOf(good, duplicate, disabled, invalid),
            nowEpochMs = now
        )
        assertEquals(listOf("good"), candidates.map { it.server.id })
    }

    @Test
    fun previouslySuccessfulEndpointIsPrioritizedOnSameNetwork() {
        val proven = server("proven")
        val unknown = server("unknown")
        var history = emptyList<EndpointHistoryRecord>()
        repeat(3) {
            history = EndpointHistory.recordOutcome(
                history, proven, "Cellular", success = true, nowEpochMs = now - it * 1000L
            )
        }
        val candidates = SmartEndpointDiscovery.candidates(
            servers = listOf(unknown, proven),
            history = history,
            networkType = "Cellular",
            nowEpochMs = now
        )
        assertEquals("proven", candidates.first().server.id)
    }

    @Test
    fun previouslySuccessfulEndpointThatNowFailsYieldsToWorkingOne() = runBlocking {
        val stale = server("stale")
        val fresh = server("fresh")
        var history = emptyList<EndpointHistoryRecord>()
        repeat(2) {
            history = EndpointHistory.recordOutcome(
                history, stale, "Cellular", success = true,
                nowEpochMs = now - 20L * EndpointHistoryRecord.DAY_MS
            )
        }
        // It has started failing recently on this network.
        repeat(3) {
            history = EndpointHistory.recordOutcome(
                history, stale, "Cellular", success = false, nowEpochMs = now - it * 1000L
            )
        }
        val candidates = SmartEndpointDiscovery.candidates(
            servers = listOf(stale, fresh),
            history = history,
            networkType = "Cellular",
            nowEpochMs = now,
            probeResults = mapOf("stale" to unreachable("stale"), "fresh" to reachable("fresh"))
        )
        assertEquals("fresh", candidates.first().server.id)

        // And failover probing also lands on the working endpoint.
        val tester = SmartEndpointTester { srv ->
            if (srv.id == "fresh") reachable(srv.id) else unreachable(srv.id)
        }
        val (winner, _) = tester.firstReachable(candidates)
        assertEquals("fresh", winner?.server?.id)
    }

    @Test
    fun failoverExcludesTriedServersAndHosts() {
        val origin = server("origin", host = "origin.example-vpn.test")
        val sameHost = server("same-host", host = "origin.example-vpn.test", port = 8443)
        val next = server("next")
        val candidates = SmartEndpointDiscovery.candidates(
            servers = listOf(origin, sameHost, next),
            nowEpochMs = now,
            origin = origin,
            excludedServerIds = setOf("origin"),
            excludedHosts = setOf("origin.example-vpn.test")
        )
        assertEquals(listOf("next"), candidates.map { it.server.id })
    }

    @Test
    fun savedFastIpAndLastSuccessfulBoostRanking() {
        val plain = server("plain")
        val saved = server("saved")
        val last = server("last")
        val candidates = SmartEndpointDiscovery.candidates(
            servers = listOf(plain, last, saved),
            nowEpochMs = now,
            savedFastIpServerIds = listOf("saved"),
            lastSuccessfulServerId = "last"
        )
        assertEquals("saved", candidates[0].server.id)
        assertEquals("last", candidates[1].server.id)
        assertEquals("plain", candidates[2].server.id)
    }

    // --- History -------------------------------------------------------------

    @Test
    fun historyRecordsSuccessAndFailurePerNetworkType() {
        val srv = server("a")
        var history = EndpointHistory.recordOutcome(
            emptyList(), srv, "Cellular", success = true, nowEpochMs = now, latencyMs = 140
        )
        history = EndpointHistory.recordOutcome(
            history, srv, "Wi-Fi", success = false, nowEpochMs = now
        )
        assertEquals(2, history.size)
        val cellular = history.first { it.networkType == "Cellular" }
        assertEquals(1, cellular.successCount)
        assertEquals(140, cellular.lastLatencyMs)
        val wifi = history.first { it.networkType == "Wi-Fi" }
        assertEquals(1, wifi.failureCount)
        // Same-network success outranks the other network's record.
        assertTrue(
            EndpointHistory.scoreFor(srv, history, "Cellular", now) >
                EndpointHistory.scoreFor(srv, history, "Wi-Fi", now)
        )
    }

    @Test
    fun historyIsCapped() {
        var history = emptyList<EndpointHistoryRecord>()
        for (i in 1..80) {
            history = EndpointHistory.recordOutcome(
                history, server("s$i"), "Cellular", success = true, nowEpochMs = now + i
            )
        }
        assertEquals(EndpointHistory.MAX_RECORDS, history.size)
    }

    // --- Policy: disabling Smart Connect, network regain --------------------

    @Test
    fun disablingSmartConnectRestoresOriginalBehaviour() {
        assertEquals(
            SmartFailoverMode.ORIGINAL,
            SmartConnectPolicy.failoverMode(
                smartDiscoveryEnabled = false, smartAutoReconnectEnabled = true
            )
        )
        assertEquals(
            SmartFailoverMode.ORIGINAL,
            SmartConnectPolicy.failoverMode(
                smartDiscoveryEnabled = false, smartAutoReconnectEnabled = false
            )
        )
        assertEquals(
            SmartFailoverMode.SMART,
            SmartConnectPolicy.failoverMode(
                smartDiscoveryEnabled = true, smartAutoReconnectEnabled = true
            )
        )
        assertEquals(
            SmartFailoverMode.NONE,
            SmartConnectPolicy.failoverMode(
                smartDiscoveryEnabled = true, smartAutoReconnectEnabled = false
            )
        )
        assertFalse(
            SmartConnectPolicy.shouldRecordHistory(
                smartDiscoveryEnabled = false, rememberSuccessfulEnabled = true
            )
        )
    }

    @Test
    fun networkRegainReconnectOnlyForInterruptedUserSession() {
        fun should(
            armed: Boolean = true,
            userDisconnected: Boolean = false,
            tunnelIdle: Boolean = true,
            discovery: Boolean = true,
            autoReconnect: Boolean = true,
            license: Boolean = true
        ) = SmartConnectPolicy.shouldAutoReconnectOnNetworkRegain(
            smartDiscoveryEnabled = discovery,
            smartAutoReconnectEnabled = autoReconnect,
            armedByInterruptedSession = armed,
            userDisconnected = userDisconnected,
            tunnelIdle = tunnelIdle,
            licenseActivated = license
        )

        // Mobile network dropped mid-session and came back: reconnect.
        assertTrue(should())
        // Never on launch / without an interrupted session.
        assertFalse(should(armed = false))
        // Never undo a user disconnect.
        assertFalse(should(userDisconnected = true))
        // Never compete with the VPN service while it is still working.
        assertFalse(should(tunnelIdle = false))
        // Respect the toggles and license gate.
        assertFalse(should(discovery = false))
        assertFalse(should(autoReconnect = false))
        assertFalse(should(license = false))
    }

    @Test
    fun reconnectBackoffIsBounded() {
        assertEquals(1_200L, SmartReconnectPolicy.backoffMs(1))
        assertTrue(SmartReconnectPolicy.backoffMs(3) > SmartReconnectPolicy.backoffMs(2))
        assertEquals(30_000L, SmartReconnectPolicy.backoffMs(50))
        assertTrue(SmartReconnectPolicy.shouldAttempt(10))
        assertFalse(SmartReconnectPolicy.shouldAttempt(11))
        assertFalse(SmartReconnectPolicy.shouldAttempt(0))
    }
}
