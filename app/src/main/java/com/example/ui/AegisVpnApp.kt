package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.components.GodkiUpdateModalDialog
import com.example.ui.components.VeyraFloatingNavBar
import com.example.ui.components.VeyraNavItem
import com.example.ui.screens.AboutScreen
import com.example.ui.screens.AccountScreen
import com.example.ui.screens.ConnectionDetailsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.LicenseActivationScreen
import com.example.ui.screens.PrivacySecurityScreen
import com.example.ui.screens.ServersScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.UpdatesScreen
import com.example.ui.theme.LocalVeyraColors
import com.example.ui.theme.VeyraVpnTheme
import com.example.vpn.ConnectionStatus

private object VeyraRoutes {
    const val DASHBOARD = "dashboard"
    const val SERVERS = "servers"
    const val ACCOUNT = "account"
    const val SETTINGS = "settings"
    const val CONNECTION_DETAILS = "connection_details"
    const val UPDATES = "updates"
    const val PRIVACY = "privacy"
    const val ABOUT = "about"
}

private val bottomTabs = listOf(
    VeyraNavItem(VeyraRoutes.DASHBOARD, "Shield", Icons.Rounded.Shield),
    VeyraNavItem(VeyraRoutes.SERVERS, "Servers", Icons.Rounded.Public),
    VeyraNavItem(VeyraRoutes.ACCOUNT, "License", Icons.Rounded.VerifiedUser),
    VeyraNavItem(VeyraRoutes.SETTINGS, "Settings", Icons.Rounded.Settings)
)

@Composable
fun AegisVpnApp(viewModel: VpnViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Automatically launch Android PackageInstaller as soon as an update triggered via "Update Now" finishes verification
    LaunchedEffect(uiState.appUpdate.pendingAutoInstall, uiState.appUpdate.verifiedApkPath) {
        if (uiState.appUpdate.pendingAutoInstall && !uiState.appUpdate.verifiedApkPath.isNullOrBlank()) {
            viewModel.consumeAutoInstallTrigger()
            viewModel.installVerifiedUpdate(context)
        }
    }

    VeyraVpnTheme(themeMode = uiState.preferences.themeMode) {
        when {
            uiState.license.isCheckingInitial -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = LocalVeyraColors.current.accentCobalt)
                }
            }

            !uiState.license.isActivated -> {
                LicenseActivationScreen(
                    licenseState = uiState.license,
                    onActivate = { key -> viewModel.activateLicense(key) }
                )
            }

            else -> {
                VeyraMainShell(uiState = uiState, viewModel = viewModel)
            }
        }

        // Automatic glassmorphic update popup with 2-day grace timer & mandatory enforcement
        if (uiState.appUpdate.availableUpdate != null &&
            (uiState.appUpdate.showUpdatePopup || uiState.appUpdate.isMandatoryEnforced)
        ) {
            GodkiUpdateModalDialog(
                updateState = uiState.appUpdate,
                onUpdateNow = { viewModel.startAppUpdateDownload(autoLaunchInstallerOnReady = true) },
                onInstallVerified = { viewModel.installVerifiedUpdate(context) },
                onCancelDownload = { viewModel.cancelAppUpdateDownload() },
                onUpdateLater = { viewModel.dismissUpdatePopup() }
            )
        }
    }
}

@Composable
private fun VeyraMainShell(
    uiState: VpnUiState,
    viewModel: VpnViewModel
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingServerIdForPermission by remember { mutableStateOf<String?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Tunnel notification proceeds regardless; Android handles grant cleanly */ }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val serverId = pendingServerIdForPermission
        pendingServerIdForPermission = null
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.startVpnConnection(serverId)
        } else {
            viewModel.emitNotice("VPN permission is required to establish an encrypted tunnel.")
        }
    }

    fun requestConnect(serverId: String? = null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val prepareIntent = runCatching { VpnService.prepare(context) }.getOrNull()
        if (prepareIntent != null) {
            pendingServerIdForPermission = serverId
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            viewModel.startVpnConnection(serverId)
        }
    }

    fun handlePrimaryConnectToggle() {
        when (uiState.tunnelState.status) {
            ConnectionStatus.CONNECTED,
            ConnectionStatus.CONNECTING,
            ConnectionStatus.RECONNECTING -> viewModel.disconnectVpn()

            ConnectionStatus.DISCONNECTED,
            ConnectionStatus.ERROR -> requestConnect()
        }
    }

    LaunchedEffect(uiState.bannerNotice?.id) {
        val notice = uiState.bannerNotice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(notice.message)
        viewModel.clearBannerNotice()
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showBottomBar = currentRoute in setOf(
        VeyraRoutes.DASHBOARD,
        VeyraRoutes.SERVERS,
        VeyraRoutes.ACCOUNT,
        VeyraRoutes.SETTINGS
    )

    fun navigateTopTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            if (showBottomBar) {
                VeyraFloatingNavBar(
                    items = bottomTabs,
                    currentRoute = currentRoute,
                    onSelect = ::navigateTopTab
                )
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = VeyraRoutes.DASHBOARD,
            enterTransition = { fadeIn(animationSpec = tween(220)) },
            exitTransition = { fadeOut(animationSpec = tween(180)) },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            composable(VeyraRoutes.DASHBOARD) {
                DashboardScreen(
                    uiState = uiState,
                    onConnectToggle = ::handlePrimaryConnectToggle,
                    onReconnect = {
                        val prepareIntent = runCatching { VpnService.prepare(context) }.getOrNull()
                        if (prepareIntent != null) {
                            vpnPermissionLauncher.launch(prepareIntent)
                        } else {
                            viewModel.reconnectVpn()
                        }
                    },
                    onQuickSelectServer = { server ->
                        val wasConnected = uiState.tunnelState.status == ConnectionStatus.CONNECTED
                        viewModel.selectServer(server)
                        if (wasConnected) {
                            viewModel.reconnectVpn(server.id)
                            viewModel.emitNotice("Switching tunnel to ${server.regionName.ifBlank { server.profileName }}…")
                        } else {
                            viewModel.emitNotice("Selected ${server.regionName.ifBlank { server.profileName }}")
                        }
                    },
                    onRefreshPublicIp = { viewModel.refreshPublicIp(userInitiated = true) },
                    onPublicIpCopied = { viewModel.emitNotice(it) },
                    onToggleSaveCurrent = { viewModel.toggleSaveCurrentConnection() },
                    onConnectSavedFastIp = { fav ->
                        val server = uiState.servers.firstOrNull { it.id == fav.serverId && it.enabled }
                        when {
                            server == null ->
                                viewModel.emitNotice("That saved server is no longer available.")
                            uiState.tunnelState.status == ConnectionStatus.CONNECTED &&
                                uiState.tunnelState.activeServer?.id == fav.serverId ->
                                viewModel.emitNotice("Already connected to ${fav.label} ⭐")
                            uiState.tunnelState.status == ConnectionStatus.CONNECTED -> {
                                viewModel.selectServer(server)
                                viewModel.reconnectVpn(server.id)
                                viewModel.emitNotice("Switching to saved ${fav.label}…")
                            }
                            else -> requestConnect(fav.serverId)
                        }
                    },
                    onRemoveSavedFastIp = { viewModel.removeSavedFastIp(it) },
                    onOpenServers = { navigateTopTab(VeyraRoutes.SERVERS) },
                    onOpenSettings = { navigateTopTab(VeyraRoutes.SETTINGS) },
                    onOpenAccount = { navigateTopTab(VeyraRoutes.ACCOUNT) },
                    onOpenConnectionDetails = { navController.navigate(VeyraRoutes.CONNECTION_DETAILS) },
                    onOpenUpdates = { navController.navigate(VeyraRoutes.UPDATES) }
                )
            }

            composable(VeyraRoutes.SERVERS) {
                ServersScreen(
                    uiState = uiState,
                    onSelectServer = { server ->
                        val wasConnected = uiState.tunnelState.status == ConnectionStatus.CONNECTED
                        viewModel.selectServer(server)
                        if (wasConnected) {
                            viewModel.reconnectVpn(server.id)
                            viewModel.emitNotice("Switching tunnel to ${server.profileName.ifBlank { server.regionName }}…")
                        } else {
                            viewModel.emitNotice("Selected ${server.profileName.ifBlank { server.regionName }}")
                        }
                    },
                    onPingServer = { viewModel.pingSingleServer(it) },
                    onBenchmarkAll = { viewModel.benchmarkServers() },
                    onRefreshFeed = { viewModel.refreshFeed() },
                    onSearchChange = { viewModel.updateSearchQuery(it) },
                    onSelectCategory = { viewModel.selectCategory(it) }
                )
            }

            composable(VeyraRoutes.ACCOUNT) {
                AccountScreen(
                    licenseState = uiState.license,
                    onVerifyNow = { viewModel.verifyLicenseNow() },
                    onDeactivateLocal = { viewModel.deactivateLocalLicense() },
                    onCopyInfo = { viewModel.emitNotice(it) }
                )
            }

            composable(VeyraRoutes.SETTINGS) {
                SettingsScreen(
                    uiState = uiState,
                    onSetThemeMode = viewModel::setThemeMode,
                    onSetDnsProvider = viewModel::setDnsProvider,
                    onSetStrictRoute = viewModel::setStrictAllTrafficRoute,
                    onSetVerifyHandshake = viewModel::setVerifyHandshakeOnConnect,
                    onSetAutoReconnect = viewModel::setAutoReconnectEnabled,
                    onSetReconnectOnNetworkChange = viewModel::setReconnectOnNetworkChange,
                    onSetKeepAlive = viewModel::setKeepAliveEnabled,
                    onSetReconnectMaxAttempts = viewModel::setReconnectMaxAttempts,
                    onSetUdpForwardMode = viewModel::setUdpForwardMode,
                    onSetBlockQuicUdp = viewModel::setBlockQuicUdp,
                    onSetUdpTimeoutSec = viewModel::setUdpSessionTimeoutSec,
                    onSetUdpHelperEnabled = viewModel::setUdpHelperEnabled,
                    onSetUdpHelperAddress = viewModel::setUdpHelperAddress,
                    onSetSmartIpDiscovery = viewModel::setSmartIpDiscoveryEnabled,
                    onSetSmartRememberSuccessful = viewModel::setSmartRememberSuccessfulEnabled,
                    onSetSmartAutoReconnect = viewModel::setSmartAutoReconnectEnabled,
                    onOpenUpdates = { navController.navigate(VeyraRoutes.UPDATES) },
                    onOpenAccount = { navigateTopTab(VeyraRoutes.ACCOUNT) },
                    onOpenConnectionDetails = { navController.navigate(VeyraRoutes.CONNECTION_DETAILS) },
                    onOpenPrivacySecurity = { navController.navigate(VeyraRoutes.PRIVACY) },
                    onOpenAbout = { navController.navigate(VeyraRoutes.ABOUT) }
                )
            }

            composable(VeyraRoutes.CONNECTION_DETAILS) {
                ConnectionDetailsScreen(
                    uiState = uiState,
                    onBack = { navController.popBackStack() },
                    onCopyLogs = { viewModel.emitNotice(it) }
                )
            }

            composable(VeyraRoutes.UPDATES) {
                UpdatesScreen(
                    updateState = uiState.appUpdate,
                    onBack = { navController.popBackStack() },
                    onCheckNow = { viewModel.checkForAppUpdate(userInitiated = true) },
                    onStartDownload = { viewModel.startAppUpdateDownload() },
                    onCancelDownload = { viewModel.cancelAppUpdateDownload() },
                    onInstallVerified = { viewModel.installVerifiedUpdate(context) }
                )
            }

            composable(VeyraRoutes.PRIVACY) {
                PrivacySecurityScreen(onBack = { navController.popBackStack() })
            }

            composable(VeyraRoutes.ABOUT) {
                AboutScreen(onBack = { navController.popBackStack() })
            }
        }
    }
}
