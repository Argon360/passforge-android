# PassForge

PassForge is an open-source, offline-first password manager for Android. It keeps your entire vault encrypted locally on your device and uses your own private Git repository for cross-device backup and sync, with no third-party cloud servers, accounts, subscriptions, or analytics.

## Why PassForge?

Most password managers lock useful features like TOTP authenticators, security audits, or multi-device sync behind paid tiers, or require trusting a company's hosted servers with your vault. PassForge keeps everything under your own control:

- **Your data stays yours:** Logins, notes, cards, identities, file attachments, and password history stay on your phone and are encrypted before touching storage or Git.
- **Sync anywhere with Git:** Point the app at any private Git repository (GitHub, GitLab, Gitea, or self-hosted) to back up and sync encrypted snapshots across devices.
- **Native Android experience:** Built with Kotlin and Jetpack Compose, with system Autofill, Android passkeys, biometric/PIN lock, and clipboard auto-clear.

## What You Can Store & Do

- **Vault items:** Logins with built-in 2FA TOTP codes, email aliases, credit cards, secure notes, identities, Wi-Fi networks (with scannable QR codes), SSH keys, encrypted attachments, and custom entries.
- **Organization:** Multiple vaults, folders, pinned favorites, search, item revision history, and trash recovery.
- **Generators & security checks:** Random password, passphrase, username/alias, and SSH key generators, alongside weak/reused password, missing 2FA, and optional breach checks.
- **Easy migration:** Auto-detects and imports exports from Proton Pass, Bitwarden, 1Password, KeePass, Chrome, Firefox, Safari/Apple Passwords, LastPass, Dashlane, and Keeper, plus encrypted PassForge backups, JSON, and CSV.

## Download & Usage

- **Download APK:** Grab the latest signed release from [Releases](https://github.com/Argon360/passforge-android/releases/latest).
- **Documentation & Reports Hub:** See [`docs/`](docs/README.md) for the full documentation set:
  - [User Manual](docs/USER_MANUAL.md) (also mirrored in [USER_MANUAL.md](USER_MANUAL.md))
  - [Architecture & Security Design](docs/ARCHITECTURE.md)
  - [Version Log](docs/VERSION_LOG.md) & [CHANGELOG.md](CHANGELOG.md)
  - [Bug Audit & Hardening Report](docs/BUG_AUDIT_REPORT.md)
  - [Test & Lint Verification Report](docs/TEST_AND_LINT_REPORT.md)

## Building from Source

The repository is organized into three Gradle modules: `:core` (cryptography, models, generators, sync, import/export), `:cli` (JVM companion CLI), and `:app` (Android UI, storage, autofill, and credential provider).

```bash
./gradlew :core:test :cli:test :app:testDebugUnitTest
./gradlew :app:lintDebug :app:assembleDebug
```
