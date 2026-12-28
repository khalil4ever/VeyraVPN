package com.example.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.api.VpnFeedApiService
import com.example.data.api.VpnFeedResponse
import com.example.data.api.VpnServerDto
import com.example.data.preferences.DnsProvider
import com.example.data.preferences.SavedFastIp
import com.example.data.preferences.ThemeMode
import com.example.data.preferences.UdpForwardMode
import com.example.data.preferences.UserPreferences
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.repository.FeedLoadResult
import com.example.data.repository.ProbeResult
import com.example.data.repository.VpnRepository
import com.example.smartconnect.EndpointHistoryRecord
import com.example.smartconnect.SmartConnectPolicy
import com.example.smartconnect.SmartConnectStatus
import com.example.smartconnect.SmartEndpointCandidate
import com.example.smartconnect.SmartEndpointDiscovery
import com.example.smartconnect.SmartEndpointTester
import com.example.smartconnect.SmartFailoverMode
import com.example.smartconnect.SmartNetworkMonitor
import com.example.smartconnect.SmartReconnectPolicy
import com.example.vpn.AegisVpnService
import com.example.vpn.ConnectionStatus
import com.example.vpn.MobileIpInfo
import com.example.vpn.NetworkIpMonitor
import com.example.vpn.PayloadHandshakeHelper
import com.example.vpn.VpnStateHolder
import com.example.vpn.VpnTunnelState
import com.khalil4ever.veyravpn.license.LicenseOutcome
import com.khalil4ever.veyravpn.license.LicenseRepository
import com.khalil4ever.veyravpn.license.StoredLicenseSession
import com.khalil4ever.veyravpn.network.PublicIpLookupResult
import com.khalil4ever.veyravpn.network.PublicIpRepository
import com.khalil4ever.veyravpn.update.GitHubUpdateCheckResult
import com.khalil4ever.veyravpn.update.GitHubUpdateRepository
import com.khalil4ever.veyravpn.update.ResolvedGitHubUpdate
import com.khalil4ever.veyravpn.update.UpdateGracePeriodStore
import com.khalil4ever.veyravpn.update.VerifiedApkDownloadResult
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call

enum class AppUpdateDownloadStatus {
    IDLE,
    DOWNLOADING,
    VERIFIED_READY,
    FAILED
}

data class AppUpdateUiState(
    val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    val currentVersionName: String = BuildConfig.VERSION_NAME,
    val isChecking: Boolean = false,
    val checkProgress: Float = 0f,
    val statusMessage: String? = null,
    val availableUpdate: ResolvedGitHubUpdate? = null,
    val errorMessage: String? = null,
    val downloadStatus: AppUpdateDownloadStatus = AppUpdateDownloadStatus.IDLE,
    val downloadStage: String = "",
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val downloadProgress: Float = 0f,
    val verifiedApkPath: String? = null,
    val verifiedSha256: String? = null,
    val verifiedSignerSha256: String? = null,
    val downloadError: String? = null,
    val installError: String? = null,
    val showUpdatePopup: Boolean = false,
    val dismissedForSession: Boolean = false,
    val firstDetectedEpochMs: Long? = null,
    val mandatoryDeadlineEpochMs: Long? = null,
    val remainingGraceMillis: Long = UpdateGracePeriodStore.GRACE_PERIOD_MILLIS,
    val isMandatoryEnforced: Boolean = false,
    val formattedGraceCountdown: String = "",
    val pendingAutoInstall: Boolean = false
)

data class LicenseUiState(
    val isCheckingInitial: Boolean = true,
    val isWorking: Boolean = false,
    val isActivated: Boolean = false,
    val verifiedOnline: Boolean = false,
    val session: StoredLicenseSession? = null,
    val installationId: String = "",
    val errorMessage: String? = null,
    val statusMessage: String? = null
)

data class FeedMetadata(
    val versionCode: Int,
    val versionName: String,
    val releaseChannel: String,
    val releaseNotes: String,
    val updatedAt: String,
    val totalServers: Int,
    val activeServers: Int
)

data class UiBannerNotice(
    val id: Long,
    val message: String
)

data class PublicIpUiState(
    val ipAddress: String? = null,
    val countryCode: String? = null,
    val viaVpnTunnel: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val lastUpdatedEpochMs: Long = 0L,
    /** True when [ipAddress] is the persisted last-known IP, not a fresh lookup. */
    val isStale: Boolean = false
)

data class VpnUiState(
    val license: LicenseUiState = LicenseUiState(),
    val isFeedLoading: Boolean = true,
    val isCheckingConfigUpdate: Boolean = false,
    val feedError: String? = null,
    val feedFromCache: Boolean = false,
    val configUpdateStatus: String? = null,
    val bannerNotice: UiBannerNotice? = null,
    val feedMetadata: FeedMetadata? = null,
    val servers: List<VpnServerDto> = emptyList(),
    val selectedServerId: String? = null,
    val searchQuery: String = "",
    val selectedCategory: String = "All",
    val latencyMap: Map<String, ProbeResult> = emptyMap(),
    val isBenchmarking: Boolean = false,
    val mobileIpInfo: MobileIpInfo = MobileIpInfo(),
    val publicIp: PublicIpUiState = PublicIpUiState(),
    val appUpdate: AppUpdateUiState = AppUpdateUiState(),
    val preferences: UserPreferences = UserPreferences(),
    val tunnelState: VpnTunnelState = VpnTunnelState(),
    val isDisconnecting: Boolean = false,
    val smartStatus: SmartConnectStatus = SmartConnectStatus.IDLE
) {
    val selectedServer: VpnServerDto?
        get() = servers.firstOrNull { it.id == selectedServerId } ?: servers.firstOrNull()

    val categories: List<String>
        get() {
            val dynamic = servers
                .mapNotNull { it.category.takeIf { cat -> cat.isNotBlank() } }
                .distinct()
            return listOf("All") + dynamic
        }

    val filteredServers: List<VpnServerDto>
        get() = servers.filter { server ->
            val categoryMatch = selectedCategory == "All" ||
                server.category.equals(selectedCategory, ignoreCase = true)
            val trimmed = searchQuery.trim()
            val queryMatch = trimmed.isEmpty() ||
                server.profileName.contains(trimmed, ignoreCase = true) ||
                server.regionName.contains(trimmed, ignoreCase = true) ||
                server.regionCode.contains(trimmed, ignoreCase = true) ||
                server.protocolLabel.contains(trimmed, ignoreCase = true)
            categoryMatch && queryMatch
        }
}

class VpnViewModel(application: Application) : AndroidViewModel(application) {

    private data class FeedUiSlice(
        val isLoading: Boolean = true,
        val isCheckingUpdate: Boolean = false,
        val error: String? = null,
        val fromCache: Boolean = false,
        val configUpdateStatus: String? = null,
        val bannerNotice: UiBannerNotice? = null,
        val metadata: FeedMetadata? = null,
        val servers: List<VpnServerDto> = emptyList(),
        val searchQuery: String = "",
        val selectedCategory: String = "All",
        val latencyMap: Map<String, ProbeResult> = emptyMap(),
        val isBenchmarking: Boolean = false
    )

    private data class CombinedCore(
        val feed: FeedUiSlice,
        val prefs: UserPreferences,
        val tunnel: VpnTunnelState,
        val selectedOverride: String?,
        val mobileIp: MobileIpInfo
    )

    private val preferencesRepository = UserPreferencesRepository(application)
    private val apiService = VpnFeedApiService.create()
    private val vpnRepository = VpnRepository(apiService, preferencesRepository)
    private val githubUpdateRepository = GitHubUpdateRepository()
    private val updateGraceStore = UpdateGracePeriodStore(application)
    private val licenseRepository = LicenseRepository(application)
    private val publicIpRepository = PublicIpRepository()

    private val feedSlice = MutableStateFlow(FeedUiSlice())
    private val appUpdateSlice = MutableStateFlow(AppUpdateUiState())
    private val licenseSlice = MutableStateFlow(
        LicenseUiState(installationId = licenseRepository.getInstallationId())
    )
    private val mobileIpState = MutableStateFlow(NetworkIpMonitor.resolveCurrentMobileIp(application))
    private val publicIpSlice = MutableStateFlow(PublicIpUiState())
    private val selectedServerOverride = MutableStateFlow<String?>(null)
    private val isDisconnectingState = MutableStateFlow(false)
    private val smartStatusSlice = MutableStateFlow(SmartConnectStatus.IDLE)

    // Smart Connect preference/history mirrors for failover ordering, kept
    // current by the preferences collector below.
    @Volatile private var smartDiscoveryEnabled: Boolean = true
    @Volatile private var smartRememberSuccessfulEnabled: Boolean = true
    @Volatile private var smartAutoReconnectEnabled: Boolean = true
    @Volatile private var endpointHistoryMirror: List<EndpointHistoryRecord> = emptyList()
    @Volatile private var lastSuccessfulServerIdMirror: String? = null

    // Network-regain reconnect: armed only by a user-started session that
    // the network interrupted; cleared by user disconnect/manual selection.
    private var smartReconnectArmed: Boolean = false
    private var smartUserDisconnected: Boolean = false
    private var smartReconnectJob: Job? = null

    private var lastConfigCheckEpochMs: Long = 0L
    private var lastAppUpdateCheckEpochMs: Long = 0L
    private var lastLicenseVerifyEpochMs: Long = 0L
    private var pendingConnectJob: Job? = null

    // --- Auto-failover session (user-initiated connect attempts only) ---
    private var failoverJob: Job? = null
    private var connectWatchdogJob: Job? = null
    private var failoverActive: Boolean = false
    private var failoverGeneration: Long = 0L
    private var failoverAttemptCount: Int = 0
    private var failoverOriginServer: VpnServerDto? = null
    private var failoverCurrentServerId: String? = null
    private val failoverTriedServerIds = mutableSetOf<String>()
    private val failoverTriedHosts = mutableSetOf<String>()
    private var lastHandledFailoverErrorEventId: Long = 0L
    private var failoverHandlingInProgress: Boolean = false

    // Persisted last-known IP, mirrored from preferences for offline display.
    @Volatile private var cachedPublicIp: PublicIpUiState? = null

    // Saved Fast IP server IDs in saved order, mirrored for failover ordering.
    @Volatile private var savedFastIpServerIds: List<String> = emptyList()

    private companion object {
        const val MAX_FAILOVER_ATTEMPTS = 10
        const val FAILOVER_DELAY_MS = 1_200L
        const val CONNECT_TIMEOUT_MS = 45_000L
    }
    private var publicIpJob: Job? = null
    private var apkDownloadJob: Job? = null
    private var graceTickerJob: Job? = null
    private var activeDownloadCall: Call? = null

    val uiState: StateFlow<VpnUiState> = combine(
        feedSlice,
        preferencesRepository.preferencesFlow,
        VpnStateHolder.state,
        selectedServerOverride,
        mobileIpState
    ) { feed, prefs, tunnel, selectedOverride, mobileIp ->
        CombinedCore(feed, prefs, tunnel, selectedOverride, mobileIp)
    }.combine(appUpdateSlice) { core, update ->
        core to update
    }.combine(licenseSlice) { (core, update), lic ->
        Triple(core, update, lic)
    }.combine(publicIpSlice) { (core, update, lic), pubIp ->
        Pair(Triple(core, update, lic), pubIp)
    }.combine(smartStatusSlice) { bundle, smartStatus ->
        bundle to smartStatus
    }.combine(isDisconnectingState) { (bundle, smartStatus), disconnecting ->
        val (coreBundle, pubIp) = bundle
        val (core, update, lic) = coreBundle
        val feed = core.feed
        val prefs = core.prefs
        val tunnel = core.tunnel

        // One-tap reconnect: default to the last server that actually
        // connected, ahead of a plain (never-connected) selection.
        val candidateSelectedId = core.selectedOverride
            ?: prefs.lastSuccessfulServerId
            ?: prefs.selectedServerId
        val resolvedSelectedId = candidateSelectedId
            ?.takeIf { id -> feed.servers.any { it.id == id } }
            ?: feed.servers.firstOrNull()?.id

        VpnUiState(
            license = lic,
            isFeedLoading = feed.isLoading,
            isCheckingConfigUpdate = feed.isCheckingUpdate,
            feedError = feed.error,
            feedFromCache = feed.fromCache,
            configUpdateStatus = feed.configUpdateStatus,
            bannerNotice = feed.bannerNotice,
            feedMetadata = feed.metadata,
            servers = feed.servers,
            selectedServerId = resolvedSelectedId,
            searchQuery = feed.searchQuery,
            selectedCategory = feed.selectedCategory,
            latencyMap = feed.latencyMap,
            isBenchmarking = feed.isBenchmarking,
            mobileIpInfo = core.mobileIp,
            publicIp = pubIp,
            appUpdate = update,
            preferences = prefs,
            tunnelState = tunnel,
            isDisconnecting = disconnecting && tunnel.status != ConnectionStatus.DISCONNECTED,
            smartStatus = if (prefs.smartIpDiscoveryEnabled) {
                smartStatus
            } else {
                SmartConnectStatus.DISABLED
            }
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = VpnUiState(
            license = licenseSlice.value,
            mobileIpInfo = mobileIpState.value,
            publicIp = publicIpSlice.value
        )
    )

    init {
        viewModelScope.launch {
            var lastStatus: ConnectionStatus? = null
            var lastServerId: String? = null
            VpnStateHolder.state.collect { tunnel ->
                if (tunnel.status == ConnectionStatus.DISCONNECTED || tunnel.status == ConnectionStatus.ERROR) {
                    isDisconnectingState.value = false
                }
                val becameConnected = tunnel.status == ConnectionStatus.CONNECTED &&
                    (lastStatus != ConnectionStatus.CONNECTED || lastServerId != tunnel.activeServer?.id)
                val becameDisconnected = (tunnel.status == ConnectionStatus.DISCONNECTED || tunnel.status == ConnectionStatus.ERROR) &&
                    lastStatus == ConnectionStatus.CONNECTED
                lastStatus = tunnel.status
                lastServerId = tunnel.activeServer?.id

                smartStatusSlice.value = when {
                    !smartDiscoveryEnabled -> SmartConnectStatus.DISABLED
                    tunnel.status == ConnectionStatus.CONNECTED -> SmartConnectStatus.CONNECTED
                    tunnel.status == ConnectionStatus.RECONNECTING -> SmartConnectStatus.RECONNECTING
                    tunnel.status == ConnectionStatus.CONNECTING &&
                        smartStatusSlice.value != SmartConnectStatus.TESTING_ENDPOINTS ->
                        SmartConnectStatus.CONNECTING
                    tunnel.status == ConnectionStatus.ERROR && !failoverActive ->
                        SmartConnectStatus.FAILED
                    tunnel.status == ConnectionStatus.DISCONNECTED &&
                        smartStatusSlice.value != SmartConnectStatus.WAITING_FOR_NETWORK ->
                        SmartConnectStatus.IDLE
                    else -> smartStatusSlice.value
                }

                if (becameConnected) {
                    // Remember this server (and exit IP if already known) so
                    // the next launch defaults to it for one-tap reconnect.
                    endFailoverSession()
                    smartReconnectArmed = true
                    smartUserDisconnected = false
                    // Connection verification: only a tunnel that actually
                    // reached CONNECTED counts as a successful endpoint.
                    if (SmartConnectPolicy.shouldRecordHistory(
                            smartDiscoveryEnabled, smartRememberSuccessfulEnabled
                        )
                    ) {
                        tunnel.activeServer?.let { server ->
                            viewModelScope.launch {
                                runCatching {
                                    preferencesRepository.recordEndpointOutcome(
                                        server = server,
                                        networkType = mobileIpState.value.networkType,
                                        success = true,
                                        latencyMs = feedSlice.value.latencyMap[server.id]?.latencyMs
                                    )
                                }
                            }
                        }
                    }
                    tunnel.activeServer?.id?.let { serverId ->
                        val knownExitIp = publicIpSlice.value
                            .takeIf { it.viaVpnTunnel && !it.isStale }
                            ?.ipAddress
                        viewModelScope.launch {
                            runCatching {
                                preferencesRepository.saveLastSuccessfulServer(serverId, knownExitIp)
                            }
                        }
                    }
                }
                if (tunnel.status == ConnectionStatus.ERROR && failoverActive &&
                    tunnel.activeServer?.id == failoverCurrentServerId &&
                    tunnel.errorEventId != 0L &&
                    tunnel.errorEventId != lastHandledFailoverErrorEventId
                ) {
                    lastHandledFailoverErrorEventId = tunnel.errorEventId
                    handleFailoverFailure(
                        failedServer = tunnel.activeServer,
                        reason = tunnel.errorMessage,
                        generation = failoverGeneration
                    )
                }
                if (becameConnected || becameDisconnected) {
                    refreshPublicIp(userInitiated = false)
                }
            }
        }

        viewModelScope.launch {
            NetworkIpMonitor.observeMobileIp(getApplication()).collect { info ->
                val prev = mobileIpState.value
                mobileIpState.value = info
                val snapshot = SmartNetworkMonitor.snapshot(info)
                val prevSnapshot = SmartNetworkMonitor.snapshot(prev)
                if (prevSnapshot.isConnected && !snapshot.isConnected) {
                    // Network lost mid-session: arm Smart reconnect. The VPN
                    // service still handles live tunnel refresh itself; this
                    // only covers a session that ends while offline.
                    val tunnelStatus = VpnStateHolder.state.value.status
                    if (tunnelStatus == ConnectionStatus.CONNECTED ||
                        tunnelStatus == ConnectionStatus.CONNECTING ||
                        tunnelStatus == ConnectionStatus.RECONNECTING ||
                        failoverActive
                    ) {
                        smartReconnectArmed = true
                        if (smartDiscoveryEnabled) {
                            smartStatusSlice.value = SmartConnectStatus.WAITING_FOR_NETWORK
                        }
                    }
                }
                if (!prevSnapshot.isConnected && snapshot.isConnected) {
                    scheduleSmartReconnectIfNeeded()
                }
                if (prev.networkType != info.networkType || prev.isConnected != info.isConnected) {
                    PayloadHandshakeHelper.clearHostCache()
                    if (info.isConnected) {
                        refreshPublicIp(userInitiated = false)
                    } else {
                        // Never clear the IP on network loss: keep showing
                        // the last known IP, marked stale.
                        publicIpJob?.cancel()
                        publicIpSlice.value = stalePublicIpState("No network connection")
                    }
                }
                if (!prev.isConnected && info.isConnected && licenseSlice.value.isActivated) {
                    if (feedSlice.value.servers.isEmpty() || feedSlice.value.error != null) {
                        checkForConfigUpdate(userInitiated = false)
                    }
                    verifyLicenseIfDue()
                    if (appUpdateSlice.value.availableUpdate == null || appUpdateSlice.value.errorMessage != null) {
                        checkForAppUpdateInternal(userInitiated = false)
                    }
                }
            }
        }

        // Clear any expired update timer if this installed build already satisfied it
        updateGraceStore.clearIfInstalled(BuildConfig.VERSION_CODE)

        // Seed the dashboard with the persisted last-known IP immediately,
        // so it shows even with no bundle / no network, then refresh if online.
        viewModelScope.launch {
            preferencesRepository.preferencesFlow.collect { prefs ->
                savedFastIpServerIds = prefs.savedFastIps.map { it.serverId }
                smartDiscoveryEnabled = prefs.smartIpDiscoveryEnabled
                smartRememberSuccessfulEnabled = prefs.smartRememberSuccessfulEnabled
                smartAutoReconnectEnabled = prefs.smartAutoReconnectEnabled
                endpointHistoryMirror = prefs.endpointHistory
                lastSuccessfulServerIdMirror = prefs.lastSuccessfulServerId
                if (!prefs.smartIpDiscoveryEnabled) {
                    smartStatusSlice.value = SmartConnectStatus.DISABLED
                } else if (smartStatusSlice.value == SmartConnectStatus.DISABLED) {
                    smartStatusSlice.value = SmartConnectStatus.IDLE
                }
                val ip = prefs.lastKnownPublicIp
                if (!ip.isNullOrBlank()) {
                    val cached = PublicIpUiState(
                        ipAddress = ip,
                        countryCode = prefs.lastKnownPublicIpCountry,
                        viaVpnTunnel = prefs.lastKnownPublicIpViaVpn,
                        isLoading = false,
                        errorMessage = null,
                        lastUpdatedEpochMs = prefs.lastKnownPublicIpEpochMs,
                        isStale = true
                    )
                    cachedPublicIp = cached
                    if (publicIpSlice.value.ipAddress.isNullOrBlank()) {
                        publicIpSlice.value = cached
                    }
                }
            }
        }

        // Initial public IP lookup on launch
        if (mobileIpState.value.isConnected) {
            refreshPublicIp(userInitiated = false)
        } else {
            publicIpSlice.value = stalePublicIpState("No network connection")
        }

        // Initial license check against Keystore + Backend
        viewModelScope.launch {
            initializeLicenseState()
        }

        // Load cached server feed immediately & start periodic sync
        viewModelScope.launch {
            val cached = runCatching { vpnRepository.getCachedFeed() }.getOrNull()
            if (cached != null) {
                applyFeed(
                    feed = cached,
                    fromCache = true,
                    isLoading = false,
                    statusMessage = "Loaded cached Config #${cached.versionCode}"
                )
                ensureSelectedServer(feedSlice.value.servers)
            }
            checkForConfigUpdate(userInitiated = false)
            while (true) {
                delay(60_000L)
                if (licenseSlice.value.isActivated) {
                    checkForConfigUpdate(userInitiated = false)
                }
            }
        }

        // Initial + periodic background GitHub Releases detection
        viewModelScope.launch {
            checkForAppUpdateInternal(userInitiated = false)
            while (true) {
                delay(30 * 60_000L)
                checkForAppUpdateInternal(userInitiated = false)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Licensing (Phase 5)
    // -------------------------------------------------------------------------

    private suspend fun initializeLicenseState() {
      try {
        val local = licenseRepository.getLocalSession()
        val installId = licenseRepository.getInstallationId()
        if (local == null || !local.isActivatedLocally) {
            licenseSlice.value = LicenseUiState(
                isCheckingInitial = false,
                isActivated = false,
                installationId = installId
            )
            return
        }

        // Optimistically show cached state while verifying online
        licenseSlice.value = LicenseUiState(
            isCheckingInitial = true,
            isActivated = true,
            verifiedOnline = false,
            session = local,
            installationId = installId,
            statusMessage = "Verifying device license…"
        )
        verifyLicenseInternal(userInitiated = false)
      } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
      } catch (_: Exception) {
        licenseSlice.update {
            it.copy(isCheckingInitial = false, isWorking = false,
                errorMessage = it.errorMessage ?: "Unable to check license. Please try again.")
        }
      }
    }

    fun activateLicense(rawKey: String) {
        if (licenseSlice.value.isWorking) return
        viewModelScope.launch {
          try {
            licenseSlice.update {
                it.copy(
                    isWorking = true,
                    errorMessage = null,
                    statusMessage = "Activating license on this device…"
                )
            }
            when (val outcome = licenseRepository.activateLicense(rawKey)) {
                is LicenseOutcome.Active -> {
                    lastLicenseVerifyEpochMs = System.currentTimeMillis()
                    licenseSlice.value = LicenseUiState(
                        isCheckingInitial = false,
                        isWorking = false,
                        isActivated = true,
                        verifiedOnline = true,
                        session = outcome.session,
                        installationId = outcome.session.installationId,
                        errorMessage = null,
                        statusMessage = "License activated and bound to this device."
                    )
                    if (feedSlice.value.servers.isEmpty()) {
                        checkForConfigUpdate(userInitiated = false)
                    }
                }

                is LicenseOutcome.Rejected -> {
                    licenseSlice.update {
                        it.copy(
                            isCheckingInitial = false,
                            isWorking = false,
                            isActivated = false,
                            errorMessage = outcome.message,
                            statusMessage = null
                        )
                    }
                }

                is LicenseOutcome.NetworkError -> {
                    licenseSlice.update {
                        it.copy(
                            isCheckingInitial = false,
                            isWorking = false,
                            errorMessage = outcome.message,
                            statusMessage = null
                        )
                    }
                }
            }
          } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
          } catch (e: Exception) {
            licenseSlice.update {
                it.copy(
                    isCheckingInitial = false,
                    isWorking = false,
                    errorMessage = "Activation failed: ${e.message ?: "Unexpected error"}. Please try again.",
                    statusMessage = null
                )
            }
          }
        }
    }

    fun verifyLicenseNow() {
        if (licenseSlice.value.isWorking) return
        viewModelScope.launch {
            verifyLicenseInternal(userInitiated = true)
        }
    }

    fun verifyLicenseIfDue() {
        if (!licenseSlice.value.isActivated || licenseSlice.value.isWorking) return
        val elapsed = System.currentTimeMillis() - lastLicenseVerifyEpochMs
        if (elapsed >= 300_000L) {
            viewModelScope.launch {
                verifyLicenseInternal(userInitiated = false)
            }
        }
    }

    private suspend fun verifyLicenseInternal(userInitiated: Boolean) {
      try {
        lastLicenseVerifyEpochMs = System.currentTimeMillis()
        licenseSlice.update { it.copy(isWorking = true, errorMessage = null) }
        when (val outcome = licenseRepository.verifyExistingLicense()) {
            is LicenseOutcome.Active -> {
                licenseSlice.value = LicenseUiState(
                    isCheckingInitial = false,
                    isWorking = false,
                    isActivated = true,
                    verifiedOnline = true,
                    session = outcome.session,
                    installationId = outcome.session.installationId,
                    statusMessage = "Verified online"
                )
                if (userInitiated) emitNotice("License verified on this device.")
            }

            is LicenseOutcome.Rejected -> {
                // Immediately terminate any active VPN tunnel when backend rejects license
                val status = VpnStateHolder.state.value.status
                if (status != ConnectionStatus.DISCONNECTED && status != ConnectionStatus.ERROR) {
                    AegisVpnService.disconnectInvalidSubscription(getApplication(), outcome.message)
                }
                licenseSlice.value = LicenseUiState(
                    isCheckingInitial = false,
                    isWorking = false,
                    isActivated = false,
                    verifiedOnline = false,
                    session = null,
                    installationId = licenseRepository.getInstallationId(),
                    errorMessage = outcome.message
                )
            }

            is LicenseOutcome.NetworkError -> {
                val fallback = outcome.fallbackSession
                if (fallback != null) {
                    licenseSlice.value = LicenseUiState(
                        isCheckingInitial = false,
                        isWorking = false,
                        isActivated = true,
                        verifiedOnline = false,
                        session = fallback,
                        installationId = fallback.installationId,
                        statusMessage = "Offline grace active"
                    )
                    if (userInitiated) emitNotice(outcome.message)
                } else {
                    licenseSlice.value = LicenseUiState(
                        isCheckingInitial = false,
                        isWorking = false,
                        isActivated = false,
                        verifiedOnline = false,
                        session = null,
                        installationId = licenseRepository.getInstallationId(),
                        errorMessage = outcome.message
                    )
                }
            }
        }
      } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
      } catch (e: Exception) {
        licenseSlice.update {
            it.copy(isCheckingInitial = false, isWorking = false,
                errorMessage = "Unable to verify license: ${e.message ?: "Unexpected error"}")
        }
      }
    }

    fun deactivateLocalLicense() {
        disconnectVpn()
        licenseRepository.deactivateLocalSession()
        licenseSlice.value = LicenseUiState(
            isCheckingInitial = false,
            isWorking = false,
            isActivated = false,
            verifiedOnline = false,
            session = null,
            installationId = licenseRepository.getInstallationId(),
            statusMessage = "Signed out of license on this device."
        )
    }

    // -------------------------------------------------------------------------
    // GitHub Releases Updater (Phase 4)
    // -------------------------------------------------------------------------

    fun checkForAppUpdateIfDue() {
        // Always re-evaluate 2-day mandatory enforcement on foreground resume (even offline)
        refreshGraceEnforcementNow()
        val elapsed = System.currentTimeMillis() - lastAppUpdateCheckEpochMs
        if (elapsed >= 300_000L && !appUpdateSlice.value.isChecking) {
            viewModelScope.launch {
                checkForAppUpdateInternal(userInitiated = false)
            }
        }
    }

    fun checkForAppUpdate(userInitiated: Boolean = true) {
        if (appUpdateSlice.value.isChecking) return
        viewModelScope.launch {
            checkForAppUpdateInternal(userInitiated)
        }
    }

    fun dismissUpdatePopup() {
        val current = appUpdateSlice.value
        if (current.isMandatoryEnforced) {
            // Mandatory after 2-day grace window: cannot be cancelled or bypassed
            return
        }
        appUpdateSlice.update {
            it.copy(
                showUpdatePopup = false,
                dismissedForSession = true
            )
        }
    }

    fun reopenUpdatePopup() {
        if (appUpdateSlice.value.availableUpdate != null) {
            appUpdateSlice.update {
                it.copy(showUpdatePopup = true, dismissedForSession = false)
            }
        }
    }

    fun consumeAutoInstallTrigger() {
        appUpdateSlice.update { it.copy(pendingAutoInstall = false) }
    }

    private fun refreshGraceEnforcementNow() {
        val current = appUpdateSlice.value
        val update = current.availableUpdate ?: return
        val enforcement = updateGraceStore.evaluateEnforcement(
            remoteVersionCode = update.versionCode,
            serverMandatory = update.isMandatory
        )
        appUpdateSlice.update { state ->
            state.copy(
                firstDetectedEpochMs = enforcement.firstDetectedEpochMs,
                mandatoryDeadlineEpochMs = enforcement.deadlineEpochMs,
                remainingGraceMillis = enforcement.remainingGraceMillis,
                isMandatoryEnforced = enforcement.isMandatoryNow,
                formattedGraceCountdown = enforcement.formattedCountdown,
                showUpdatePopup = if (enforcement.isMandatoryNow) true else state.showUpdatePopup
            )
        }
    }

    private fun startGraceCountdownTicker() {
        graceTickerJob?.cancel()
        graceTickerJob = viewModelScope.launch {
            while (isActive) {
                val current = appUpdateSlice.value
                val update = current.availableUpdate ?: break
                val firstDetected = current.firstDetectedEpochMs
                    ?: updateGraceStore.recordOrGetFirstDetectedEpochMs(update.versionCode)
                val enforcement = UpdateGracePeriodStore.computeEnforcement(
                    trackedVersionCode = update.versionCode,
                    firstDetectedEpochMs = firstDetected,
                    serverMandatory = update.isMandatory
                )
                appUpdateSlice.update { state ->
                    state.copy(
                        firstDetectedEpochMs = enforcement.firstDetectedEpochMs,
                        mandatoryDeadlineEpochMs = enforcement.deadlineEpochMs,
                        remainingGraceMillis = enforcement.remainingGraceMillis,
                        isMandatoryEnforced = enforcement.isMandatoryNow,
                        formattedGraceCountdown = enforcement.formattedCountdown,
                        showUpdatePopup = if (enforcement.isMandatoryNow) true else state.showUpdatePopup
                    )
                }
                if (enforcement.isMandatoryNow) {
                    // Once mandatory is reached, no further countdown ticks needed
                    break
                }
                delay(1_000L)
            }
        }
    }

    private suspend fun checkForAppUpdateInternal(userInitiated: Boolean) {
        lastAppUpdateCheckEpochMs = System.currentTimeMillis()
        appUpdateSlice.update {
            it.copy(
                isChecking = true,
                checkProgress = 0.15f,
                statusMessage = "Checking GitHub Releases…",
                errorMessage = null,
                installError = null
            )
        }

        val result = runCatching {
            githubUpdateRepository.checkForUpdate { progress, stage ->
                appUpdateSlice.update { it.copy(checkProgress = progress, statusMessage = stage) }
            }
        }.getOrNull()
        if (result == null) {
            appUpdateSlice.update { it.copy(isChecking = false, errorMessage = "Unable to check for updates.") }
            return
        }
        when (result) {
            is GitHubUpdateCheckResult.UpdateAvailable -> {
                val enforcement = updateGraceStore.evaluateEnforcement(
                    remoteVersionCode = result.update.versionCode,
                    serverMandatory = result.update.isMandatory
                )
                appUpdateSlice.update { current ->
                    val changed = current.availableUpdate?.versionCode != result.update.versionCode
                    val shouldPopup = enforcement.isMandatoryNow || userInitiated || changed || !current.dismissedForSession
                    current.copy(
                        isChecking = false,
                        checkProgress = 1f,
                        statusMessage = "Version ${result.update.versionName} (build #${result.update.versionCode}) available",
                        availableUpdate = result.update,
                        errorMessage = null,
                        downloadStatus = if (changed) AppUpdateDownloadStatus.IDLE else current.downloadStatus,
                        downloadedBytes = if (changed) 0L else current.downloadedBytes,
                        totalBytes = if (changed) result.update.apkSizeBytes else current.totalBytes,
                        downloadProgress = if (changed) 0f else current.downloadProgress,
                        verifiedApkPath = if (changed) null else current.verifiedApkPath,
                        verifiedSha256 = if (changed) null else current.verifiedSha256,
                        verifiedSignerSha256 = if (changed) null else current.verifiedSignerSha256,
                        downloadError = if (changed) null else current.downloadError,
                        firstDetectedEpochMs = enforcement.firstDetectedEpochMs,
                        mandatoryDeadlineEpochMs = enforcement.deadlineEpochMs,
                        remainingGraceMillis = enforcement.remainingGraceMillis,
                        isMandatoryEnforced = enforcement.isMandatoryNow,
                        formattedGraceCountdown = enforcement.formattedCountdown,
                        showUpdatePopup = shouldPopup,
                        dismissedForSession = if (changed || enforcement.isMandatoryNow) false else current.dismissedForSession
                    )
                }
                startGraceCountdownTicker()
            }

            is GitHubUpdateCheckResult.UpToDate -> {
                graceTickerJob?.cancel()
                updateGraceStore.clearIfInstalled(BuildConfig.VERSION_CODE)
                appUpdateSlice.update {
                    it.copy(
                        isChecking = false,
                        checkProgress = 1f,
                        statusMessage = "You are on the latest version (v${result.currentVersionName})",
                        availableUpdate = null,
                        errorMessage = null,
                        showUpdatePopup = false,
                        isMandatoryEnforced = false,
                        formattedGraceCountdown = ""
                    )
                }
                if (userInitiated) emitNotice("Godki 5.0 VPN v${result.currentVersionName} is up to date.")
            }

            is GitHubUpdateCheckResult.Error -> {
                appUpdateSlice.update {
                    it.copy(
                        isChecking = false,
                        checkProgress = 0f,
                        statusMessage = result.message,
                        errorMessage = result.message
                    )
                }
                if (userInitiated) emitNotice(result.message)
            }
        }
    }

    fun startAppUpdateDownload(autoLaunchInstallerOnReady: Boolean = false) {
        val update = appUpdateSlice.value.availableUpdate ?: return
        if (appUpdateSlice.value.downloadStatus == AppUpdateDownloadStatus.DOWNLOADING) return

        val netInfo = refreshMobileIp()
        if (!netInfo.isConnected) {
            appUpdateSlice.update {
                it.copy(
                    downloadStatus = AppUpdateDownloadStatus.FAILED,
                    downloadError = "No network connection. Connect to Wi-Fi or Mobile Data and retry."
                )
            }
            return
        }

        activeDownloadCall?.cancel()
        apkDownloadJob?.cancel()

        val updatesDir = File(getApplication<Application>().cacheDir, "updates").apply { mkdirs() }
        val targetName = "Godki50VPN-v${update.versionName}-b${update.versionCode}.apk"
        updatesDir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".part") || f.name != targetName) runCatching { f.delete() }
        }
        val destFile = File(updatesDir, targetName)

        appUpdateSlice.update {
            it.copy(
                downloadStatus = AppUpdateDownloadStatus.DOWNLOADING,
                downloadStage = "Connecting to GitHub…",
                downloadedBytes = 0L,
                totalBytes = update.apkSizeBytes,
                downloadProgress = 0f,
                verifiedApkPath = null,
                verifiedSha256 = null,
                verifiedSignerSha256 = null,
                downloadError = null,
                installError = null,
                pendingAutoInstall = false
            )
        }

        apkDownloadJob = viewModelScope.launch {
            val result = githubUpdateRepository.downloadAndVerifyApk(
                context = getApplication(),
                update = update,
                destinationFile = destFile,
                onCallCreated = { call -> activeDownloadCall = call },
                onProgress = { downloaded, total, stage ->
                    val pct = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                    appUpdateSlice.update { current ->
                        if (current.downloadStatus == AppUpdateDownloadStatus.DOWNLOADING) {
                            current.copy(
                                downloadedBytes = downloaded,
                                totalBytes = total,
                                downloadProgress = pct,
                                downloadStage = stage
                            )
                        } else current
                    }
                }
            )
            activeDownloadCall = null

            when (result) {
                is VerifiedApkDownloadResult.VerifiedSuccess -> {
                    appUpdateSlice.update {
                        it.copy(
                            downloadStatus = AppUpdateDownloadStatus.VERIFIED_READY,
                            downloadStage = "SHA-256 & signing certificate verified",
                            downloadedBytes = result.totalBytes,
                            totalBytes = result.totalBytes,
                            downloadProgress = 1f,
                            verifiedApkPath = result.file.absolutePath,
                            verifiedSha256 = result.sha256Hex,
                            verifiedSignerSha256 = result.signerSha256Hex,
                            downloadError = null,
                            pendingAutoInstall = autoLaunchInstallerOnReady
                        )
                    }
                }

                VerifiedApkDownloadResult.Cancelled -> {
                    appUpdateSlice.update {
                        it.copy(
                            downloadStatus = AppUpdateDownloadStatus.IDLE,
                            downloadStage = "",
                            downloadedBytes = 0L,
                            downloadProgress = 0f,
                            downloadError = null,
                            pendingAutoInstall = false
                        )
                    }
                }

                is VerifiedApkDownloadResult.Failure -> {
                    appUpdateSlice.update {
                        it.copy(
                            downloadStatus = AppUpdateDownloadStatus.FAILED,
                            downloadStage = "",
                            downloadError = result.message,
                            pendingAutoInstall = false
                        )
                    }
                }
            }
        }
    }

    fun cancelAppUpdateDownload() {
        activeDownloadCall?.cancel()
        activeDownloadCall = null
        apkDownloadJob?.cancel()
        apkDownloadJob = null
        appUpdateSlice.update {
            it.copy(
                downloadStatus = AppUpdateDownloadStatus.IDLE,
                downloadStage = "",
                downloadedBytes = 0L,
                downloadProgress = 0f,
                downloadError = null,
                pendingAutoInstall = false
            )
        }
    }

    fun installVerifiedUpdate(context: Context) {
        val path = appUpdateSlice.value.verifiedApkPath ?: return
        val file = File(path)
        if (!file.exists()) {
            appUpdateSlice.update {
                it.copy(
                    downloadStatus = AppUpdateDownloadStatus.FAILED,
                    downloadError = "Verified APK file was removed from cache. Download again."
                )
            }
            return
        }
        val res = GitHubUpdateRepository.launchApkInstaller(context, file)
        appUpdateSlice.update {
            it.copy(
                installError = res.exceptionOrNull()?.message,
                pendingAutoInstall = false
            )
        }
    }

    // -------------------------------------------------------------------------
    // Preserved VPN Feed, Servers & Tunnel Controls
    // -------------------------------------------------------------------------

    fun refreshMobileIp(): MobileIpInfo {
        val updated = NetworkIpMonitor.resolveCurrentMobileIp(getApplication())
        mobileIpState.value = updated
        return updated
    }

    fun refreshPublicIp(userInitiated: Boolean = true) {
        val netInfo = refreshMobileIp()
        if (!netInfo.isConnected) {
            publicIpJob?.cancel()
            publicIpSlice.value = stalePublicIpState("No network connection")
            if (userInitiated) emitNotice("Connect to Wi-Fi or Cellular to refresh IP.")
            return
        }

        val tunnel = VpnStateHolder.state.value
        val isVpnConnected = tunnel.status == ConnectionStatus.CONNECTED && tunnel.activeServer != null
        val targetServer = if (isVpnConnected) tunnel.activeServer else null

        publicIpJob?.cancel()
        publicIpJob = viewModelScope.launch {
            publicIpSlice.update { current ->
                // Keep the last known IP visible while refreshing (even if
                // the route changed); it is only replaced by a fresh lookup.
                val shown = current.ipAddress?.takeIf { it.isNotBlank() }
                    ?: cachedPublicIp?.ipAddress
                current.copy(
                    ipAddress = shown,
                    countryCode = current.countryCode ?: cachedPublicIp?.countryCode,
                    viaVpnTunnel = if (shown == null) isVpnConnected else current.viaVpnTunnel,
                    isLoading = true,
                    errorMessage = null,
                    isStale = shown != null
                )
            }

            when (val res = publicIpRepository.fetchPublicIp(isVpnConnected, targetServer)) {
                is PublicIpLookupResult.Success -> {
                    val nowMs = System.currentTimeMillis()
                    publicIpSlice.value = PublicIpUiState(
                        ipAddress = res.ipAddress,
                        countryCode = res.countryCode,
                        viaVpnTunnel = res.viaVpnTunnel,
                        isLoading = false,
                        errorMessage = null,
                        lastUpdatedEpochMs = nowMs,
                        isStale = false
                    )
                    // Persist for offline / next-launch display, and record
                    // the exit IP against the connected server.
                    runCatching {
                        preferencesRepository.saveLastKnownPublicIp(
                            ipAddress = res.ipAddress,
                            countryCode = res.countryCode,
                            viaVpn = res.viaVpnTunnel,
                            epochMs = nowMs
                        )
                    }
                    if (res.viaVpnTunnel) {
                        VpnStateHolder.state.value.activeServer?.id?.let { serverId ->
                            runCatching {
                                preferencesRepository.saveLastSuccessfulServer(serverId, res.ipAddress, nowMs)
                                // Keep a starred favorite's exit IP current.
                                preferencesRepository.updateFastIpExitIp(serverId, res.ipAddress)
                            }
                        }
                    }
                    if (userInitiated) {
                        val kind = if (res.viaVpnTunnel) "VPN exit IP" else "Public IP"
                        emitNotice("$kind updated: ${res.ipAddress}")
                    }
                }

                is PublicIpLookupResult.Failure -> {
                    // Lookup failed (e.g. no bundle): fall back to last known.
                    publicIpSlice.value = stalePublicIpState(res.message)
                    if (userInitiated) emitNotice(res.message)
                }
            }
        }
    }

    /** Last-known IP state for offline / failed lookups; never blanks the IP. */
    private fun stalePublicIpState(errorMessage: String?): PublicIpUiState {
        val current = publicIpSlice.value
        val cached = cachedPublicIp
        val ip = current.ipAddress?.takeIf { it.isNotBlank() } ?: cached?.ipAddress
        return PublicIpUiState(
            ipAddress = ip,
            countryCode = if (ip == current.ipAddress) current.countryCode else cached?.countryCode,
            viaVpnTunnel = if (ip == current.ipAddress) current.viaVpnTunnel else (cached?.viaVpnTunnel ?: false),
            isLoading = false,
            errorMessage = errorMessage,
            lastUpdatedEpochMs = if (ip == current.ipAddress && current.lastUpdatedEpochMs > 0L) {
                current.lastUpdatedEpochMs
            } else {
                cached?.lastUpdatedEpochMs ?: 0L
            },
            isStale = ip != null
        )
    }

    // -------------------------------------------------------------------------
    // Auto-failover: keep trying different servers until one connects
    // -------------------------------------------------------------------------

    private fun smartFailoverMode(): SmartFailoverMode =
        SmartConnectPolicy.failoverMode(smartDiscoveryEnabled, smartAutoReconnectEnabled)

    private fun beginFailoverSession(origin: VpnServerDto) {
        failoverGeneration++
        smartReconnectArmed = true
        smartUserDisconnected = false
        if (smartFailoverMode() == SmartFailoverMode.NONE) {
            // Smart Connect on, automatic reconnection off: try only the
            // chosen endpoint. The service's own same-server reconnect
            // setting still applies, exactly as before.
            failoverActive = false
            failoverHandlingInProgress = false
            failoverAttemptCount = 1
            failoverOriginServer = origin
            failoverCurrentServerId = origin.id
            return
        }
        failoverActive = true
        failoverHandlingInProgress = false
        failoverAttemptCount = 1
        failoverOriginServer = origin
        failoverCurrentServerId = origin.id
        failoverTriedServerIds.clear()
        failoverTriedHosts.clear()
        markServerTried(origin)
        startConnectWatchdog(origin, failoverGeneration)
    }

    private fun markServerTried(server: VpnServerDto) {
        failoverTriedServerIds.add(server.id)
        server.effectiveEndpointHost.trim().lowercase()
            .takeIf { it.isNotBlank() }
            ?.let { failoverTriedHosts.add(it) }
        server.serverHost.trim().lowercase()
            .takeIf { it.isNotBlank() }
            ?.let { failoverTriedHosts.add(it) }
    }

    /** Session finished (connected or gave up); does not touch the tunnel. */
    private fun endFailoverSession() {
        failoverActive = false
        failoverHandlingInProgress = false
        failoverJob?.cancel()
        failoverJob = null
        connectWatchdogJob?.cancel()
        connectWatchdogJob = null
    }

    /** User cancelled: stop failover so no further servers are tried. */
    private fun cancelFailover() {
        failoverGeneration++
        endFailoverSession()
    }

    private fun startConnectWatchdog(server: VpnServerDto, generation: Long) {
        connectWatchdogJob?.cancel()
        connectWatchdogJob = viewModelScope.launch {
            delay(CONNECT_TIMEOUT_MS)
            if (!failoverActive || generation != failoverGeneration) return@launch
            val tunnel = VpnStateHolder.state.value
            if (tunnel.status == ConnectionStatus.CONNECTING &&
                tunnel.activeServer?.id == server.id
            ) {
                VpnStateHolder.appendDiagnostic(
                    "Connection timed out • Trying next server…"
                )
                AegisVpnService.disconnect(getApplication())
                handleFailoverFailure(
                    failedServer = server,
                    reason = "Connection timed out",
                    generation = generation
                )
            }
        }
    }

    private fun isNonFailoverError(reason: String?): Boolean {
        val msg = reason?.lowercase().orEmpty()
        if (msg.isBlank()) return false
        return listOf(
            "no network", "license", "subscription", "access key",
            "mandatory", "update is required", "permission",
            "expired", "not activated", "activate your"
        ).any { msg.contains(it) }
    }

    private fun originalFailoverCandidates(): List<VpnServerDto> {
        val origin = failoverOriginServer
        return feedSlice.value.servers
            .withIndex()
            .filter { (_, server) ->
                server.enabled &&
                    server.id !in failoverTriedServerIds &&
                    server.effectiveEndpointHost.trim().lowercase() !in failoverTriedHosts &&
                    server.serverHost.trim().lowercase() !in failoverTriedHosts
            }
            .sortedWith(
                compareBy(
                    { (_, server) ->
                        // Saved Fast IPs first (in saved order), then the rest.
                        val favIndex = savedFastIpServerIds.indexOf(server.id)
                        if (favIndex >= 0) favIndex else Int.MAX_VALUE
                    },
                    { (_, server) ->
                        // Same region + protocol first, then same region,
                        // then same protocol, then everything else.
                        val sameRegion = origin != null &&
                            ((origin.regionCode.isNotBlank() &&
                                server.regionCode.equals(origin.regionCode, ignoreCase = true)) ||
                                (origin.regionName.isNotBlank() &&
                                    server.regionName.equals(origin.regionName, ignoreCase = true)))
                        val sameProtocol = origin != null &&
                            server.protocol.equals(origin.protocol, ignoreCase = true)
                        when {
                            sameRegion && sameProtocol -> 0
                            sameRegion -> 1
                            sameProtocol -> 2
                            else -> 3
                        }
                    },
                    { (index, _) -> index }
                )
            )
            .map { it.value }
    }

    /**
     * Smart-ranked failover candidates: verified history on this network
     * type, Saved Fast IPs, last successful server, similarity to the origin
     * and existing probe results. Only authorized feed endpoints, excluding
     * everything already tried in this session.
     */
    private fun smartFailoverCandidates(): List<SmartEndpointCandidate> =
        SmartEndpointDiscovery.candidates(
            servers = feedSlice.value.servers,
            history = if (smartRememberSuccessfulEnabled) endpointHistoryMirror else emptyList(),
            networkType = mobileIpState.value.networkType,
            savedFastIpServerIds = savedFastIpServerIds,
            lastSuccessfulServerId = lastSuccessfulServerIdMirror,
            origin = failoverOriginServer,
            probeResults = feedSlice.value.latencyMap,
            excludedServerIds = failoverTriedServerIds.toSet(),
            excludedHosts = failoverTriedHosts.toSet()
        )

    private fun handleFailoverFailure(
        failedServer: VpnServerDto?,
        reason: String?,
        generation: Long
    ) {
        if (!failoverActive || generation != failoverGeneration) return
        if (failoverHandlingInProgress) return
        if (VpnStateHolder.state.value.status == ConnectionStatus.CONNECTED) return
        if (isNonFailoverError(reason)) {
            endFailoverSession()
            return
        }
        if (!refreshMobileIp().isConnected) {
            // Offline is a network condition, not an endpoint failure: do
            // not record it against the endpoint. Arm Smart reconnect so
            // the session resumes when the network returns.
            smartReconnectArmed = true
            if (smartDiscoveryEnabled) {
                smartStatusSlice.value = SmartConnectStatus.WAITING_FOR_NETWORK
            }
            endFailoverSession()
            return
        }

        // Verified endpoint failure (handshake/timeout/tunnel error).
        if (failedServer != null &&
            SmartConnectPolicy.shouldRecordHistory(
                smartDiscoveryEnabled, smartRememberSuccessfulEnabled
            )
        ) {
            val networkType = mobileIpState.value.networkType
            viewModelScope.launch {
                runCatching {
                    preferencesRepository.recordEndpointOutcome(
                        server = failedServer,
                        networkType = networkType,
                        success = false
                    )
                }
            }
        }

        val mode = smartFailoverMode()
        val maxAttempts = minOf(feedSlice.value.servers.size, MAX_FAILOVER_ATTEMPTS)
        val smartCandidates = if (mode == SmartFailoverMode.SMART) {
            smartFailoverCandidates()
        } else {
            emptyList()
        }
        val originalCandidates = if (mode == SmartFailoverMode.ORIGINAL) {
            originalFailoverCandidates()
        } else {
            emptyList()
        }
        val hasNext = failoverAttemptCount < maxAttempts &&
            (smartCandidates.isNotEmpty() || originalCandidates.isNotEmpty())
        if (!hasNext) {
            val tried = failoverAttemptCount
            endFailoverSession()
            if (smartDiscoveryEnabled) {
                smartStatusSlice.value = SmartConnectStatus.FAILED
            }
            val label = failedServer?.let { it.regionName.ifBlank { it.profileName } }
            emitNotice(
                "Couldn't connect after trying $tried server" +
                    (if (tried == 1) "" else "s") +
                    (if (!label.isNullOrBlank()) " (last: $label)" else "") +
                    ". Tap Connect to retry."
            )
            VpnStateHolder.appendDiagnostic("Auto-failover stopped • $tried server(s) tried")
            return
        }

        failoverHandlingInProgress = true
        failoverJob?.cancel()
        failoverJob = viewModelScope.launch {
            delay(FAILOVER_DELAY_MS)
            if (!failoverActive || generation != failoverGeneration) return@launch

            val next: VpnServerDto = if (mode == SmartFailoverMode.SMART) {
                // Test ranked endpoints with the existing protocol
                // handshake probe (sequential, capped). A probe pass picks
                // that endpoint; if probing is inconclusive on this
                // network, still try the best-ranked endpoint rather than
                // giving up — the tunnel attempt is the final verifier.
                smartStatusSlice.value = SmartConnectStatus.TESTING_ENDPOINTS
                val tester = SmartEndpointTester { server ->
                    vpnRepository.probeServer(server)
                }
                val (winner, results) = runCatching {
                    tester.firstReachable(smartCandidates)
                }.getOrDefault(null to emptyList())
                if (!failoverActive || generation != failoverGeneration) return@launch
                if (results.isNotEmpty()) {
                    feedSlice.update { current ->
                        current.copy(
                            latencyMap = current.latencyMap + results.associate { result ->
                                result.serverId to ProbeResult(
                                    serverId = result.serverId,
                                    latencyMs = result.latencyMs,
                                    reachable = result.reachable,
                                    detail = result.detail
                                )
                            }
                        )
                    }
                }
                (winner ?: smartCandidates.first()).server
            } else {
                originalCandidates.first()
            }

            if (!failoverActive || generation != failoverGeneration) return@launch
            failoverAttemptCount++
            markServerTried(next)
            val name = next.regionName.ifBlank { next.profileName }.ifBlank { "next server" }
            val protocol = next.protocolLabel.ifBlank { next.protocol }
            emitNotice("Trying next server… $name $protocol (${failoverAttemptCount}/$maxAttempts)")
            VpnStateHolder.appendDiagnostic(
                "Trying next server… $name $protocol (${failoverAttemptCount}/$maxAttempts)"
            )
            if (smartDiscoveryEnabled) {
                smartStatusSlice.value = SmartConnectStatus.RECONNECTING
            }
            failoverHandlingInProgress = false
            failoverCurrentServerId = next.id
            startConnectAttempt(next.id, isFailoverAttempt = true)
        }
    }

    /**
     * Resume a user-started session that the network interrupted, once the
     * network returns. Debounced, single-flight, and only when the tunnel
     * is idle — the VPN service's own network-change refresh and same-server
     * reconnect always take precedence while it is still working.
     */
    private fun scheduleSmartReconnectIfNeeded() {
        if (smartReconnectJob?.isActive == true) return
        val tunnelStatus = VpnStateHolder.state.value.status
        val tunnelIdle = tunnelStatus == ConnectionStatus.DISCONNECTED ||
            tunnelStatus == ConnectionStatus.ERROR
        if (!SmartConnectPolicy.shouldAutoReconnectOnNetworkRegain(
                smartDiscoveryEnabled = smartDiscoveryEnabled,
                smartAutoReconnectEnabled = smartAutoReconnectEnabled,
                armedByInterruptedSession = smartReconnectArmed,
                userDisconnected = smartUserDisconnected,
                tunnelIdle = tunnelIdle,
                licenseActivated = licenseSlice.value.isActivated
            )
        ) {
            return
        }
        smartReconnectJob = viewModelScope.launch {
            delay(SmartReconnectPolicy.NETWORK_REGAIN_DEBOUNCE_MS)
            val statusNow = VpnStateHolder.state.value.status
            val stillIdle = statusNow == ConnectionStatus.DISCONNECTED ||
                statusNow == ConnectionStatus.ERROR
            if (!mobileIpState.value.isConnected || !stillIdle ||
                !smartReconnectArmed || smartUserDisconnected
            ) {
                return@launch
            }
            val origin = VpnStateHolder.state.value.activeServer
                ?: feedSlice.value.servers.firstOrNull { it.id == lastSuccessfulServerIdMirror }
            val best = SmartEndpointDiscovery.bestCandidate(
                servers = feedSlice.value.servers,
                history = if (smartRememberSuccessfulEnabled) endpointHistoryMirror else emptyList(),
                networkType = mobileIpState.value.networkType,
                savedFastIpServerIds = savedFastIpServerIds,
                lastSuccessfulServerId = lastSuccessfulServerIdMirror,
                origin = origin,
                probeResults = feedSlice.value.latencyMap
            )?.server ?: origin ?: uiState.value.selectedServer ?: return@launch

            smartReconnectArmed = false
            smartStatusSlice.value = SmartConnectStatus.RECONNECTING
            emitNotice("Network back • Smart Connect reconnecting…")
            VpnStateHolder.appendDiagnostic("Network back • Smart Connect reconnecting…")
            startConnectAttempt(best.id, isFailoverAttempt = false)
        }
    }


    // -------------------------------------------------------------------------
    // Saved Fast IPs: star a fast connection, tap to reconnect it exactly
    // -------------------------------------------------------------------------

    /** Server that can be starred now: connected server, else last successful. */
    private fun savableServer(): VpnServerDto? {
        val tunnel = VpnStateHolder.state.value
        if (tunnel.status == ConnectionStatus.CONNECTED) {
            tunnel.activeServer?.let { return it }
        }
        val lastId = uiState.value.preferences.lastSuccessfulServerId ?: return null
        return feedSlice.value.servers.firstOrNull { it.id == lastId }
    }

    fun isCurrentConnectionSaved(): Boolean {
        val server = savableServer() ?: return false
        return uiState.value.preferences.savedFastIps.any { it.serverId == server.id }
    }

    /** Star / unstar the current (or last successful) connection. */
    fun toggleSaveCurrentConnection() {
        val prefs = uiState.value.preferences
        val server = savableServer()
        if (server == null) {
            emitNotice("Connect first, then star it to save this fast IP.")
            return
        }
        if (prefs.savedFastIps.any { it.serverId == server.id }) {
            removeSavedFastIp(server.id)
            return
        }
        val exitIp = publicIpSlice.value
            .takeIf { it.viaVpnTunnel }
            ?.ipAddress?.takeIf { it.isNotBlank() }
            ?: prefs.lastSuccessfulExitIp?.takeIf { prefs.lastSuccessfulServerId == server.id }
            ?: prefs.lastKnownPublicIp?.takeIf { prefs.lastKnownPublicIpViaVpn }
            ?: ""
        val region = server.regionName.ifBlank { server.profileName }.ifBlank { "VPN" }
        val protocol = server.protocolLabel.ifBlank { server.protocol }
        val label = if (protocol.isBlank()) region else "$region • $protocol"
        viewModelScope.launch {
          runCatching {
            preferencesRepository.saveFastIp(
                SavedFastIp(
                    serverId = server.id,
                    exitIp = exitIp,
                    label = label,
                    savedEpochMs = System.currentTimeMillis()
                )
            )
            emitNotice(
                if (exitIp.isBlank()) "Saved $label to Fast IPs ⭐"
                else "Saved $exitIp ($label) to Fast IPs ⭐"
            )
          }
        }
    }

    fun removeSavedFastIp(serverId: String) {
        viewModelScope.launch {
            runCatching { preferencesRepository.removeFastIp(serverId) }
            emitNotice("Removed from Saved Fast IPs")
        }
    }

    fun checkForConfigUpdateIfDue() {
        if (!licenseSlice.value.isActivated) return
        val elapsed = System.currentTimeMillis() - lastConfigCheckEpochMs
        if (elapsed >= 15_000L && !feedSlice.value.isCheckingUpdate) {
            checkForConfigUpdate(userInitiated = false)
        }
    }

    fun refreshFeed() {
        checkForConfigUpdate(userInitiated = true)
    }

    private fun checkForConfigUpdate(userInitiated: Boolean) {
        if (feedSlice.value.isCheckingUpdate) return
        viewModelScope.launch {
          try {
            lastConfigCheckEpochMs = System.currentTimeMillis()
            val hasExisting = feedSlice.value.servers.isNotEmpty()
            feedSlice.update {
                it.copy(
                    isLoading = !hasExisting,
                    isCheckingUpdate = true,
                    error = if (hasExisting) null else it.error,
                    configUpdateStatus = "Syncing server configurations…"
                )
            }

            when (val result = vpnRepository.fetchVpnFeed()) {
                is FeedLoadResult.Updated -> {
                    val statusMsg = if (result.previousVersion != null) {
                        "Updated to Config #${result.newVersion}"
                    } else {
                        "Config #${result.newVersion} active"
                    }
                    applyFeed(result.feed, fromCache = false, isLoading = false, statusMessage = statusMsg)
                    ensureSelectedServer(feedSlice.value.servers)
                    if (userInitiated) emitNotice("Synced ${feedSlice.value.servers.size} servers (Config #${result.newVersion}).")
                    benchmarkServers(feedSlice.value.servers)
                }

                is FeedLoadResult.UpToDate -> {
                    if (feedSlice.value.servers.isEmpty()) {
                        applyFeed(result.feed, fromCache = false, isLoading = false, statusMessage = "Config #${result.currentVersion} up to date")
                        ensureSelectedServer(feedSlice.value.servers)
                        benchmarkServers(feedSlice.value.servers)
                    } else {
                        feedSlice.update {
                            it.copy(
                                isLoading = false,
                                isCheckingUpdate = false,
                                error = null,
                                fromCache = false,
                                configUpdateStatus = "Config #${result.currentVersion} up to date"
                            )
                        }
                        if (feedSlice.value.latencyMap.isEmpty()) {
                            benchmarkServers(feedSlice.value.servers)
                        }
                    }
                    if (userInitiated) emitNotice("Server list is already up to date (Config #${result.currentVersion}).")
                }

                is FeedLoadResult.CachedFallback -> {
                    if (feedSlice.value.servers.isEmpty()) {
                        applyFeed(result.feed, fromCache = true, isLoading = false, statusMessage = result.reason)
                        ensureSelectedServer(feedSlice.value.servers)
                    } else {
                        feedSlice.update {
                            it.copy(
                                isLoading = false,
                                isCheckingUpdate = false,
                                fromCache = true,
                                configUpdateStatus = result.reason
                            )
                        }
                    }
                    if (userInitiated) emitNotice(result.reason)
                }

                is FeedLoadResult.Error -> {
                    feedSlice.update {
                        it.copy(
                            isLoading = false,
                            isCheckingUpdate = false,
                            error = result.message,
                            configUpdateStatus = result.message
                        )
                    }
                }
            }
          } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
          } catch (e: Exception) {
            // Feed sync runs right after activation; never crash the dashboard.
            feedSlice.update {
                it.copy(
                    isLoading = false,
                    isCheckingUpdate = false,
                    error = "Unable to sync server list. Please check your connection.",
                    configUpdateStatus = "Unable to sync server list."
                )
            }
          }
        }
    }

    private fun applyFeed(
        feed: VpnFeedResponse,
        fromCache: Boolean,
        isLoading: Boolean,
        statusMessage: String?
    ) {
        val candidates = feed.activeConfigs.ifEmpty { feed.servers }
        val activeList = candidates.filter { it.enabled }
        val resolvedServers = activeList.ifEmpty { feed.servers }

        feedSlice.update { current ->
            current.copy(
                isLoading = isLoading,
                isCheckingUpdate = false,
                error = null,
                fromCache = fromCache,
                configUpdateStatus = statusMessage,
                metadata = FeedMetadata(
                    versionCode = feed.versionCode,
                    versionName = feed.versionName,
                    releaseChannel = feed.releaseChannel,
                    releaseNotes = feed.effectiveNotice,
                    updatedAt = feed.updatedAt,
                    totalServers = feed.totalServers,
                    activeServers = feed.activeServers
                ),
                servers = resolvedServers
            )
        }
    }

    private suspend fun ensureSelectedServer(resolvedList: List<VpnServerDto>) {
        val prefs = preferencesRepository.preferencesFlow.first()
        // Default to the last successfully connected server so one tap on
        // Connect reconnects the same server / IP as last time.
        val storedId = selectedServerOverride.value
            ?: prefs.lastSuccessfulServerId
            ?: prefs.selectedServerId
        if (storedId != null && resolvedList.any { it.id == storedId } &&
            selectedServerOverride.value == null &&
            prefs.lastSuccessfulServerId == storedId
        ) {
            selectedServerOverride.value = storedId
            if (prefs.selectedServerId != storedId) {
                preferencesRepository.setSelectedServerId(storedId)
            }
        }
        if (storedId == null || resolvedList.none { it.id == storedId }) {
            val preferred = resolvedList.firstOrNull {
                it.protocol.contains("vless", ignoreCase = true)
            } ?: resolvedList.firstOrNull()
            if (preferred != null) {
                selectedServerOverride.value = preferred.id
                preferencesRepository.setSelectedServerId(preferred.id)
            }
        }
    }

    fun benchmarkServers(serversOverride: List<VpnServerDto>? = null) {
        val list = serversOverride ?: feedSlice.value.servers
        if (list.isEmpty()) return
        viewModelScope.launch {
            feedSlice.update { it.copy(isBenchmarking = true) }
            val results = runCatching { vpnRepository.benchmarkAllServers(list) }
                .getOrDefault(emptyMap())
            feedSlice.update { it.copy(latencyMap = results, isBenchmarking = false) }
        }
    }

    fun pingSingleServer(server: VpnServerDto) {
        viewModelScope.launch {
            val probe = runCatching { vpnRepository.probeServer(server) }.getOrNull()
                ?: return@launch
            feedSlice.update { current ->
                current.copy(latencyMap = current.latencyMap + (server.id to probe))
            }
        }
    }

    fun selectServer(server: VpnServerDto) {
        // Manual selection takes over from any auto-failover in progress.
        cancelFailover()
        smartReconnectArmed = false
        smartReconnectJob?.cancel()
        selectedServerOverride.value = server.id
        VpnStateHolder.onServerSelected(server)
        viewModelScope.launch {
            runCatching { preferencesRepository.setSelectedServerId(server.id) }
        }
    }

    fun startVpnConnection(serverId: String? = null) {
        startConnectAttempt(serverId, isFailoverAttempt = false)
    }

    private fun startConnectAttempt(serverId: String?, isFailoverAttempt: Boolean) {
        if (appUpdateSlice.value.isMandatoryEnforced && appUpdateSlice.value.availableUpdate != null) {
            cancelFailover()
            reopenUpdatePopup()
            VpnStateHolder.setError(null, "A mandatory Godki 5.0 VPN update is required before connecting.")
            return
        }
        if (!licenseSlice.value.isActivated) {
            cancelFailover()
            VpnStateHolder.setError(null, "Activate your Godki 5.0 VPN license key before connecting.")
            return
        }
        val servers = feedSlice.value.servers
        val target = serverId?.let { id -> servers.firstOrNull { it.id == id } }
            ?: selectedServerOverride.value?.let { id -> servers.firstOrNull { it.id == id } }
            ?: uiState.value.selectedServer

        val netInfo = refreshMobileIp()
        if (!netInfo.isConnected) {
            cancelFailover()
            pendingConnectJob?.cancel()
            VpnStateHolder.setError(target, "No network connection. Connect to Wi-Fi or Mobile Data and try again.")
            return
        }

        if (target == null) {
            cancelFailover()
            val msg = if (feedSlice.value.isLoading) {
                "Syncing server configurations… Please wait a moment and tap Connect again."
            } else {
                "No VPN server available. Refreshing server list…"
            }
            VpnStateHolder.setError(null, msg)
            if (!feedSlice.value.isLoading) refreshFeed()
            return
        }

        isDisconnectingState.value = false
        selectedServerOverride.value = target.id
        if (!isFailoverAttempt) {
            // Fresh user-initiated attempt: arm auto-failover from here.
            beginFailoverSession(target)
        } else {
            startConnectWatchdog(target, failoverGeneration)
        }
        val currentPrefs = uiState.value.preferences
        VpnStateHolder.setConnecting(
            server = target,
            dnsIp = currentPrefs.dnsProvider.primaryIp,
            strictAllTraffic = currentPrefs.strictAllTrafficRoute
        )
        VpnStateHolder.appendDiagnostic("Initiating Godki 5.0 tunnel on ${netInfo.networkType}…")

        pendingConnectJob?.cancel()
        pendingConnectJob = viewModelScope.launch {
            preferencesRepository.setSelectedServerId(target.id)
            PayloadHandshakeHelper.clearHostCache()
            if (!isActive) return@launch
            AegisVpnService.startConnect(getApplication(), target.id)
        }
    }

    fun reconnectVpn(serverId: String? = null) {
        if (!licenseSlice.value.isActivated) {
            cancelFailover()
            return
        }
        val servers = feedSlice.value.servers
        val target = serverId?.let { id -> servers.firstOrNull { it.id == id } }
            ?: VpnStateHolder.state.value.activeServer
            ?: selectedServerOverride.value?.let { id -> servers.firstOrNull { it.id == id } }
            ?: uiState.value.selectedServer

        val netInfo = refreshMobileIp()
        if (!netInfo.isConnected) {
            cancelFailover()
            pendingConnectJob?.cancel()
            VpnStateHolder.setError(target, "No network connection. Connect to Wi-Fi or Mobile Data and try again.")
            return
        }

        isDisconnectingState.value = false
        if (target != null) {
            beginFailoverSession(target)
            selectedServerOverride.value = target.id
            val currentPrefs = uiState.value.preferences
            VpnStateHolder.setConnecting(
                server = target,
                dnsIp = currentPrefs.dnsProvider.primaryIp,
                strictAllTraffic = currentPrefs.strictAllTrafficRoute
            )
            VpnStateHolder.appendDiagnostic("Reconnecting tunnel on ${netInfo.networkType}…")
        }

        pendingConnectJob?.cancel()
        pendingConnectJob = viewModelScope.launch {
            if (target != null) preferencesRepository.setSelectedServerId(target.id)
            PayloadHandshakeHelper.clearHostCache()
            if (!isActive) return@launch
            AegisVpnService.reconnect(getApplication(), target?.id)
        }
    }

    fun disconnectVpn() {
        // User disconnect/cancel stops auto-failover immediately and must
        // never be undone by Smart network-regain reconnection.
        cancelFailover()
        smartReconnectArmed = false
        smartUserDisconnected = true
        smartReconnectJob?.cancel()
        smartStatusSlice.value = if (smartDiscoveryEnabled) {
            SmartConnectStatus.IDLE
        } else {
            SmartConnectStatus.DISABLED
        }
        pendingConnectJob?.cancel()
        pendingConnectJob = null
        val status = VpnStateHolder.state.value.status
        if (status == ConnectionStatus.CONNECTED) {
            isDisconnectingState.value = true
        }
        AegisVpnService.disconnect(getApplication())
        if (status == ConnectionStatus.CONNECTING || status == ConnectionStatus.RECONNECTING) {
            isDisconnectingState.value = false
            VpnStateHolder.setDisconnected("Connection cancelled")
        }
    }

    fun reportNoNetworkError(server: VpnServerDto? = uiState.value.selectedServer) {
        VpnStateHolder.setError(
            server,
            "No network connection. Connect to Wi-Fi or Mobile Data and try again."
        )
    }

    fun emitNotice(message: String) {
        feedSlice.update { it.copy(bannerNotice = UiBannerNotice(System.nanoTime(), message)) }
    }

    fun clearBannerNotice() {
        feedSlice.update { it.copy(bannerNotice = null) }
    }

    fun updateSearchQuery(query: String) {
        feedSlice.update { it.copy(searchQuery = query) }
    }

    fun selectCategory(category: String) {
        feedSlice.update { it.copy(selectedCategory = category) }
    }

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { preferencesRepository.setThemeMode(mode) }
    fun setDnsProvider(provider: DnsProvider) = viewModelScope.launch { preferencesRepository.setDnsProvider(provider) }
    fun setStrictAllTrafficRoute(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setStrictAllTrafficRoute(enabled) }
    fun setVerifyHandshakeOnConnect(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setVerifyHandshakeOnConnect(enabled) }
    fun setAutoReconnectEnabled(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setAutoReconnectEnabled(enabled) }
    fun setReconnectOnNetworkChange(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setReconnectOnNetworkChange(enabled) }
    fun setKeepAliveEnabled(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setKeepAliveEnabled(enabled) }
    fun setReconnectMaxAttempts(maxAttempts: Int) = viewModelScope.launch { preferencesRepository.setReconnectMaxAttempts(maxAttempts) }
    fun setUdpForwardMode(mode: UdpForwardMode) = viewModelScope.launch { preferencesRepository.setUdpForwardMode(mode) }
    fun setUdpHelperEnabled(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setUdpHelperEnabled(enabled) }
    fun setUdpHelperAddress(address: String) = viewModelScope.launch { preferencesRepository.setUdpHelperAddress(address) }
    fun setUdpHelperAllPorts(allPorts: Boolean) = viewModelScope.launch { preferencesRepository.setUdpHelperAllPorts(allPorts) }
    fun setBlockQuicUdp(block: Boolean) = viewModelScope.launch { preferencesRepository.setBlockQuicUdp(block) }
    fun setUdpSessionTimeoutSec(timeoutSec: Int) = viewModelScope.launch { preferencesRepository.setUdpSessionTimeoutSec(timeoutSec) }
    fun setSmartIpDiscoveryEnabled(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.setSmartIpDiscoveryEnabled(enabled)
    }
    fun setSmartRememberSuccessfulEnabled(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.setSmartRememberSuccessfulEnabled(enabled)
    }
    fun setSmartAutoReconnectEnabled(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.setSmartAutoReconnectEnabled(enabled)
    }
}
