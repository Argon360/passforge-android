# Changelog

All notable changes to PassForge Android are documented in this file.

## [1.0.1] - 2026-12-08

### Added
- Manual **Push to Private Repo** button in the Vaults top bar with inline loading state and snackbar status feedback.
- Direct **Settings** shortcut in the push snackbar when a private Git remote is not configured yet.
- Renamed the Settings sync button to **Push to Repo** for clearer one-tap sync behavior.

### Fixed
- Replaced text-based `git pull` during vault sync with clean `fetch`, branch reset, and envelope-level timestamp merging to prevent Git conflict markers inside encrypted `.enc.json` files.
- Fixed pushing to newly initialized GitHub/Git repositories that already contain a `README.md` commit.
- Fixed retry behavior when local commits exist ahead of remote and surfaced explicit remote push rejection or auth errors.

## [1.0.0] - 2026-12-07

### Added
- Client-side zero-knowledge vault engine with Argon2id key derivation and AES-256-GCM hierarchical key wrapping (`Root -> Vault -> Folder -> Item -> File`).
- Support for 8 item categories: Logins (with live RFC 6238 TOTP), Email Aliases, Credit Cards, Notes, Identities, Wi-Fi Networks (with QR code sharing), SSH Keys (Ed25519 generation), and Custom Items with hidden fields and chunked encrypted file attachments.
- Multiple vaults, nested folders, item pinning, revision history, and trash recovery.
- Offline Security Center (entropy checks, password reuse detection, missing 2FA alerts, exclusions, and optional k-anonymity HIBP password breach lookup).
- Password, passphrase, username/alias, and SSH key generators with 14-day password history.
- Android `AutofillService` with autosave prompt, Android 14+ `CredentialProviderService` for ECDSA P-256 passkeys, biometric/PIN/extra-password lock, `FLAG_SECURE` screen protection, and auto-clearing clipboard.
- CSV import/export, encrypted `.passforge.enc.json` backup/restore, and encrypted private Git repository sync.
- GitHub Actions workflow for signed release APKs and SHA-256 checksums.
