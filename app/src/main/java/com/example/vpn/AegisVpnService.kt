package com.example.vpn

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.api.VpnFeedApiService
import com.example.data.api.VpnFeedResponse
import com.example.data.api.VpnServerDto
import com.example.data.preferences.DnsProvider
import com.example.data.preferences.UserPreferences
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.repository.ResolvedSubscription
import com.example.data.repository.SubscriptionMatchSource
import com.example.data.repository.SubscriptionRepository
import com.example.data.repository.VpnAccessEvaluation
import com.khalil4ever.veyravpn.license.LicenseOutcome
import com.khalil4ever.veyravpn.license.LicenseRepository
import com.khalil4ever.veyravpn.license.StoredLicenseSession
import com.squareup.moshi.Moshi
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class AegisVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var tunnelJob: Job? = null
    private var reconnectJob: Job? = null
    private var sweeperJob: Job? = null
    private var subscriptionEnforcerJob: Job? = null

    private var tunInterface: ParcelFileDescriptor? = null
    private var tcpEngine: TunTcpEngine? = null
    private var udpEngine: UdpForwarderEngine? = null
    private var sshTunnelManager: SshWsTunnelManager? = null
    private var dnsResolver: TunnelDnsResolver? = null
    private var activeSocketPool: UpgradedSocketPool? = null

    private val writeLock = Any()
    private val tunnelGeneration = AtomicLong(0L)
    private val userStopped = AtomicBoolean(false)
    private val sessionFlushedBytes = AtomicLong(0L)

    @Volatile
    private var activeUsageScopeKey: String? = null

    @Volatile
    private var latestPreferences: UserPreferences = UserPreferences()

    @Volatile
    private var lastObservedAccessKey: String? = null

    @Volatile
    private var lastServerId: String? = null

    @Volatile
    private var currentUnderlyingNetHandle: Long? = null

    @Volatile
    private var networkWakeSignal: CompletableDeferred<Unit>? = null

    private var networkCallbackRegistered: Boolean = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private lateinit var prefsRepo: UserPreferencesRepository
    private lateinit var androidDeviceId: String
    private val moshi: Moshi = VpnFeedApiService.createMoshi()
    private val apiService: VpnFeedApiService = VpnFeedApiService.create(moshi)
    private lateinit var subscriptionRepository: SubscriptionRepository
    private lateinit var licenseRepository: LicenseRepository

    @SuppressLint("HardwareIds")
    override fun onCreate() {
        super.onCreate()
        prefsRepo = UserPreferencesRepository(applicationContext)
        subscriptionRepository = SubscriptionRepository(apiService, prefsRepo)
        licenseRepository = LicenseRepository(applicationContext)
        androidDeviceId = runCatching {
            Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }.getOrNull() ?: "Unavailable"

        serviceScope.launch {
            prefsRepo.preferencesFlow.collect { prefs ->
                val prevKey = lastObservedAccessKey
                latestPreferences = prefs
                lastObservedAccessKey = prefs.savedAccessKey
                if (prevKey != null && prevKey != prefs.savedAccessKey) {
                    onAccessKeyPreferenceChanged(prefs)
                }
            }
        }

        createNotificationChannel()
        registerUnderlyingNetworkCallback()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CONNECT -> {
                userStopped.set(false)
                val serverId = intent.getStringExtra(EXTRA_SERVER_ID)
                PayloadHandshakeHelper.clearHostCache()
                promoteToForeground(getString(R.string.vpn_connecting_title), "Connecting to server…")
                startTunnelForServerId(serverId = serverId, reconnectAttempt = 0, reason = null)
                return START_STICKY
            }

            ACTION_RECONNECT -> {
                userStopped.set(false)
                val serverId = intent.getStringExtra(EXTRA_SERVER_ID)
                    ?: lastServerId
                    ?: VpnStateHolder.state.value.activeServer?.id
                PayloadHandshakeHelper.clearHostCache()
                promoteToForeground(getString(R.string.vpn_reconnecting_title), "Reconnecting to server…")
                startTunnelForServerId(serverId = serverId, reconnectAttempt = 0, reason = null)
                return START_STICKY
            }

            ACTION_DISCONNECT -> {
                stopTunnel("Disconnected from notification/app")
                return START_NOT_STICKY
            }

            ACTION_DISCONNECT_SUBSCRIPTION -> {
                val reason = intent.getStringExtra(EXTRA_DISCONNECT_REASON)
                    ?: "Subscription verification failed. VPN disconnected."
                disconnectDueToSubscription(VpnStateHolder.state.value.activeServer, reason)
                return START_NOT_STICKY
            }

            else -> {
                userStopped.set(false)
                promoteToForeground(getString(R.string.vpn_connecting_title), "Connecting to server…")
                startTunnelForServerId(serverId = null, reconnectAttempt = 0, reason = null)
                return START_STICKY
            }
        }
    }

    private fun registerUnderlyingNetworkCallback() {
        if (networkCallbackRegistered) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()

        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
                if (caps != null &&
                    !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_IMS) ||
                        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_MMS))
                ) {
                    return
                }
                val handle = network.networkHandle
                val previous = currentUnderlyingNetHandle
                currentUnderlyingNetHandle = handle
                if (previous == null || previous == handle) return

                val state = VpnStateHolder.state.value
                if (userStopped.get()) return

                if (state.status == ConnectionStatus.RECONNECTING) {
                    networkWakeSignal?.complete(Unit)
                    return
                }

                if (state.status == ConnectionStatus.CONNECTED) {
                    serviceScope.launch {
                        val prefs = runCatching { prefsRepo.preferencesFlow.first() }.getOrNull()
                            ?: return@launch
                        if (!prefs.reconnectOnNetworkChange || userStopped.get()) return@launch
                        delay(500L)
                        if (currentUnderlyingNetHandle != handle || userStopped.get()) return@launch
                        val active = VpnStateHolder.state.value
                        if (active.status == ConnectionStatus.CONNECTED && active.activeServer != null) {
                            PayloadHandshakeHelper.clearHostCache()
                            VpnStateHolder.appendDiagnostic("Network changed • Refreshing tunnel…")
                            startTunnelForServerId(active.activeServer.id, 1, "Network switched")
                        }
                    }
                }
            }
        }

        runCatching {
            cm.registerNetworkCallback(request, cb)
            networkCallback = cb
            networkCallbackRegistered = true
        }
    }

    private fun unregisterUnderlyingNetworkCallback() {
        if (!networkCallbackRegistered) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        networkCallback?.let { cb ->
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
        networkCallbackRegistered = false
    }

    private fun startTunnelForServerId(serverId: String?, reconnectAttempt: Int, reason: String?) {
        val attemptId = tunnelGeneration.incrementAndGet()
        val previousJob = tunnelJob
        val previousReconnect = reconnectJob
        reconnectJob = null
        networkWakeSignal?.cancel()
        networkWakeSignal = null
        tearDownActiveResources()

        tunnelJob = serviceScope.launch {
            previousReconnect?.cancelAndJoin()
            previousJob?.cancelAndJoin()

            if (tunnelGeneration.get() != attemptId || userStopped.get()) return@launch

            val prefs = prefsRepo.preferencesFlow.first()
            val cachedFeed = prefs.cachedFeedJson?.let { json ->
                runCatching { moshi.adapter(VpnFeedResponse::class.java).fromJson(json) }.getOrNull()
            }

            val combinedServers = (cachedFeed?.activeConfigs.orEmpty() + cachedFeed?.servers.orEmpty())
                .distinctBy { it.id }
            val enabledServers = combinedServers.filter { it.enabled }
            val servers = enabledServers.ifEmpty { combinedServers }

            val targetId = serverId ?: lastServerId ?: prefs.selectedServerId
            val server = servers.firstOrNull { it.id == targetId } ?: servers.firstOrNull()
            if (server == null) {
                if (tunnelGeneration.get() == attemptId && !userStopped.get()) {
                    VpnStateHolder.setError(null, "Failed to connect: No server available. Refresh the server list.")
                    stopForegroundAndSelf()
                }
                return@launch
            }

            val netInfo = NetworkIpMonitor.resolveCurrentMobileIp(this@AegisVpnService)
            if (!netInfo.isConnected) {
                disconnectDueToSubscription(
                    server,
                    "No network connection. Connect to Wi-Fi or Mobile Data and try again."
                )
                return@launch
            }

            val accessEval = evaluateVeyraLicenseAccess(preferOfflineGrace = !netInfo.hasInternet)

            if (tunnelGeneration.get() != attemptId || userStopped.get()) return@launch

            val needsTunnelSubscriptionVerify = false

            if (accessEval is VpnAccessEvaluation.Denied) {
                disconnectDueToSubscription(server, accessEval.reason)
                return@launch
            }

            lastServerId = server.id
            val dns = prefs.dnsProvider
            val protocolLabel = server.protocolLabel.ifBlank { server.protocol }

            VpnStateHolder.setConnecting(
                server = server,
                dnsIp = dns.primaryIp,
                strictAllTraffic = prefs.strictAllTrafficRoute,
                reconnectAttempt = reconnectAttempt,
                reconnectMaxAttempts = prefs.reconnectMaxAttempts
            )
            if (!reason.isNullOrBlank()) {
                VpnStateHolder.appendDiagnostic(reason)
            }
            val title = if (reconnectAttempt > 0) {
                getString(R.string.vpn_reconnecting_title)
            } else {
                getString(R.string.vpn_connecting_title)
            }
            updateNotification(title, "${server.regionFlag} ${server.regionName} • $protocolLabel")

            val isSshServer = server.protocol.contains("ssh", ignoreCase = true) ||
                server.category.equals("SSH", ignoreCase = true) ||
                server.protocolLabel.contains("ssh", ignoreCase = true)

            var activeSshManager: SshWsTunnelManager? = null
            val handshake = if (isSshServer) {
                val manager = SshWsTunnelManager(this@AegisVpnService, server)
                sshTunnelManager = manager
                if (tunnelGeneration.get() == attemptId) {
                    VpnStateHolder.updateConnectingStatus(
                        "Authenticating with SSH server…",
                        "Authenticating SSH session • Protocol: $protocolLabel"
                    )
                }
                when (
                    val res = TunnelConnectionVerifier.authenticateSsh(
                        server = server,
                        sshManager = manager,
                        isCancelled = { tunnelGeneration.get() != attemptId || userStopped.get() },
                        onStageUpdate = { stage ->
                            if (tunnelGeneration.get() == attemptId && !userStopped.get()) {
                                VpnStateHolder.updateConnectingStatus(stage, stage)
                                updateNotification(
                                    getString(R.string.vpn_connecting_title),
                                    "${server.regionFlag} ${server.regionName} • $stage"
                                )
                            }
                        }
                    )
                ) {
                    is TunnelConnectionVerifier.Result.Success -> {
                        activeSshManager = manager
                        if (tunnelGeneration.get() == attemptId) {
                            VpnStateHolder.appendDiagnostic(res.detail)
                        }
                        HandshakeOutcome(reachable = true, latencyMs = res.latencyMs)
                    }

                    is TunnelConnectionVerifier.Result.Failure -> {
                        manager.disconnect()
                        sshTunnelManager = null
                        if (tunnelGeneration.get() == attemptId) {
                            VpnStateHolder.appendDiagnostic(res.diagnostic)
                        }
                        HandshakeOutcome(reachable = false, latencyMs = null, failureReason = res.reason)
                    }
                }
            } else {
                verifyServerHandshake(server, dns, attemptId)
            }

            if (tunnelGeneration.get() != attemptId || userStopped.get()) {
                runCatching { handshake.preUpgradedConnection?.socket?.close() }
                activeSshManager?.disconnect()
                return@launch
            }

            if (!handshake.reachable) {
                runCatching { handshake.preUpgradedConnection?.socket?.close() }
                activeSshManager?.disconnect()
                sshTunnelManager = null

                val netNow = NetworkIpMonitor.resolveCurrentMobileIp(this@AegisVpnService)
                if (reconnectAttempt == 0 && !netNow.isConnected) {
                    disconnectDueToSubscription(
                        server,
                        "No network connection. Connect to Wi-Fi or Mobile Data and try again."
                    )
                    return@launch
                }

                if (reconnectAttempt != 0) {
                    scheduleReconnectOrFail(
                        server = server,
                        prefs = prefs,
                        failedAttempt = reconnectAttempt,
                        reason = handshake.failureReason,
                        attemptId = attemptId
                    )
                    return@launch
                }

                userStopped.set(true)
                val serverLabel = server.regionName
                    .ifBlank { server.profileName }
                    .ifBlank { "Selected" }
                val message = handshake.failureReason.ifBlank {
                    "$serverLabel ($protocolLabel) server is not working."
                }
                VpnStateHolder.setError(server, message)
                stopForegroundAndSelf()
                return@launch
            }

            val finalAccessEval = if (needsTunnelSubscriptionVerify) {
                VpnStateHolder.updateConnectingStatus(
                    "Verifying access key over tunnel…",
                    "Checking access key over zero-bundle tunnel…"
                )
                val verified = runCatching {
                    val tunnelApi = TunnelHttpSocketBridge.createApiServiceOverTunnel(
                        vpnService = this@AegisVpnService,
                        server = server,
                        dns = dns,
                        sshManager = activeSshManager
                    )
                    val feed = tunnelApi.getSubscriptions()
                    subscriptionRepository.cacheAndResolveSubscription(
                        feed = feed,
                        email = null,
                        androidDeviceId = androidDeviceId,
                        accessKeyInput = prefs.savedAccessKey
                    )
                }.getOrElse {
                    VpnAccessEvaluation.Denied(
                        reason = "Not connected — unable to verify access key over the tunnel.",
                        isNetworkError = true
                    )
                }

                if (tunnelGeneration.get() != attemptId || userStopped.get()) {
                    runCatching { handshake.preUpgradedConnection?.socket?.close() }
                    activeSshManager?.disconnect()
                    return@launch
                }

                if (verified is VpnAccessEvaluation.Denied) {
                    runCatching { handshake.preUpgradedConnection?.socket?.close() }
                    activeSshManager?.disconnect()
                    sshTunnelManager = null
                    disconnectDueToSubscription(server, verified.reason)
                    return@launch
                }
                verified
            } else {
                accessEval
            }

            val pfd = establishTun(server, dns, prefs.strictAllTrafficRoute)
            if (pfd == null) {
                runCatching { handshake.preUpgradedConnection?.socket?.close() }
                activeSshManager?.disconnect()
                sshTunnelManager = null
                if (tunnelGeneration.get() == attemptId && !userStopped.get()) {
                    VpnStateHolder.setError(
                        server,
                        "Failed to connect: Unable to establish VPN interface for $protocolLabel."
                    )
                    stopForegroundAndSelf()
                }
                return@launch
            }

            if (tunnelGeneration.get() != attemptId || userStopped.get()) {
                runCatching { handshake.preUpgradedConnection?.socket?.close() }
                runCatching { pfd.close() }
                activeSshManager?.disconnect()
                return@launch
            }

            tunInterface = pfd
            val statusLabel = when {
                isSshServer && handshake.latencyMs != null ->
                    "SSH Authenticated • $protocolLabel • ${handshake.latencyMs}ms"
                isSshServer ->
                    "SSH Authenticated • $protocolLabel"
                handshake.latencyMs != null ->
                    "Server Receiving Data • $protocolLabel • ${handshake.latencyMs}ms"
                else ->
                    "Server Receiving Data • $protocolLabel"
            }

            VpnStateHolder.setConnected(
                server = server,
                latencyMs = handshake.latencyMs,
                handshakeStatus = statusLabel,
                dnsIp = dns.primaryIp,
                strictAllTraffic = prefs.strictAllTrafficRoute
            )
            sessionFlushedBytes.set(0L)
            activeUsageScopeKey = (finalAccessEval as? VpnAccessEvaluation.Granted)?.subscription?.let { sub ->
                SubscriptionRepository.usageScopeKey(sub.accessKey, sub.expiryDate, sub.bandwidthLimitGb)
            }
            updateNotification(
                getString(R.string.vpn_connected_title),
                "${server.regionFlag} ${server.regionName} • $protocolLabel"
            )

            startSubscriptionEnforcer(server, attemptId, finalAccessEval)

            if (!netInfo.hasInternet && !needsTunnelSubscriptionVerify && prefs.savedAccessKey.isNotBlank()) {
                val sshRef = activeSshManager
                serviceScope.launch {
                    delay(1500L)
                    if (tunnelGeneration.get() != attemptId || userStopped.get()) return@launch
                    val refreshed = runCatching {
                        val tunnelApi = TunnelHttpSocketBridge.createApiServiceOverTunnel(
                            vpnService = this@AegisVpnService,
                            server = server,
                            dns = dns,
                            sshManager = sshRef
                        )
                        val feed = tunnelApi.getSubscriptions()
                        subscriptionRepository.cacheAndResolveSubscription(
                            feed = feed,
                            email = null,
                            androidDeviceId = androidDeviceId,
                            accessKeyInput = prefs.savedAccessKey
                        )
                    }.getOrNull()

                    if (refreshed is VpnAccessEvaluation.Denied &&
                        !refreshed.isNetworkError &&
                        tunnelGeneration.get() == attemptId &&
                        !userStopped.get()
                    ) {
                        disconnectDueToSubscription(server, refreshed.reason)
                    }
                }
            }

            runPacketLoop(
                pfd = pfd,
                server = server,
                dns = dns,
                prefs = prefs,
                sshManager = activeSshManager,
                attemptId = attemptId,
                preUpgradedConnection = handshake.preUpgradedConnection
            )
        }
    }

    private fun scheduleReconnectOrFail(
        server: VpnServerDto,
        prefs: UserPreferences,
        failedAttempt: Int,
        reason: String,
        attemptId: Long
    ) {
        if (userStopped.get() || tunnelGeneration.get() != attemptId) return

        val protocolLabel = server.protocolLabel.ifBlank { server.protocol }
        val nextAttempt = failedAttempt + 1
        val maxAttempts = prefs.reconnectMaxAttempts

        if (!prefs.autoReconnectEnabled || (maxAttempts > 0 && nextAttempt > maxAttempts)) {
            val cleanReason = if (reason.startsWith("Not connected", ignoreCase = true)) {
                reason
            } else {
                "Not connected — ${server.regionName} ($protocolLabel): $reason"
            }
            VpnStateHolder.setError(server, cleanReason)
            stopForegroundAndSelf()
            return
        }

        val delaySec = backoffSecondsForAttempt(nextAttempt)
        val maxStr = if (maxAttempts <= 0) "∞" else maxAttempts.toString()

        VpnStateHolder.setReconnecting(
            server = server,
            attempt = nextAttempt,
            maxAttempts = maxAttempts,
            nextInSec = delaySec,
            reason = reason,
            dnsIp = prefs.dnsProvider.primaryIp,
            strictAllTraffic = prefs.strictAllTrafficRoute
        )
        updateNotification(
            getString(R.string.vpn_reconnecting_title),
            "Attempt $nextAttempt/$maxStr in ${delaySec}s • ${server.regionName}"
        )

        val signal = CompletableDeferred<Unit>()
        networkWakeSignal = signal
        reconnectJob = serviceScope.launch {
            var sec = delaySec
            while (sec > 0) {
                if (!isActive || userStopped.get() || tunnelGeneration.get() != attemptId) return@launch
                VpnStateHolder.updateReconnectCountdown(sec)
                updateNotification(
                    getString(R.string.vpn_reconnecting_title),
                    "Attempt $nextAttempt/$maxStr in ${sec}s • ${server.regionName}"
                )
                val wokeEarly = withTimeoutOrNull(1000L) { signal.await() } != null
                if (wokeEarly) break
                sec--
            }
            if (!isActive || userStopped.get() || tunnelGeneration.get() != attemptId) return@launch
            PayloadHandshakeHelper.clearHostCache()
            startTunnelForServerId(
                serverId = server.id,
                reconnectAttempt = nextAttempt,
                reason = "Auto-reconnect attempt $nextAttempt/$maxStr"
            )
        }
    }

    private fun flushTrackedUsageAsync(scopeKeyOverride: String? = activeUsageScopeKey) {
        val scopeKey = scopeKeyOverride?.takeIf { it.isNotBlank() } ?: return
        val snap = VpnStateHolder.state.value
        val totalTunnelBytes = (snap.txBytes + snap.rxBytes).coerceAtLeast(0L)
        val prevFlushed = sessionFlushedBytes.get()
        val delta = (totalTunnelBytes - prevFlushed).coerceAtLeast(0L)
        if (delta > 0L && sessionFlushedBytes.compareAndSet(prevFlushed, prevFlushed + delta)) {
            CoroutineScope(Dispatchers.IO).launch {
                runCatching {
                    prefsRepo.addTrackedBandwidthBytes(scopeKey, delta)
                }
            }
        }
    }

    private suspend fun flushTrackedUsageNow(scopeKeyOverride: String? = activeUsageScopeKey): Long? {
        val scopeKey = scopeKeyOverride?.takeIf { it.isNotBlank() } ?: return null
        val snap = VpnStateHolder.state.value
        val totalTunnelBytes = (snap.txBytes + snap.rxBytes).coerceAtLeast(0L)
        val prevFlushed = sessionFlushedBytes.get()
        val delta = (totalTunnelBytes - prevFlushed).coerceAtLeast(0L)
        if (delta > 0L && sessionFlushedBytes.compareAndSet(prevFlushed, prevFlushed + delta)) {
            return runCatching {
                prefsRepo.addTrackedBandwidthBytes(scopeKey, delta)
            }.getOrNull()
        }
        return null
    }

    private fun tearDownActiveResources() {
        flushTrackedUsageAsync(activeUsageScopeKey)
        activeUsageScopeKey = null
        subscriptionEnforcerJob?.cancel()
        subscriptionEnforcerJob = null
        sweeperJob?.cancel()
        sweeperJob = null
        activeSocketPool?.close()
        activeSocketPool = null
        tcpEngine?.closeAll()
        tcpEngine = null
        udpEngine?.closeAll()
        udpEngine = null
        dnsResolver?.close()
        dnsResolver = null
        sshTunnelManager?.disconnect()
        sshTunnelManager = null
        closeTunInterface()
    }

    private data class HandshakeOutcome(
        val reachable: Boolean,
        val latencyMs: Int?,
        val failureReason: String = "",
        val preUpgradedConnection: PayloadHandshakeHelper.UpgradedConnection? = null
    )

    private fun verifyServerHandshake(
        server: VpnServerDto,
        dns: DnsProvider,
        attemptId: Long
    ): HandshakeOutcome {
        val protocolLabel = server.protocolLabel.ifBlank { server.protocol }
        val isV2RayServer = server.protocol.contains("vless", ignoreCase = true) ||
            server.protocol.contains("vmess", ignoreCase = true) ||
            server.protocolLabel.contains("vless", ignoreCase = true) ||
            server.protocolLabel.contains("vmess", ignoreCase = true) ||
            server.protocolLabel.contains("v2ray", ignoreCase = true) ||
            server.category.equals("V2Ray", ignoreCase = true)

        if (isV2RayServer) {
            if (tunnelGeneration.get() == attemptId) {
                VpnStateHolder.updateConnectingStatus(
                    "Connecting to V2Ray server…",
                    "Checking V2Ray server connection • Protocol: $protocolLabel"
                )
            }
            return when (
                val res = TunnelConnectionVerifier.verifyV2Ray(
                    vpnService = this,
                    server = server,
                    dns = dns,
                    scope = serviceScope,
                    timeoutMs = 5500L,
                    isCancelled = { tunnelGeneration.get() != attemptId || userStopped.get() },
                    onStageUpdate = { stage ->
                        if (tunnelGeneration.get() == attemptId && !userStopped.get()) {
                            VpnStateHolder.updateConnectingStatus(stage, stage)
                            updateNotification(
                                getString(R.string.vpn_connecting_title),
                                "${server.regionFlag} ${server.regionName} • $stage"
                            )
                        }
                    }
                )
            ) {
                is TunnelConnectionVerifier.Result.Success -> {
                    if (tunnelGeneration.get() == attemptId) {
                        VpnStateHolder.appendDiagnostic(res.detail)
                    }
                    HandshakeOutcome(reachable = true, latencyMs = res.latencyMs)
                }

                is TunnelConnectionVerifier.Result.Failure -> {
                    if (tunnelGeneration.get() == attemptId) {
                        VpnStateHolder.appendDiagnostic(res.diagnostic)
                    }
                    HandshakeOutcome(reachable = false, latencyMs = null, failureReason = res.reason)
                }
            }
        }

        val upgraded = PayloadHandshakeHelper.openUpgradedSocket(
            server = server,
            vpnService = this,
            timeoutMs = 5000
        )
        if (upgraded != null) {
            if (tunnelGeneration.get() == attemptId) {
                VpnStateHolder.appendDiagnostic("Handshake OK • Protocol: $protocolLabel")
            }
            return HandshakeOutcome(
                reachable = true,
                latencyMs = upgraded.rttMs,
                preUpgradedConnection = upgraded
            )
        }

        val serverLabel = server.regionName
            .ifBlank { server.profileName }
            .ifBlank { "Selected" }
        if (tunnelGeneration.get() == attemptId) {
            VpnStateHolder.appendDiagnostic("Connection failed • Protocol: $protocolLabel")
        }
        return HandshakeOutcome(
            reachable = false,
            latencyMs = null,
            failureReason = "$serverLabel ($protocolLabel) server is not responding or rejected the handshake."
        )
    }

    private fun establishTun(
        server: VpnServerDto,
        dns: DnsProvider,
        strictAllTraffic: Boolean
    ): ParcelFileDescriptor? {
        return try {
            val builder = Builder()
                .setSession(server.profileName.ifBlank { "Godki 5.0 VPN" })
                .setMtu(1500)
                .addAddress("10.8.0.2", 32)
                .addDnsServer(dns.primaryIp)
                .addDnsServer(dns.secondaryIp)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setMetered(false)
            }
            runCatching { builder.addDisallowedApplication(packageName) }

            if (strictAllTraffic) {
                builder.addRoute("0.0.0.0", 0)
            } else {
                builder.addRoute(dns.primaryIp, 32)
                builder.addRoute(dns.secondaryIp, 32)
                builder.addRoute("10.8.0.0", 24)
            }
            builder.establish()
        } catch (_: Exception) {
            null
        }
    }

    private fun runPacketLoop(
        pfd: ParcelFileDescriptor,
        server: VpnServerDto,
        dns: DnsProvider,
        prefs: UserPreferences,
        sshManager: SshWsTunnelManager?,
        attemptId: Long,
        preUpgradedConnection: PayloadHandshakeHelper.UpgradedConnection?
    ) {
        val input = FileInputStream(pfd.fileDescriptor)
        val output = FileOutputStream(pfd.fileDescriptor)
        val buffer = ByteArray(32_767)

        val wsPool = if (sshManager == null && server.transport.equals("ws", ignoreCase = true)) {
            UpgradedSocketPool(
                vpnService = this,
                server = server,
                scope = serviceScope,
                targetPoolSize = 3
            ).also { pool ->
                activeSocketPool = pool
                pool.refillAsync()
            }
        } else {
            null
        }

        val writeToTunSafe: (ByteArray) -> Unit = { packet ->
            synchronized(writeLock) {
                if (tunnelGeneration.get() == attemptId && tunInterface != null) {
                    runCatching {
                        output.write(packet)
                        output.flush()
                    }
                }
            }
        }

        val triggerDropRecovery: (String) -> Unit = { dropReason ->
            serviceScope.launch {
                if (userStopped.get()) return@launch
                if (!tunnelGeneration.compareAndSet(attemptId, attemptId + 1L)) return@launch
                val nextGen = tunnelGeneration.get()
                tunnelJob?.cancel()
                tunnelJob = null
                tearDownActiveResources()
                val latestPrefs = runCatching { prefsRepo.preferencesFlow.first() }.getOrDefault(prefs)
                scheduleReconnectOrFail(
                    server = server,
                    prefs = latestPrefs,
                    failedAttempt = 0,
                    reason = dropReason,
                    attemptId = nextGen
                )
            }
        }

        val engine = TunTcpEngine(
            vpnService = this,
            server = server,
            scope = serviceScope,
            writeToTun = writeToTunSafe,
            sshTunnelManager = sshManager,
            socketPool = wsPool,
            onGatewayUnreachable = {
                if (tunnelGeneration.get() == attemptId) {
                    triggerDropRecovery("Tunnel gateway stopped responding.")
                }
            }
        )
        tcpEngine = engine

        val udpForwarder = UdpForwarderEngine(
            vpnService = this,
            server = server,
            scope = serviceScope,
            writeToTun = writeToTunSafe,
            socketPool = wsPool
        )
        udpEngine = udpForwarder

        val helperSummary = if (prefs.udpHelperEnabled &&
            UdpForwarderHelper.isValidIpv4Unicast(prefs.udpHelperAddress)
        ) {
            " • Helper active"
        } else {
            ""
        }
        VpnStateHolder.appendDiagnostic("UDP Forwarder: ${prefs.udpForwardMode.label}$helperSummary")

        val resolver = TunnelDnsResolver(
            vpnService = this,
            server = server,
            dns = dns,
            sshTunnelManager = sshManager,
            socketPool = wsPool,
            onTunnelSuccess = { engine.resetGatewayFailures() }
        )
        dnsResolver = resolver

        serviceScope.launch {
            resolver.warmUp(preUpgradedConnection)
        }

        val isV2RayServer = sshManager == null && (
            server.protocol.contains("vless", ignoreCase = true) ||
                server.protocol.contains("vmess", ignoreCase = true) ||
                server.protocolLabel.contains("vless", ignoreCase = true) ||
                server.protocolLabel.contains("vmess", ignoreCase = true) ||
                server.protocolLabel.contains("v2ray", ignoreCase = true) ||
                server.category.equals("V2Ray", ignoreCase = true)
            )

        sweeperJob?.cancel()
        sweeperJob = serviceScope.launch {
            var lastSweptRxBytes = VpnStateHolder.state.value.rxBytes
            var lastSweptTxBytes = VpnStateHolder.state.value.txBytes
            var idleNoRxTicks = 0
            var v2rayProbeFailures = 0
            var sweepTick = 0

            while (tunnelGeneration.get() == attemptId && tunInterface != null) {
                delay(12_000L)
                if (tunnelGeneration.get() != attemptId || tunInterface == null) break

                sweepTick++
                if (sweepTick % 2 == 0) {
                    engine.sweepIdleSessions()
                    udpForwarder.sweepIdleBindings()
                    wsPool?.pruneExpired()
                    wsPool?.refillAsync()
                }

                val currentPrefs = runCatching { prefsRepo.preferencesFlow.first() }.getOrDefault(prefs)
                latestPreferences = currentPrefs

                if (currentPrefs.keepAliveEnabled && sshManager != null && !sshManager.isConnected()) {
                    triggerDropRecovery("Not connected — SSH session disconnected.")
                    break
                }

                if (isV2RayServer && currentPrefs.keepAliveEnabled) {
                    val snapshot = VpnStateHolder.state.value
                    val rxIncreased = snapshot.rxBytes > lastSweptRxBytes
                    val txWithoutRx = snapshot.txBytes > lastSweptTxBytes && !rxIncreased
                    lastSweptRxBytes = snapshot.rxBytes
                    lastSweptTxBytes = snapshot.txBytes

                    if (rxIncreased) {
                        idleNoRxTicks = 0
                        v2rayProbeFailures = 0
                    } else {
                        idleNoRxTicks++
                        if (txWithoutRx || idleNoRxTicks >= 3) {
                            idleNoRxTicks = 0
                            val health = TunnelConnectionVerifier.verifyV2Ray(
                                vpnService = this@AegisVpnService,
                                server = server,
                                dns = dns,
                                scope = serviceScope,
                                timeoutMs = 3200L,
                                isCancelled = { tunnelGeneration.get() != attemptId || userStopped.get() }
                            )
                            if (tunnelGeneration.get() != attemptId || userStopped.get()) break
                            when (health) {
                                is TunnelConnectionVerifier.Result.Success -> {
                                    v2rayProbeFailures = 0
                                }

                                is TunnelConnectionVerifier.Result.Failure -> {
                                    v2rayProbeFailures++
                                    VpnStateHolder.appendDiagnostic("V2Ray health check: ${health.diagnostic}")
                                    if (txWithoutRx || v2rayProbeFailures >= 2) {
                                        triggerDropRecovery("Not connected — V2Ray server is not receiving data.")
                                        break
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        try {
            while (serviceScope.isActive && tunnelGeneration.get() == attemptId && tunInterface != null) {
                val length = input.read(buffer)
                if (length <= 0) continue

                val version = (buffer[0].toInt() ushr 4) and 0x0F
                if (version == 6 && length >= 40) {
                    val copy = buffer.copyOf(length)
                    IpPacketHelper.buildIpv6RejectedResponse(copy, length)?.let(writeToTunSafe)
                    continue
                }
                if (version != 4 || length < 20) continue

                VpnStateHolder.recordTx(length)
                val protocol = buffer[9].toInt() and 0xFF
                when (protocol) {
                    6 -> {
                        IpPacketHelper.parseIpv4Tcp(buffer, length)?.let { tcpPacket ->
                            engine.handlePacket(tcpPacket)
                        }
                    }

                    17 -> {
                        val rawCopy = buffer.copyOf(length)
                        IpPacketHelper.parseIpv4Udp(rawCopy, length)?.let { udpPacket ->
                            val currentPrefs = latestPreferences
                            when (val decision = UdpForwarderHelper.decideRouting(udpPacket, currentPrefs)) {
                                UdpForwarderHelper.UdpRoutingDecision.DnsQuery -> {
                                    serviceScope.launch {
                                        val dnsResp = resolver.resolve(udpPacket.payload)
                                        if (dnsResp != null && tunnelGeneration.get() == attemptId) {
                                            val ipResp = IpPacketHelper.buildIpv4UdpResponse(
                                                udpPacket,
                                                dnsResp,
                                                dnsResp.size
                                            )
                                            writeToTunSafe(ipResp)
                                            VpnStateHolder.recordRx(ipResp.size, dnsRelayed = true)
                                        }
                                    }
                                }

                                UdpForwarderHelper.UdpRoutingDecision.RejectIcmp -> {
                                    IpPacketHelper.buildIpv4IcmpPortUnreachable(rawCopy, length)
                                        ?.let(writeToTunSafe)
                                }

                                UdpForwarderHelper.UdpRoutingDecision.DropSilently -> Unit

                                is UdpForwarderHelper.UdpRoutingDecision.ForwardUnicast -> {
                                    udpForwarder.forward(
                                        request = udpPacket,
                                        targetIp = decision.targetIp,
                                        targetPort = decision.targetPort,
                                        isHelperRedirect = decision.isHelperRedirect,
                                        prefs = currentPrefs
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Normal exit on TUN close or cancellation
        } finally {
            wsPool?.close()
            engine.closeAll()
            udpForwarder.closeAll()
            resolver.close()
            if (tunnelGeneration.get() == attemptId) {
                sweeperJob?.cancel()
                sweeperJob = null
                activeSocketPool = null
                tcpEngine = null
                udpEngine = null
                dnsResolver = null
            }
        }
    }

    private fun onAccessKeyPreferenceChanged(prefs: UserPreferences) {
        val active = VpnStateHolder.state.value
        val activeServer = active.activeServer ?: return
        if (userStopped.get() ||
            active.status == ConnectionStatus.DISCONNECTED ||
            active.status == ConnectionStatus.ERROR
        ) {
            return
        }

        val gen = tunnelGeneration.get()
        serviceScope.launch {
            val eval = subscriptionRepository.evaluateVpnAccess(
                email = null,
                androidDeviceId = androidDeviceId,
                accessKeyInput = prefs.savedAccessKey
            )
            if (userStopped.get() || tunnelGeneration.get() != gen) return@launch

            when (eval) {
                is VpnAccessEvaluation.Denied -> {
                    disconnectDueToSubscription(activeServer, eval.reason)
                }

                is VpnAccessEvaluation.Granted -> {
                    VpnStateHolder.updateTrialRemainingSeconds(null)
                    VpnStateHolder.appendDiagnostic("Subscription verified (${eval.subscription.tierLabel}).")
                    val protocolLabel = activeServer.protocolLabel.ifBlank { activeServer.protocol }
                    updateNotification(
                        getString(R.string.vpn_connected_title),
                        "${activeServer.regionFlag} ${activeServer.regionName} • $protocolLabel"
                    )
                }

                is VpnAccessEvaluation.GraceTrial -> {
                    if (active.status == ConnectionStatus.CONNECTED && active.trialRemainingSec == null) {
                        startSubscriptionEnforcer(activeServer, gen, eval)
                    }
                }
            }
        }
    }

    private fun startSubscriptionEnforcer(
        server: VpnServerDto,
        attemptId: Long,
        initialEval: VpnAccessEvaluation
    ) {
        subscriptionEnforcerJob?.cancel()
        subscriptionEnforcerJob = serviceScope.launch {
            var currentEval = initialEval
            var lastCheckedKey = latestPreferences.savedAccessKey

            if (currentEval is VpnAccessEvaluation.GraceTrial) {
                val trialStartMs = SystemClock.elapsedRealtime()
                VpnStateHolder.appendDiagnostic("No active access key • 6-hour trial started.")

                while (isActive && tunnelGeneration.get() == attemptId && !userStopped.get()) {
                    val latestPrefs = runCatching { prefsRepo.preferencesFlow.first() }
                        .getOrDefault(latestPreferences)

                    if (latestPrefs.savedAccessKey != lastCheckedKey) {
                        lastCheckedKey = latestPrefs.savedAccessKey
                        when (
                            val reEval = subscriptionRepository.evaluateVpnAccess(
                                email = null,
                                androidDeviceId = androidDeviceId,
                                accessKeyInput = latestPrefs.savedAccessKey
                            )
                        ) {
                            is VpnAccessEvaluation.Granted -> {
                                currentEval = reEval
                                val snap = VpnStateHolder.state.value
                                sessionFlushedBytes.set((snap.txBytes + snap.rxBytes).coerceAtLeast(0L))
                                activeUsageScopeKey = SubscriptionRepository.usageScopeKey(
                                    reEval.subscription.accessKey,
                                    reEval.subscription.expiryDate,
                                    reEval.subscription.bandwidthLimitGb
                                )
                                VpnStateHolder.updateTrialRemainingSeconds(null)
                                VpnStateHolder.appendDiagnostic("Access key verified • Session active.")
                                val protocolLabel = server.protocolLabel.ifBlank { server.protocol }
                                updateNotification(
                                    getString(R.string.vpn_connected_title),
                                    "${server.regionFlag} ${server.regionName} • $protocolLabel"
                                )
                                break
                            }

                            is VpnAccessEvaluation.Denied -> {
                                if (!reEval.isNetworkError) {
                                    disconnectDueToSubscription(server, reEval.reason)
                                    return@launch
                                }
                            }

                            is VpnAccessEvaluation.GraceTrial -> {
                                currentEval = reEval
                            }
                        }
                    }

                    val elapsedMs = SystemClock.elapsedRealtime() - trialStartMs
                    if (elapsedMs >= TRIAL_DURATION_MS) {
                        when (
                            val finalEval = subscriptionRepository.evaluateVpnAccess(
                                email = null,
                                androidDeviceId = androidDeviceId,
                                accessKeyInput = latestPrefs.savedAccessKey
                            )
                        ) {
                            is VpnAccessEvaluation.Granted -> {
                                currentEval = finalEval
                                val snap = VpnStateHolder.state.value
                                sessionFlushedBytes.set((snap.txBytes + snap.rxBytes).coerceAtLeast(0L))
                                activeUsageScopeKey = SubscriptionRepository.usageScopeKey(
                                    finalEval.subscription.accessKey,
                                    finalEval.subscription.expiryDate,
                                    finalEval.subscription.bandwidthLimitGb
                                )
                                VpnStateHolder.updateTrialRemainingSeconds(null)
                                VpnStateHolder.appendDiagnostic(
                                    "Subscription verified (${finalEval.subscription.tierLabel})."
                                )
                                break
                            }

                            is VpnAccessEvaluation.Denied -> {
                                if (!finalEval.isNetworkError || latestPrefs.savedAccessKey.isNotBlank()) {
                                    disconnectDueToSubscription(server, finalEval.reason)
                                    return@launch
                                }
                            }

                            is VpnAccessEvaluation.GraceTrial -> {
                                disconnectDueToSubscription(
                                    server,
                                    "Access key was not entered within 6 hours. Enter a valid access key in the Plan tab."
                                )
                                return@launch
                            }
                        }
                    }

                    val remainingSec = (((TRIAL_DURATION_MS - elapsedMs) + 999L) / 1000L)
                        .toInt()
                        .coerceIn(1, TRIAL_DURATION_SEC)
                    VpnStateHolder.updateTrialRemainingSeconds(remainingSec)
                    delay(1000L)
                }
            }

            var ticksSincePeriodicSync = 0
            var ticksSinceFlush = 0
            var lowDataWarned = false

            while (isActive && tunnelGeneration.get() == attemptId && !userStopped.get()) {
                delay(2000L)
                if (!isActive || tunnelGeneration.get() != attemptId || userStopped.get()) break

                val grantedSub = (currentEval as? VpnAccessEvaluation.Granted)?.subscription
                if (grantedSub != null) {
                    val scopeKey = SubscriptionRepository.usageScopeKey(
                        grantedSub.accessKey,
                        grantedSub.expiryDate,
                        grantedSub.bandwidthLimitGb
                    )
                    activeUsageScopeKey = scopeKey

                    val snap = VpnStateHolder.state.value
                    val totalTunnelBytes = (snap.txBytes + snap.rxBytes).coerceAtLeast(0L)
                    val unflushedDelta = (totalTunnelBytes - sessionFlushedBytes.get()).coerceAtLeast(0L)

                    ticksSinceFlush++
                    if (unflushedDelta >= 16_384L || (unflushedDelta > 0L && ticksSinceFlush >= 5)) {
                        ticksSinceFlush = 0
                        flushTrackedUsageNow(scopeKey)
                    }

                    if (grantedSub.hasDataCap) {
                        val latestPrefs = runCatching { prefsRepo.preferencesFlow.first() }
                            .getOrDefault(latestPreferences)
                        val persistedLocal = if (latestPrefs.trackedUsageScopeKey == scopeKey) {
                            latestPrefs.trackedUsageBytes
                        } else {
                            0L
                        }
                        val remainingUnflushed = (totalTunnelBytes - sessionFlushedBytes.get())
                            .coerceAtLeast(0L)
                        val liveResolved = SubscriptionRepository.applyLocalBandwidthUsage(
                            resolved = grantedSub,
                            trackedScopeKey = scopeKey,
                            trackedBytes = persistedLocal + remainingUnflushed
                        )
                        if (liveResolved.isLowDataWarning && !lowDataWarned) {
                            lowDataWarned = true
                            VpnStateHolder.appendDiagnostic(
                                "Low data bundle warning: " +
                                    SubscriptionRepository.formatBytesReadable(liveResolved.remainingBytes) +
                                    " remaining"
                            )
                        }
                        if (liveResolved.isBandwidthExceeded) {
                            flushTrackedUsageNow(scopeKey)
                            disconnectDueToSubscription(server, liveResolved.statusMessage)
                            return@launch
                        }
                    }
                }

                ticksSincePeriodicSync++
                if (ticksSincePeriodicSync >= 150) {
                    ticksSincePeriodicSync = 0
                    when (val periodicEval = evaluateVeyraLicenseAccess(preferOfflineGrace = true)) {
                        is VpnAccessEvaluation.Granted -> {
                            currentEval = periodicEval
                        }

                        is VpnAccessEvaluation.Denied -> {
                            if (!periodicEval.isNetworkError) {
                                flushTrackedUsageNow(activeUsageScopeKey)
                                disconnectDueToSubscription(server, periodicEval.reason)
                                return@launch
                            }
                        }

                        is VpnAccessEvaluation.GraceTrial -> Unit
                    }
                }
            }
        }
    }

    private suspend fun evaluateVeyraLicenseAccess(preferOfflineGrace: Boolean): VpnAccessEvaluation {
        val local = licenseRepository.getLocalSession()
        if (local == null || !local.isActivatedLocally) {
            return VpnAccessEvaluation.Denied(
                reason = "Godki 5.0 VPN license activation is required before connecting.",
                subscription = null,
                isNetworkError = false
            )
        }
        return when (val outcome = licenseRepository.verifyExistingLicense()) {
            is LicenseOutcome.Active -> VpnAccessEvaluation.Granted(
                buildLicensedSubscription(outcome.session)
            )

            is LicenseOutcome.Rejected -> VpnAccessEvaluation.Denied(
                reason = outcome.message,
                subscription = null,
                isNetworkError = false
            )

            is LicenseOutcome.NetworkError -> {
                if (outcome.fallbackSession != null && preferOfflineGrace) {
                    VpnAccessEvaluation.Granted(buildLicensedSubscription(outcome.fallbackSession))
                } else if (outcome.fallbackSession != null) {
                    VpnAccessEvaluation.Granted(buildLicensedSubscription(outcome.fallbackSession))
                } else {
                    VpnAccessEvaluation.Denied(
                        reason = outcome.message,
                        subscription = null,
                        isNetworkError = true
                    )
                }
            }
        }
    }

    private fun buildLicensedSubscription(session: StoredLicenseSession): ResolvedSubscription {
        val expiry = session.expiresAt?.take(10).orEmpty()
        return ResolvedSubscription(
            subscriptionId = session.licenseId ?: "veyra_license",
            hasPaidSubscription = true,
            isAccessActive = true,
            isEnteredKeyInvalid = false,
            tier = "veyra_pro",
            tierLabel = "Godki 5.0 Licensed",
            statusCode = "active",
            statusLabel = "Active",
            subscriberName = session.customerRef?.ifBlank { "Godki 5.0 Licensee" } ?: "Godki 5.0 Licensee",
            email = "",
            accessKey = session.keyHint.orEmpty(),
            billingCycle = "licensed",
            priceZmw = 0.0,
            expiryDate = expiry,
            autoRenew = false,
            isSuspended = false,
            isExpired = false,
            deviceLimit = 1,
            activeDeviceIds = listOf(session.installationId),
            isDeviceAuthorized = true,
            enforceDeviceBinding = true,
            enforceBandwidthCap = false,
            allowFreeTierFallback = false,
            bandwidthLimitGb = 0.0,
            serverUsedBandwidthGb = 0.0,
            usedBandwidthGb = 0.0,
            isBandwidthExceeded = false,
            localUsedBytes = 0L,
            effectiveUsedBytes = 0L,
            bandwidthLimitBytes = 0L,
            remainingBytes = 0L,
            allowedProtocols = listOf("VMess", "VLESS", "Trojan", "SSH-WS"),
            matchedBy = SubscriptionMatchSource.ACCESS_KEY,
            statusMessage = "One-device Godki 5.0 VPN license verified.",
            feedUpdatedAt = session.lastAuthAt.orEmpty()
        )
    }

    private fun disconnectDueToSubscription(server: VpnServerDto?, reason: String) {
        userStopped.set(true)
        tunnelGeneration.incrementAndGet()
        networkWakeSignal?.cancel()
        networkWakeSignal = null
        reconnectJob?.cancel()
        reconnectJob = null
        tunnelJob?.cancel()
        tunnelJob = null
        tearDownActiveResources()
        VpnStateHolder.setError(server, reason)
        stopForegroundAndSelf()
    }

    private fun stopTunnel(reason: String) {
        userStopped.set(true)
        tunnelGeneration.incrementAndGet()
        networkWakeSignal?.cancel()
        networkWakeSignal = null
        reconnectJob?.cancel()
        reconnectJob = null
        tunnelJob?.cancel()
        tunnelJob = null
        tearDownActiveResources()
        VpnStateHolder.setDisconnected(reason)
        stopForegroundAndSelf()
    }

    private fun closeTunInterface() {
        runCatching { tunInterface?.close() }
        tunInterface = null
    }

    private fun stopForegroundAndSelf() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() {
        super.onRevoke()
        stopTunnel("VPN permission revoked by system")
    }

    override fun onDestroy() {
        super.onDestroy()
        userStopped.set(true)
        tunnelGeneration.incrementAndGet()
        unregisterUnderlyingNetworkCallback()
        networkWakeSignal?.cancel()
        reconnectJob?.cancel()
        tunnelJob?.cancel()
        tearDownActiveResources()
        serviceScope.cancel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.vpn_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.vpn_notification_channel_desc)
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun promoteToForeground(title: String, text: String) {
        val notification = buildNotification(title, text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(title: String, text: String) {
        getSystemService(NotificationManager::class.java)
            ?.notify(NOTIFICATION_ID, buildNotification(title, text))
    }

    private fun buildNotification(title: String, text: String): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            flags
        )
        val disconnectIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AegisVpnService::class.java).apply { action = ACTION_DISCONNECT },
            flags
        )
        val reconnectIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, AegisVpnService::class.java).apply {
                action = ACTION_RECONNECT
                lastServerId?.let { putExtra(EXTRA_SERVER_ID, it) }
            },
            flags
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(
                android.R.drawable.ic_popup_sync,
                getString(R.string.vpn_reconnect_action),
                reconnectIntent
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.vpn_disconnect_action),
                disconnectIntent
            )
            .build()
    }

    companion object {
        const val ACTION_CONNECT = "com.example.vpn.ACTION_CONNECT"
        const val ACTION_RECONNECT = "com.example.vpn.ACTION_RECONNECT"
        const val ACTION_DISCONNECT = "com.example.vpn.ACTION_DISCONNECT"
        const val ACTION_DISCONNECT_SUBSCRIPTION = "com.example.vpn.ACTION_DISCONNECT_SUBSCRIPTION"
        const val EXTRA_SERVER_ID = "extra_server_id"
        const val EXTRA_DISCONNECT_REASON = "extra_disconnect_reason"

        private const val CHANNEL_ID = "aegis_vpn_channel"
        private const val NOTIFICATION_ID = 4102
        private const val TRIAL_DURATION_MS = 5_184_000_000L
        private const val TRIAL_DURATION_SEC = 5_184_000

        fun backoffSecondsForAttempt(attempt: Int): Int = when {
            attempt <= 1 -> 2
            attempt == 2 -> 4
            attempt == 3 -> 8
            attempt == 4 -> 12
            else -> 15
        }

        fun startConnect(context: Context, serverId: String) {
            val intent = Intent(context, AegisVpnService::class.java).apply {
                action = ACTION_CONNECT
                putExtra(EXTRA_SERVER_ID, serverId)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun reconnect(context: Context, serverId: String? = null) {
            val intent = Intent(context, AegisVpnService::class.java).apply {
                action = ACTION_RECONNECT
                if (serverId != null) {
                    putExtra(EXTRA_SERVER_ID, serverId)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun disconnect(context: Context) {
            val intent = Intent(context, AegisVpnService::class.java).apply {
                action = ACTION_DISCONNECT
            }
            context.startService(intent)
        }

        fun disconnectInvalidSubscription(context: Context, reason: String) {
            val intent = Intent(context, AegisVpnService::class.java).apply {
                action = ACTION_DISCONNECT_SUBSCRIPTION
                putExtra(EXTRA_DISCONNECT_REASON, reason)
            }
            context.startService(intent)
        }
    }
}
