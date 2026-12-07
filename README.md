# PassForge Android

A zero-knowledge, paywall-free native Android password manager modeled on Proton Pass's cryptographic hierarchy and feature architecture, with encrypted private Git repository sync.

## Architecture
- `:core` — Pure-Kotlin cryptographic engine (`AES/GCM/NoPadding` with domain-separated AAD tags, Argon2id key derivation, hierarchical Root → Vault → Folder → Item → File keys, chunked file attachment encryption), domain models (all 8 item types), RFC 6238 TOTP engine, password/passphrase/username/alias/SSH key generators, Security Center analyzer (entropy scoring, reuse detection, missing 2FA, k-anonymity HIBP check), CSV & encrypted `.passforge.enc` import/export, and JGit encrypted vault sync (`manifest.json`, `vaults/*.enc.json`, `folders/*.enc.json`, `items/*.enc.json`, `attachments/*/*.enc`).
- `:app` — Jetpack Compose Material 3 UI, encrypted SQLite storage, Android Keystore hardware key wrapping, Biometric/PIN/Master Password/Extra Password app lock, `FLAG_SECURE` screenshot protection, Android `AutofillService` (inline & popup + autosave), Android 14+ `CredentialProviderService` (ECDSA P-256 passkeys), and auto-clearing clipboard.

## Download APK
Signed release APKs are built and verified automatically via GitHub Actions on every code update to `main` and every `v*` tag:
- **Latest & Tagged Releases:** https://github.com/Argon360/passforge-android/releases
- **Workflow Artifacts:** https://github.com/Argon360/passforge-android/actions

## Build & Test
```bash
./gradlew :core:test
./gradlew :app:assembleDebug
```
For a signed release APK, set `PASSFORGE_KEYSTORE_PATH`, `PASSFORGE_KEYSTORE_PASSWORD`, `PASSFORGE_KEY_ALIAS`, and `PASSFORGE_KEY_PASSWORD` and run:
```bash
./gradlew :app:assembleRelease
```

## Private Git Vault Sync
In **Settings → Private Git Encrypted Sync**, point PassForge to any private Git repository over HTTPS with a Personal Access Token (PAT). Every vault, folder, item, attachment chunk, and password history record is encrypted with AES-256-GCM before being written to the local sync working tree or pushed to the remote.
