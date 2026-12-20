# Native CI baseline build request

This branch exists to run the restored upstream Native CI workflow against the imported source tree.

Scope:
- Verify the imported Android/Kotlin project compiles and passes its upstream CI checks.
- Produce the preview/debug APK artifact from this exact branch.
- This is a baseline build only. It does not claim that VPN, proxy support, automatic IP switching, or provider quota changes have been implemented.
- The architecture and feature boundaries are documented in OPENCODE_TASK.md, especially section 10.

Source baseline: https://github.com/Eslamasabry/opencode-mobile-next
Imported source branch: https://github.com/nadjmbo-pixel/opencode-mobile-plus/tree/upstream-source
