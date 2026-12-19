# Building Veyra VPN

## Prerequisites

- **JDK 17** (Temurin / OpenJDK 17)
- **Android SDK** with Platform `36` (`compileSdk = 36`, `targetSdk = 36`) and Build-Tools `35.0.0+`
- **Gradle Wrapper** (`./gradlew`, Gradle `8.9`, AGP `8.7.3`)

Configure `local.properties` in the repository root (gitignored):
```properties
sdk.dir=/path/to/android-sdk
```

---

## 1. Run JVM Unit Tests

```bash
./gradlew testDebugUnitTest --no-daemon
```

## 2. Build Debug APK

```bash
./gradlew assembleDebug --no-daemon
```
Output: `app/build/outputs/apk/debug/app-debug.apk`

## 3. Build Signed, R8-Hardened Release APK

Provide your external release keystore via environment variables (or gitignored `local.properties`):

```bash
VEYRA_KEYSTORE_PATH=/path/to/veyravpn-release.jks \
VEYRA_KEY_ALIAS=veyravpn \
VEYRA_STORE_PASSWORD="<store-pass>" \
VEYRA_KEY_PASSWORD="<key-pass>" \
./gradlew assembleRelease --no-daemon
```

Output: `app/build/outputs/apk/release/app-release.apk`

### Optional Build Configuration Overrides
- `PASTE_DECRYPTION_KEY` — AES-256-GCM key for decrypting the preserved VPN server feed
- `VEYRA_LICENSE_API_URL` — Base HTTPS URL for the one-device licensing backend
- `VEYRA_GITHUB_OWNER` / `VEYRA_GITHUB_REPO` — GitHub Releases repository source

### Verify APK Signature
```bash
$ANDROID_HOME/build-tools/35.0.0/apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
```
