# ZedVPN Source-Code Architecture Report

**Audit Date:** 2026-12-19  
**Source of Truth Repository:** `https://github.com/khalil4ever/ZedVPN` (commit `0effe00`, branch `main`)  
**Target Redesign Application:** **Veyra VPN** (`com.khalil4ever.veyravpn`, repository `https://github.com/khalil4ever/VeyraVPN`)

---

## 1. Platform, Language & Build Configuration

| Attribute | ZedVPN Original |
|---|---|
| Language | Kotlin 2.0.21 (JVM target 17) |
| Android Framework | Jetpack Compose (BOM `2024.10.01`), Material 3 (`1.3.0`), Navigation Compose (`2.8.9`) |
| Build System | Android Gradle Plugin `8.7.3`, Gradle Wrapper `8.9` |
| SDK Levels | `minSdk = 24`, `compileSdk = 36`, `targetSdk = 36` |
| Package Namespace | `com.example` |
| Application ID | `com.aistudio.aegisvpn.kqzmxp` |
| Version | `versionCode = 2`, `versionName = "1.1"` |
| Source Footprint | 39 Kotlin files (16,720 total lines) |
| Minification / Obfuscation | Disabled (`isMinifyEnabled = false`) |

---

## 2. Layered Architecture & File Boundary

The codebase cleanly separates the **VPN Engine**, **Data/Config Layer**, and **UI Presentation Layer**:

### A. VPN Engine Layer (`app/src/main/java/com/example/vpn/`) — 17 files (**PRESERVE INTACT**)
1. `AegisVpnService.kt` (1,487 lines): Android `VpnService` foreground service (`FOREGROUND_SERVICE_SPECIAL_USE`, notification ID `4102`, channel `aegis_vpn_channel`). Manages TUN interface (`10.8.0.2/32`, MTU `1500`, strict `0.0.0.0/0` routing, DNS routes), packet dispatch loop, 12s session sweeper, keep-alive probes, exponential reconnect backoff (`2/4/8/12/15s`), network-change listener, and subscription enforcement.
2. `TunTcpEngine.kt` (428 lines): User-space TCP stack bridging TUN IPv4 TCP packets into upstream proxy streams.
3. `UdpForwarderEngine.kt` (320 lines): Handles UDP tunneling, direct forwarding, DNS-only mode, QUIC UDP blocking, and session timeouts.
4. `UdpForwarderHelper.kt` (138 lines): Optional external UDP helper redirector.
5. `SshWsTunnelManager.kt` (234 lines): SSH-over-WebSocket (`ssh_ws`) tunneling via `com.github.mwiede:jsch:0.2.21`.
6. `UpstreamTunnelStream.kt` (320 lines): V2Ray VLESS over WebSocket (`v2ray_vless`) framing and streaming.
7. `VmessWsStream.kt` (356 lines) & `VmessCrypto.kt` (226 lines): V2Ray VMess over WebSocket (`v2ray_vmess`) AEAD/stream encryption and protocol framing.
8. `PayloadHandshakeHelper.kt` (534 lines): TLS/SNI socket upgrade, HTTP/WebSocket custom payload injection, HTTP proxy chaining, host DNS caching, and RTT measurement.
9. `UpgradedSocketPool.kt` (96 lines): Pre-warmed upgraded WebSocket/TLS socket pooling.
10. `TunnelDnsResolver.kt` (368 lines): DNS resolution over tunnel or configured DNS providers (Cloudflare `1.1.1.1`, Google `8.8.8.8`, Quad9 `9.9.9.9`).
11. `TunnelConnectionVerifier.kt` (444 lines): Post-handshake connectivity verification through the active tunnel.
12. `TunnelHttpSocketBridge.kt` (290 lines): HTTP-over-tunnel socket bridge for in-tunnel verification and API calls.
13. `IpPacketHelper.kt` (422 lines): IPv4/TCP/UDP/ICMP header parsing and checksum calculation.
14. `NetworkIpMonitor.kt` (274 lines): Active network type (Wi-Fi / Cellular), interface IP, and connectivity change Flow monitor.
15. `VpnStateHolder.kt` (257 lines) & `VpnTunnelState.kt` (36 lines): Reactive `StateFlow<VpnTunnelState>` single source of truth for connection status (`DISCONNECTED`, `CONNECTING`, `RECONNECTING`, `CONNECTED`, `ERROR`), active server, tx/rx bytes & packets, DNS/UDP counters, latency, and diagnostic logs.

### B. Data, Feed & Caching Layer (`app/src/main/java/com/example/data/`) — 9 files
- **Preserve intact:**
  - `api/VpnFeedApiService.kt` (110 lines): Retrofit + OkHttp + Moshi client against `https://post-get.zedstreamxky.workers.dev/` with cache-busting query param `?_t=<epochMs>` and custom `EncryptedPasteConverterFactory`.
    - `GET YZYmvdgW` — Encrypted VPN server configuration feed (**PRESERVE**).
    - `GET vZyEYr7U` — Encrypted subscription feed (**PRESERVE**).
    - `GET aeDtNMIX` — Legacy app update endpoint (**REPLACE USAGE** with GitHub Releases updater).
  - `api/PasteDecryptor.kt` (132 lines): AES-256-GCM decryption (`AES/GCM/NoPadding`, 12-byte IV prefix, 128-bit auth tag) using `BuildConfig.PASTE_DECRYPTION_KEY` (32-byte Base64 key, overridable via `local.properties` or env var). Includes captive-portal HTML detection and JSON wrapper unwrapping.
  - `api/VpnFeedModels.kt` (118 lines): `VpnFeedResponse`, `VpnServerDto`, `GeneratedConfigDto` preserving all server addresses, ports, credentials, SNI, WS paths/headers, TLS mode, HTTP proxy settings, and payload templates.
  - `api/SubscriptionModels.kt` (58 lines) & `repository/SubscriptionRepository.kt` (777 lines): Existing feed subscription & bandwidth tracking logic.
  - `repository/VpnRepository.kt` (180 lines): Remote feed sync, version comparison, offline cached fallback, and real socket handshake benchmarking (`probeServer` / `benchmarkAllServers`).
  - `preferences/UserPreferencesRepository.kt` (274 lines): Jetpack DataStore (`aegis_vpn_prefs`) storing cached feed JSON, cached config version, selected server ID, theme, DNS, strict routing, reconnect, and UDP parameters.
- **Replace in Veyra VPN:**
  - `api/AppUpdateModels.kt` & `repository/AppUpdateRepository.kt`: Legacy worker-based update checker replaced by GitHub Releases API updater (`GitHubUpdateRepository`) with SHA-256 checksum & APK signing certificate verification.

### C. UI Presentation Layer (`app/src/main/java/com/example/ui/` & `MainActivity.kt`) — 13 files (**COMPLETE REDESIGN**)
- `MainActivity.kt`, `ui/AegisVpnApp.kt`, `ui/VpnViewModel.kt`
- `ui/screens/{ShieldScreen, ServersScreen, PlanScreen, SettingsScreen}.kt`
- `ui/components/{AppUpdateDialog, SubscriptionPackageBadge, VpnShieldCanvas}.kt`
- `ui/theme/{Color, Theme, Type}.kt`

---

## 3. Live Server Infrastructure Audit

Auditing the live encrypted feed (`GET YZYmvdgW`, decrypted with AES-256-GCM) confirmed:
- **Feed Version:** Config `#43` (`2.0.38`)
- **Active Servers:** 14 enabled server profiles across **5 regions**:
  - Thailand (`TH`): V2Ray VLESS (WS port 80, SNI + WS path), SSH WebSocket (WS port 80, SNI + WS path)
  - South Africa (`ZA`): V2Ray VMess (WS + TLS port 443, SNI + WS path)
  - United States (`US`): SSH WebSocket (WS port 80)
  - France (`FR`): SSH WebSocket (WS port 80, SNI)
  - Indonesia (`ID`): SSH WebSocket (WS port 80, SNI)
- **Supported Protocols:** `v2ray_vless`, `v2ray_vmess`, `ssh_ws`

All 14 live profiles, their exact parameters, and dynamic future feed updates remain 100% preserved through `VpnFeedApiService` + `PasteDecryptor` + `VpnRepository`.

---

## 4. Permissions & Dependencies

- **Android Permissions:** `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`, `REQUEST_INSTALL_PACKAGES`.
- **Android Services & Providers:** `AegisVpnService` (`BIND_VPN_SERVICE`), `androidx.core.content.FileProvider` (`${applicationId}.fileprovider`).
- **Core Libraries:** AndroidX Core/Activity/Lifecycle, Jetpack Compose Material 3, Navigation Compose, DataStore Preferences, Kotlin Coroutines, Retrofit 2.11.0, OkHttp 4.12.0, Moshi 1.15.1, JSch 0.2.21 (`com.github.mwiede:jsch`).
- **Bundled Fonts:** `Space Grotesk`, `Plus Jakarta Sans`, `JetBrains Mono` (preserved for crisp typographic hierarchy and monospace telemetry/key rendering).

---

## 5. Open-Source Android UI Repository Research (Phase 3 Foundation)

Before designing Veyra VPN's UI, we surveyed maintained open-source Android Compose & VPN projects on GitHub:

| Repository | License | Strengths Evaluated | Adoption Decision |
|---|---|---|---|
| `mullvad/mullvadvpn-app` | GPL-3.0 | Clean high-contrast connection card, unambiguous tunnel status typography, structured location list, crisp dark slate palette | **Design inspiration only** (no GPL code copied into MIT/proprietary app) |
| `ProtonVPN/android-app` | GPL-3.0 | Clear server latency/protocol chips, clean connection details drawer, calm enterprise dark/light palettes | **Design inspiration only** (licensing boundary respected) |
| `android/nowinandroid` | Apache-2.0 | Reference Material 3 Compose theming, surface tonal elevation hierarchy, adaptive edge-to-edge navigation & `WindowInsets` handling | **Architectural pattern adopted** (Material 3 surface tokens, edge-to-edge layout, unidirectional state flow) |
| `android/compose-samples` | Apache-2.0 | Custom Compose `Canvas` animations, `AnimatedContent`, spring-physics state transitions | **Patterns adopted** for custom power orb & telemetry transitions |
| `chrisbanes/haze` | Apache-2.0 | Real-time blur/glassmorphism for Compose | **Evaluated & skipped** to avoid Kotlin 2.4 / Compose 1.12 version incompatibility with Kotlin 2.0.21; subtle translucent glass cards implemented natively with Compose layered brushes and hairline borders for `minSdk 24` compatibility |
