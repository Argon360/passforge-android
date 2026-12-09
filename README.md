# PassForge Android

Open-source, offline-first password manager for Android written in Kotlin and Jetpack Compose. All vaults, folders, items, password history, and file attachments are encrypted locally with AES-256-GCM before hitting disk or syncing to your own private Git repository.

No accounts, analytics, telemetry, or paywalls. Every feature is unlocked locally.

## Features
- **Zero-Knowledge Encryption (`:core`):** Argon2id master key derivation (`MasterKey -> RootKey -> VaultKey -> FolderKey / ItemKey -> FileKey`), AES-256-GCM encryption with domain-separated AAD tags, and chunked attachment encryption (`FileDataV2`).
- **8 Item Categories:** Logins (with built-in TOTP 2FA authenticator), Email Aliases, Credit Cards, Secure Notes, Identities, Wi-Fi Networks (with scannable Wi-Fi QR codes), SSH Keys (on-device Ed25519 generation), and Custom Items with custom/hidden fields.
- **Organization & Recovery:** Multiple vaults, folders, pinned items, search & category filters, revision history (up to 25 revisions per item), and soft-delete Trash.
- **Generators:** Random password, memorable passphrase, username/alias, and Ed25519 SSH key generators with encrypted 14-day history.
- **Security Center:** Weak password detection, password reuse alerts, missing 2FA tracking, per-item exclusions, and optional k-anonymity HIBP breach checks (`api.pwnedpasswords.com`, only the first 5 SHA-1 hex characters are ever sent).
- **Android Integration:** System `AutofillService` with autosave prompt, Android 14+ `CredentialProviderService` (ECDSA P-256 passkeys), Biometric / PIN / Master Password + Extra Password lock, `FLAG_SECURE` screenshot blocking, and auto-clearing sensitive clipboard entries.
- **Private Git Sync & Backups:** Encrypted Git sync over HTTPS + PAT (`manifest.json`, `vaults/*.enc.json`, `folders/*.enc.json`, `items/*.enc.json`, `attachments/*/*.enc`), plus CSV and encrypted `.passforge.enc.json` import/export.

## Download APK
Signed release APKs and `.sha256` checksums are published as versioned [Releases](https://github.com/Argon360/passforge-android/releases) on every version update to `main` and every `v*` release tag:

- **Latest Release APK:** https://github.com/Argon360/passforge-android/releases/latest
- **All Releases:** https://github.com/Argon360/passforge-android/releases
- **CI Build Artifacts:** https://github.com/Argon360/passforge-android/actions
- **Release Notes:** See [CHANGELOG.md](CHANGELOG.md)
- **Usage Guide:** See [USER_MANUAL.md](USER_MANUAL.md)

## Private Git Vault Sync
1. Create an empty **private** repository on GitHub, GitLab, Gitea, or self-hosted Git, plus a Personal Access Token with read/write repo access.
2. Open **Settings -> Private Git Encrypted Sync**, enter the HTTPS URL, branch, username, and PAT, then tap **Save Config**.
3. Tap **Push to Repo** in Settings or the cloud upload button in the **Vaults** top bar to commit and push encrypted envelopes.

Only ciphertext files leave your device; your vault passwords and keys never touch the Git remote.

## Build & Test
```bash
./gradlew :core:test
./gradlew :app:assembleDebug
```

To build a release-signed APK locally, export `PASSFORGE_KEYSTORE_PATH`, `PASSFORGE_KEYSTORE_PASSWORD`, `PASSFORGE_KEY_ALIAS`, and `PASSFORGE_KEY_PASSWORD`, then run:

```bash
./gradlew :app:assembleRelease
```
