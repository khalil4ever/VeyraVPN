# Security Policy

## Reporting a Vulnerability

If you discover a security vulnerability in ZedVPN (cryptography, packet handling, credential storage, or subscription verification), please report it privately to the repository maintainer rather than opening a public issue.

## Production Deployment Checklist

When building release APKs for production distribution:
1. Generate and store your release keystore (`*.jks`) outside of version control.
2. Supply your own `PASTE_DECRYPTION_KEY` via `local.properties` or CI secrets.
3. Rotate or remove any demo/local access keys before shipping public production builds.
