# Veyra VPN

A commercial-grade Android VPN client built on the proven **ZedVPN** tunneling engine (`V2Ray VLESS`, `V2Ray VMess`, `SSH-WS`), redesigned with a modern 2026 Material 3 Jetpack Compose UI, GitHub Releases verified auto-updater, and backend-enforced one-device license activation.

---

## Highlights

- **Preserved Tunneling Engine:** 100% compatibility with the existing encrypted AES-256-GCM server feed (`VpnFeedApiService` + `PasteDecryptor`), offline cache fallback, `AegisVpnService`, `TunTcpEngine`, `UdpForwarderEngine`, `SshWsTunnelManager`, `UpstreamTunnelStream`, `VmessWsStream`, and `PayloadHandshakeHelper`.
- **Premium Material 3 UI:** Refined Obsidian Slate & Brushed Titanium dark mode and Alabaster & Graphite light mode, custom Canvas-animated `VeyraConnectButton`, real-time duration & TX/RX telemetry, live latency benchmarking, and 9 complete screens.
- **GitHub Releases Verified Updates:** Discovers new releases by `versionCode`, verifies SHA-256 checksums AND Android APK signing certificate identity against the installed app before launching Android's PackageInstaller.
- **One-Device Backend Licensing:** Cloudflare Workers + D1 SQLite backend enforcing atomic single-device key activation, Android Keystore AES-256-GCM local vault, rate limiting, remote revocation, and administrator-controlled device resets.

---

## Documentation

- [Architecture Report](docs/ARCHITECTURE_REPORT.md)
- [VPN Engine Preservation Checklist](docs/PRESERVATION_CHECKLIST.md)
- [Original vs. Redesigned Feature Comparison](docs/FEATURE_COMPARISON.md)
- [Backend Deployment & License Admin Guide](docs/BACKEND_DEPLOY.md)
- [Security Hardening & APK Inspection Report](docs/SECURITY_REPORT.md)
- [Server Regression & Testing Report](docs/SERVER_REGRESSION.md)
- [Build Instructions](BUILDING.md)
- [Release Publishing Instructions](RELEASING.md)
