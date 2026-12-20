# Instructions for OpenCode agents

You are working in OpenCode Mobile Plus, an experimental Android fork of https://github.com/Eslamasabry/opencode-mobile-next.

## First: inspect before changing
1. Inspect the repository, branches, tags, Gradle modules, app architecture, networking stack, runtime/process management, tests, CI, and release workflow.
2. Read all root/nested AGENTS.md files and relevant CONTRIBUTING, PRIVACY, LICENSE, and third-party notices.
3. Compare against upstream Eslamasabry/opencode-mobile-next and record the exact base commit/tag.
4. Identify every networking library and transport from source; do not assume.
5. Write docs/PROXY_AUDIT.md with a network-path coverage matrix before implementation.

## Preservation rules
- Do not replace the app with a demo, template, or simplified rewrite.
- Do not remove or regress existing screens, agents, model providers, terminal, projects, Git, pairing, notifications, widgets, updates, privacy controls, or runtime features.
- Avoid unrelated mass formatting.
- Preserve upstream license/copyright and third-party notices.
- If source is not imported, do not invent a project structure. First import/track the complete upstream source and history safely.

## Proxy scope
Implement optional user-controlled HTTP, HTTPS proxy endpoint (CONNECT), and SOCKS5 support, including optional authentication, bypass rules, connection test, status, diagnostics, and a clear direct/reset option.

### Architecture requirements
- Trace all outbound paths: Android API clients, WebSockets, streaming, downloads, update checks, and on-device Linux/agent runtime.
- Create one validated config model with Direct / HTTP / HTTPS / SOCKS5 modes.
- Apply it at actual client/transport construction points. Storing settings or proxying only the test request is not sufficient.
- Audit each stack independently. If a runtime cannot inherit proxy settings safely, document the limitation instead of claiming complete coverage.
- Support safe runtime changes by rebuilding affected clients/reconnecting sessions without corrupting active work.
- Never silently fall back around a configured proxy.
- Keep TLS certificate validation, hostname verification, pinning, and normal trust validation enabled.
- Store credentials with Android Keystore-backed secure storage. Redact passwords and authorization headers from logs, analytics, diagnostics, screenshots, and exports.
- Validate host, port, scheme, auth, and bypass patterns; use bounded timeouts and safe URL parsing.
- Provide actionable errors without exposing credentials.

## Security and service integrity
- No trust-all TLS, certificate interception, pinning bypass, IP rotation, identity/device fingerprint spoofing, or quota/rate-limit evasion.
- A proxy is a transport-routing setting only; never promise it resets or increases provider quotas.
- Never send proxy credentials to any host except the configured proxy.

## Tests
Cover config validation/serialization, HTTP CONNECT, SOCKS5 routing, auth success/failure, bypass matching, DNS and IPv4/IPv6 where supported, TLS validation, WebSockets, streaming, downloads, timeout/unreachable/auth-rejected cases, proxy switching, and regressions.
Use local mock proxy servers; do not rely on public proxies.

## Build and delivery
- Follow the repository's actual JDK, Android SDK, Gradle, and module instructions.
- Run formatting, unit tests, architecture checks, and Android debug build.
- Add GitHub Actions for PR validation and debug APK artifacts.
- Never auto-flash, auto-install, or silently publish releases.
- Report exact commands, results, warnings, and blockers. Never fabricate build success.
- Keep signing keys and secrets out of Git.

## Required deliverables
1. docs/PROXY_AUDIT.md — network-path audit and coverage matrix.
2. Proxy settings UI integrated with existing design system.
3. Secure configuration storage.
4. Real proxy routing in every supported networking stack.
5. Connection test and safe diagnostics.
6. Automated tests and CI workflow.
7. Updated README with supported paths and limitations.
8. Verified debug APK artifact after a successful build.

## Work sequence
Phase 1: inspect upstream and import/track complete source.
Phase 2: map networking paths and write audit.
Phase 3: implement config and secure storage.
Phase 4: integrate routing into actual clients/runtimes.
Phase 5: add tests and CI; fix regressions.
Phase 6: build APK, verify installability, document coverage.

Proceed autonomously through safe repository edits. If an external permission, secret, or upstream access is unavailable, document that blocker and continue independent work.
