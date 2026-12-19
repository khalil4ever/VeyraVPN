# Publishing Veyra VPN Releases (GitHub Releases Updater)

Veyra VPN checks `https://api.github.com/repos/khalil4ever/VeyraVPN/releases/latest` over HTTPS to discover application updates. **Application updates are strictly separate from VPN server configuration feeds** (`VpnFeedApiService`), which remain untouched.

---

## 1. Signing Identity Preservation (Critical)

Before releasing a new version, **always sign with the exact same release keystore** (`veyravpn-release.jks`, alias `veyravpn`).
Veyra VPN verifies the downloaded APK's signing certificate SHA-256 against the currently installed application's signing certificate. An APK signed with a different key is **rejected and deleted** automatically.

Never commit `.jks` keystores, passwords, or GitHub tokens to the repository.

---

## 2. Release Checklist

1. Bump `versionCode` (strictly increasing integer) and `versionName` in `app/build.gradle.kts`:
   ```kotlin
   versionCode = 2
   versionName = "1.1.0"
   ```
2. Build and sign the release APK (see [BUILDING.md](BUILDING.md)):
   ```bash
   ./gradlew testDebugUnitTest assembleRelease --no-daemon
   ```
3. Generate the SHA-256 checksum and `version.json` manifest:
   ```bash
   APK="VeyraVPN-v1.1.0.apk"
   cp app/build/outputs/apk/release/app-release.apk "$APK"
   SHA256=$(sha256sum "$APK" | awk '{print $1}')
   echo "${SHA256}  ${APK}" > "${APK}.sha256"
   cat > version.json <<EOF
   {
     "versionCode": 2,
     "versionName": "1.1.0",
     "apkAssetName": "${APK}",
     "sha256": "${SHA256}",
     "mandatory": false,
     "minSupportedVersionCode": 1,
     "releaseNotes": "Describe changes here."
   }
   EOF
   ```
4. Create a Git tag and GitHub Release (`v1.1.0+2`):
   ```bash
   git tag -a v1.1.0+2 -m "Veyra VPN v1.1.0"
   git push origin v1.1.0+2
   gh release create v1.1.0+2 "$APK" "${APK}.sha256" version.json \
     --title "Veyra VPN v1.1.0" \
     --notes "Release notes for v1.1.0"
   ```

---

## 3. Automated GitHub Actions Releases

The workflow at `.github/workflows/release.yml` automatically builds, signs, hashes, and publishes a GitHub Release whenever a `v*` tag is pushed. Configure these repository Actions Secrets in GitHub Settings:

- `VEYRA_KEYSTORE_BASE64` — `base64 -w0 veyravpn-release.jks`
- `VEYRA_KEY_ALIAS` — `veyravpn`
- `VEYRA_STORE_PASSWORD` — Keystore store password
- `VEYRA_KEY_PASSWORD` — Keystore key password
- `PASTE_DECRYPTION_KEY` — (optional override)
- `VEYRA_LICENSE_API_URL` — (optional override)
