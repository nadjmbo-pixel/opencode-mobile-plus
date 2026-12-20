# OpenCode Mobile Plus

An experimental Android fork of [OpenCode Mobile](https://github.com/Eslamasabry/opencode-mobile-next), focused on reliable, user-configurable network proxy support while preserving upstream functionality.

**Current status:** Project instructions are being established. This repository is not yet a complete source mirror and does not yet contain a verified APK.

## Upstream
- Source: https://github.com/Eslamasabry/opencode-mobile-next
- Upstream branch: master
- GitHub reports the upstream repository at approximately 2.1 GB. Import the full source/history using a Git-aware transfer; do not recreate it through individual file API calls.
- Independent community fork; not affiliated with upstream maintainers.

## Goals
1. Import and track the complete upstream source without deleting existing features.
2. Add optional HTTP, HTTPS proxy (CONNECT), and SOCKS5 configuration.
3. Support proxy authentication, bypass rules, connection testing, and clear status.
4. Apply proxy settings to actual supported app networking clients and runtimes, not only the settings screen.
5. Build and verify APKs through CI; never auto-install or auto-flash.

## Proxy requirements
- Direct / HTTP / HTTPS proxy / SOCKS5 modes; proxy disabled by default.
- Host, port, optional username/password, and bypass list.
- Secure credential storage using Android Keystore-backed storage; redact secrets from logs and diagnostics.
- Test connection with bounded timeouts and actionable errors.
- Audit OkHttp/Ktor/Java clients, WebSockets, streaming, downloads, update checks, and on-device runtime/subprocess networking separately.
- Handle DNS, IPv4/IPv6, redirects, streaming, and long-lived connections where supported.
- Never silently bypass a configured proxy. Provide a one-tap direct-connection reset.
- Preserve TLS certificate and hostname validation; no TLS interception, trust-all certificates, or pinning bypass.
- A proxy is transport routing only. Do not claim it changes account quotas, entitlements, identity, or provider-side rate limits. Do not implement quota/rate-limit evasion or identity spoofing.

## Quality and delivery
- Preserve upstream architecture, UI, features, translations, tests, signing/update behavior, license and third-party notices.
- Add unit/integration tests for parsing, routing, auth, bypass, failures, and direct mode.
- Add CI for lint/tests and debug APK assembly. Do not publish/sign releases without explicit maintainer configuration.
- Never commit API keys, proxy credentials, keystores, signing files, local properties, or personal data.

## License
The upstream project states that it is MIT-licensed. Preserve its LICENSE, copyright notices, and THIRD_PARTY_NOTICES when importing source. Clearly identify new code and its license.
