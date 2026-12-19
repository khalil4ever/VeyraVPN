# Veyra VPN — Engine Preservation Checklist

Every item below maps the original ZedVPN VPN engine requirement to its exact source file(s) in `VeyraVPN` and verifies that its runtime behavior remains intact.

| # | Preservation Requirement | Preserved Source Files | Status |
|---|---|---|---|
| 1 | All existing VPN servers | Dynamic live feed via `VpnFeedApiService.getVpnFeed()` (`GET YZYmvdgW`) | Preserved (unchanged) |
| 2 | All existing server addresses | `VpnFeedModels.kt` (`serverHost`, `httpProxyHost`, `effectiveEndpointHost`) | Preserved (unchanged) |
| 3 | Existing ports | `VpnFeedModels.kt` (`serverPort`, `httpProxyPort`, `effectiveEndpointPort`) | Preserved (unchanged) |
| 4 | Existing connection protocols (`ssh_ws`, `v2ray_vless`, `v2ray_vmess`) | `SshWsTunnelManager.kt`, `UpstreamTunnelStream.kt`, `VmessWsStream.kt`, `VmessCrypto.kt`, `AegisVpnService.kt` | Preserved (unchanged) |
| 5 | Existing authentication credentials & parameters | `VpnFeedModels.kt` (`uuidOrUsername`, `passwordOrSecret`, `alterId`, `vlessFlow`) | Preserved (unchanged) |
| 6 | Existing SNI settings | `VpnFeedModels.kt` (`sniHost`, `effectiveSniHost`), `PayloadHandshakeHelper.kt` | Preserved (unchanged) |
| 7 | Existing WebSocket paths & headers | `VpnFeedModels.kt` (`wsPath`, `wsHostHeader`), `PayloadHandshakeHelper.kt` | Preserved (unchanged) |
| 8 | Existing TLS settings | `VpnFeedModels.kt` (`tlsMode`, `useSslSniTunnel`, `alpn`, `fingerprint`, `allowInsecureTls`), `PayloadHandshakeHelper.kt` | Preserved (unchanged) |
| 9 | Existing connection payloads | `VpnFeedModels.kt` (`httpMethod`, `payloadMode`, `customPayloadTemplate`, `generated`), `PayloadHandshakeHelper.kt` | Preserved (unchanged) |
| 10 | Existing configuration sources | `VpnFeedApiService.kt` (`https://post-get.zedstreamxky.workers.dev/`, `YZYmvdgW`, `vZyEYr7U`) | Preserved (unchanged) |
| 11 | Existing configuration retrieval mechanisms | `VpnFeedApiService.kt`, `VpnRepository.kt` (cache-busted fetch, version comparison) | Preserved (unchanged) |
| 12 | Existing encryption & decryption mechanisms | `PasteDecryptor.kt` (AES-256-GCM + `BuildConfig.PASTE_DECRYPTION_KEY`), `EncryptedPasteConverterFactory` | Preserved (unchanged) |
| 13 | Existing caching & offline fallback mechanisms | `UserPreferencesRepository.kt`, `VpnRepository.kt` (`PrefsConfigCacheStore`, `FeedLoadResult.CachedFallback`) | Preserved (unchanged) |
| 14 | Existing VPN connection service | `AegisVpnService.kt` (`VpnService`, `ACTION_CONNECT`/`RECONNECT`/`DISCONNECT`) | Preserved (unchanged; notification strings branded via `strings.xml`) |
| 15 | Existing tunnelling implementation | `TunTcpEngine.kt`, `UdpForwarderEngine.kt`, `UdpForwarderHelper.kt`, `IpPacketHelper.kt`, `UpgradedSocketPool.kt`, `TunnelHttpSocketBridge.kt`, `TunnelConnectionVerifier.kt` | Preserved (unchanged) |
| 16 | Existing DNS & routing functionality | `TunnelDnsResolver.kt`, `AegisVpnService.kt` (`10.8.0.2/32`, MTU `1500`, `0.0.0.0/0` strict routing, Cloudflare/Google/Quad9 DNS) | Preserved (unchanged) |
| 17 | Existing background connection functionality | `AegisVpnService.kt` (`FOREGROUND_SERVICE_SPECIAL_USE`, `NetworkIpMonitor.kt`, auto-reconnect, keep-alive probes) | Preserved (unchanged) |

## Intentional, Scoped Replacements & Additions
1. **App Update Mechanism (Phase 4):** `AppUpdateRepository.kt` / `aeDtNMIX` usage replaced with `GitHubUpdateRepository.kt` fetching from `https://api.github.com/repos/khalil4ever/VeyraVPN/releases/latest` with SHA-256 + APK signing certificate verification. VPN config feed (`YZYmvdgW`) is untouched.
2. **One-Device License Activation (Phase 5):** Added backend-enforced licensing layer (`com.khalil4ever.veyravpn.license.*`) using Android Keystore AES-256-GCM token storage + Cloudflare Worker/D1 backend, gating main dashboard access until activated.
3. **UI/UX Layer (Phase 3):** Complete Material 3 redesign consuming the exact same `VpnStateHolder.state`, `VpnRepository`, `UserPreferencesRepository`, and `AegisVpnService` controls.
4. **Package Identity & Branding (Phase 2):** Independent `applicationId = "com.khalil4ever.veyravpn"`, `versionCode = 1`, `versionName = "1.0.0"`, new app name `Veyra VPN`, and new launcher icon.
