# Veyra VPN — Verification & Regression Test Report

**Test Date:** 2026-12-19  
**Release Artifact Tested:** `VeyraVPN-v1.0.0-release.apk` (`3.0 MB`, `versionCode = 1`, `versionName = "1.0.0"`)

---

## 1. Automated & Live Tests Executed (PASS)

| # | Test Area | Execution Method | Result | Evidence |
|---|---|---|---|---|
| 1 | Release & Debug APK Build + R8 Minification | `./gradlew testDebugUnitTest assembleDebug assembleRelease --no-daemon` | **PASS** | `BUILD SUCCESSFUL` (3.0 MB signed release APK, `lintVitalRelease` passed) |
| 2 | APK Signing Verification (v2 + v3 RSA-4096) | `apksigner verify --verbose --print-certs` | **PASS** | Valid 1-signer RSA-4096 cert `735560cb...22d4` |
| 3 | APK Manifest & Permissions Verification | `aapt2 dump badging` | **PASS** | `com.khalil4ever.veyravpn`, `versionCode=1`, `versionName=1.0.0`, `Veyra VPN` |
| 4 | Feed Decryption & Captive-Portal Rejection (JVM) | `VpnFeedPreservationTest` (3 unit tests) | **PASS** | 3/3 passed |
| 5 | GitHub Release Metadata & SHA-256 Logic (JVM) | `GitHubUpdateRepositoryTest` (5 unit tests) | **PASS** | 5/5 passed |
| 6 | Live Encrypted Server Feed Sync & Decryption | Python AES-256-GCM against live `YZYmvdgW` | **PASS** | Decrypted Config `#43` (`v2.0.38`), 14 active servers |
| 7 | Backend Admin Authentication Rejection | Live HTTP `GET /v1/admin/licenses` (bad token) | **PASS** | `401 UNAUTHORIZED` |
| 8 | Invalid License Key Rejection | Live HTTP `POST /v1/license/activate` | **PASS** | `404 INVALID_KEY` |
| 9 | Expired License Key Rejection | Live HTTP `POST /v1/license/activate` (2025 expiry) | **PASS** | `403 LICENSE_EXPIRED` |
| 10 | Valid One-Device License Activation (Device A) | Live HTTP `POST /v1/license/activate` | **PASS** | `200`, `status=active`, device-bound HMAC token issued |
| 11 | One-Device Restriction (Device B Blocked) | Live HTTP `POST /v1/license/activate` (same key, Device B) | **PASS** | `409 DEVICE_LIMIT_REACHED` |
| 12 | Token Verification & Forged Device Rejection | Live HTTP `POST /v1/license/verify` (Device A vs Device B) | **PASS** | `200 valid=true` (Device A) / `403 DEVICE_MISMATCH` (Device B) |
| 13 | Admin Device Reset & Re-Activation | Live `reset-device` → old token verify → Device B activate | **PASS** | Old device rejected (`403 DEVICE_RESET`), Device B activated (`200`) |
| 14 | Admin Revocation & Immediate Session Kill | Live `revoke` → active token verify → reactivation attempt | **PASS** | Both rejected immediately (`403 LICENSE_REVOKED`) |
| 15 | Activation Audit History | Live `GET /v1/admin/licenses/:id` | **PASS** | 7 chronological audit events recorded |
| 16 | Live GitHub Releases API Discovery | Live `GET /repos/khalil4ever/VeyraVPN/releases/latest` | **PASS** | Verified after publishing `v1.0.0+1` with APK, `.sha256`, and `version.json` |
| 17 | Server Endpoint Reachability (VM TCP Probes) | Live socket probes across all 14 decrypted servers | **PARTIAL (10/14 TCP OK)** | See [SERVER_REGRESSION.md](SERVER_REGRESSION.md) |

---

## 2. Device-Dependent Tests NOT Executed in Headless VM (Requires Physical Android Device)

Because this environment is a headless Linux VM without an attached Android device, emulator, or Android `VpnService` TUN kernel interface, the following tests were **NOT** executed and must be run on a physical Android device before broad commercial distribution:

- Android UI startup rendering, animations, touch responsiveness, and layout overflow checks across multiple physical Android screen sizes (compact phone, standard phone, tablet, dark/light modes).
- Android `VpnService.prepare()` system consent dialog and `POST_NOTIFICATIONS` runtime permission flow.
- End-to-end live TUN traffic routing across all 14 server profiles (`VLESS`, `VMess`, `SSH-WS`) including carrier-specific Zamtel zero-rated SNI/proxy handshakes.
- Live Tunnel Connecting → Connected → Disconnecting → Unexpected Disconnect → Auto-Reconnect and Wi-Fi ↔ Cellular network switching.
- Android `PackageInstaller` UI installation handoff and `REQUEST_INSTALL_PACKAGES` permission prompt on Android 8–16 devices.
