# Veyra VPN — Security Hardening & APK Inspection Report

**Audit Date:** 2026-12-19  
**Target Artifact:** `VeyraVPN-v1.0.0-release.apk` (`com.khalil4ever.veyravpn`, `versionCode = 1`, `versionName = "1.0.0"`)  
**APK SHA-256:** `967dae4a5b21183834935a800a93bf98cd02bc71ae3aabf833dccf311e6c088f`  
**Signing Certificate (RSA-4096, v2+v3):** `73:55:60:CB:EC:FC:E6:EC:07:BF:41:C4:C6:EE:9B:B0:DD:E1:7A:80:F4:C8:AB:A4:AC:99:A1:C8:62:4B:22:D4`

---

## 1. Implemented Security Controls

| Control | Implementation | Verification |
|---|---|---|
| **Android Keystore Vault** | `KeystoreLicenseVault.kt` generates a 256-bit AES-GCM key in `AndroidKeyStore` (`veyra_vpn_license_vault_v1`, randomized IV per write) to seal the random installation ID and signed device token. | GCM tag tamper-detection wipes local session on modification, forcing online verification. |
| **Privacy-Preserving Device Binding** | 192-bit cryptographically random `installationId` (`SecureRandom`). Never reads IMEI, phone numbers, or SIM IDs. | Verified in `KeystoreLicenseVault.kt` and `AndroidManifest.xml` (no `READ_PHONE_STATE`). |
| **Atomic Backend One-Device Enforcement** | Cloudflare Workers + D1 executes conditional SQL update (`WHERE status = 'unused' AND revoked = 0 AND device_id_hash IS NULL`) and increments `token_version` on revoke/reset. | Verified by 13/13 live backend integration tests including concurrent/second-device `409` rejection and immediate `403` invalidation after revoke/reset. |
| **Zero Plaintext License Storage** | Backend hashes every license key and device ID with `HMAC-SHA256(KEY_PEPPER, ...)`. | Verified in `backend/worker.js` and `backend/schema.sql`. |
| **HTTPS-Only API Enforcement** | `network_security_config.xml` sets `cleartextTrafficPermitted="false"` trusting system CAs only. Both `LicenseRepository` and `GitHubUpdateRepository` reject non-`https://` URLs. | Verified in manifest and source. |
| **Backup Hardening** | `android:allowBackup="false"` prevents cloud/ADB extraction of encrypted license vault prefs. | Verified in `AndroidManifest.xml`. |
| **Verified GitHub Releases Updater** | Downloads over HTTPS, validates SHA-256 digest, verifies APK package name AND signing certificate SHA-256 against the currently installed app before invoking Android PackageInstaller. | Verified in `GitHubUpdateRepository.kt` and unit tests. |
| **Release Obfuscation & Shrinking** | `isMinifyEnabled = true`, `isShrinkResources = true`, R8 removes `Log.v/d/i/w` via `-assumenosideeffects`. Final APK shrunk to 3.0 MB. | Verified via `./gradlew assembleRelease` and DEX string inspection. |
| **Rate Limiting & Admin Auth** | D1 sliding-window rate limits per hashed IP on `/activate` and `/verify`; constant-time Bearer token check on `/v1/admin/*`. | Verified via live HTTP 401 test. |

---

## 2. APK & Repository Secret Inspection Results

A binary string scan of `classes*.dex` in `VeyraVPN-v1.0.0-release.apk` and a `rg` scan of the `VeyraVPN` git repository confirmed:

- **Admin Secrets (`ADMIN_API_SECRET`, `KEY_PEPPER`, `TOKEN_SIGNING_SECRET`):** **0 matches** in APK and **0 matches** in git repository.
- **Release Signing Keystore / Passwords:** **0 matches** in APK and **0 matches** in git repository (stored exclusively outside the repo in `/home/antigravity/keys/` and `/home/antigravity/private/` with `chmod 600`).
- **Hardcoded License / Access Keys:** **0 matches** — ZedVPN's legacy client-side key `ZVPN-PR2M-2027` was removed from `SubscriptionRepository.kt`.
- **Plaintext Issued License Keys (Initial 20):** **0 matches** in git repository or APK (exported exclusively to `/home/antigravity/private/veyra_initial_20_licenses.csv`, `chmod 600`).

---

## 3. Honest Disclosure of Limitations & Future Migration Plan

1. **R8 Obfuscation Limits:** R8 code shrinking and identifier obfuscation raise the cost of casual static analysis, **but never make an Android APK impossible to reverse-engineer**. Security-critical enforcement (one-device binding, key validation, expiration, revocation) is therefore enforced strictly on the remote Cloudflare Workers + D1 backend, never on the client alone.
2. **Preserved `PASTE_DECRYPTION_KEY` in APK:** To strictly preserve ZedVPN's existing encrypted server configuration feed (`https://post-get.zedstreamxky.workers.dev/YZYmvdgW`) without modifying the upstream worker infrastructure, `BuildConfig.PASTE_DECRYPTION_KEY` remains present in the client binary (1 occurrence found in DEX inspection). A determined reverse engineer with APK access can still extract this feed decryption key.
   - **Recommended Future Migration Plan (Non-Breaking):** Extend the Veyra licensing Worker (`veyra-license-api`) with an authenticated `GET /v1/config/feed` endpoint requiring a valid `Authorization: Bearer <device_token>`. The Worker can proxy/decrypt `YZYmvdgW` server-side using a Worker secret and deliver server configs only to licensed devices—allowing `PASTE_DECRYPTION_KEY` to be removed from future APK releases once migrated and regression-tested.
