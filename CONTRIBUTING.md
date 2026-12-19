# Contributing to ZedVPN

Thank you for your interest in contributing to **ZedVPN**!

## Getting Started

1. Fork the repository and create a feature branch:
   ```bash
   git checkout -b feat/my-improvement
   ```
2. Open the project in Android Studio (JDK 17, Android SDK 36).
3. Make sure your changes build and pass tests before opening a pull request:
   ```bash
   ./gradlew assembleDebug testDebugUnitTest
   ```

## Guidelines

- Follow official Kotlin formatting (`kotlin.code.style=official`).
- Never commit private signing keystores (`*.jks`, `*.keystore`), `local.properties`, or private VPN server credentials.
- Include unit tests for protocol, cryptography, packet parsing, or subscription logic changes.
