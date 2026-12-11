# PassForge Documentation & Reports

This directory contains the architecture documentation, user manual, version log, bug audit log, and test verification reports for PassForge Android (`v1.0.10`).

## Contents

| Document | Description |
| --- | --- |
| [ARCHITECTURE.md](ARCHITECTURE.md) | Cryptographic key hierarchy, domain-separated AAD tags, SQLite schema, private Git sync layout, Autofill/Passkey design, and Gradle module layout |
| [USER_MANUAL.md](USER_MANUAL.md) | End-to-end usage guide covering setup, all 8 item categories, 2FA QR scanner, Autofill & Chrome setup, Passkeys, Watchtower, Theme Studio, backups, Git sync, and the companion CLI |
| [VERSION_LOG.md](VERSION_LOG.md) | Release-by-release version log from `v1.0.0` through `v1.0.10` (synced with root [CHANGELOG.md](../CHANGELOG.md)) |
| [BUG_AUDIT_REPORT.md](BUG_AUDIT_REPORT.md) | Detailed defect and hardening log covering issues identified and fixed across `v1.0.0`–`v1.0.10` |
| [TEST_AND_LINT_REPORT.md](TEST_AND_LINT_REPORT.md) | Unit tests, Android Lint analysis, release APK signing verification, and device instrumentation status |

## Local Build & Tool Output Locations (Not Committed)

Generated binary artifacts and HTML/SARIF build reports remain outside source control under `build/`:

- **Signed Release APK:** `app/build/outputs/apk/release/app-release.apk`
- **Debug & Instrumentation Test APKs:** `app/build/outputs/apk/debug/` and `app/build/outputs/apk/androidTest/debug/`
- **Android Lint HTML / SARIF / Text Reports:** `app/build/reports/lint-results-debug.html` (`.sarif`, `.txt`, `.xml`)
- **Gradle Test HTML Reports:** `core/build/reports/tests/test/index.html`, `cli/build/reports/tests/test/index.html`, `app/build/reports/tests/testDebugUnitTest/index.html`
- **GitHub Releases:** [PassForge Releases](https://github.com/Argon360/passforge-android/releases)
