# Changelog

All notable changes to PassForge Android are documented in this file.

## [1.0.10] - 2026-12-11

### Fixed
- **Android API Compatibility & Lint Cleanliness (`minSdk = 27`):** Guarded Android 9/11/13/14 autofill, inline-suggestion, fill-dialog icon, Credential Manager manifest components, and Quick Settings tile `startActivityAndCollapse` calls by OS API level, eliminating potential `NoSuchMethodError` crashes on Android 8.1–13 devices.
- **Screen Privacy & Zero Plaintext Leaks:** Applied `FLAG_SECURE` consistently across `AutofillPickerActivity`, `AutoSaveActivity`, `PasskeyProviderActivity`, and `QrScannerActivity`, and removed temporary cache-file creation during pasted-backup import.
- **Quick Tile, Clipboard & Auto-Lock Polish:** Fixed the Quick Settings tile lock state race condition, cancelled stale clipboard auto-clear alarms when copying non-sensitive values or using "Never", suppressed auto-lock while scanning 2FA QR codes, and fixed the `Auto-lock Immediate` label on the Settings hub.
- **QR Scanner, Parsers & Revision Fidelity:** Fixed CameraX `rowStride` alignment when scanning 2FA QR codes, fixed unescaped `+` Base64 decoding in Google Authenticator migration URIs, added `YYYY-MM` card expiration parsing in Security Watchtower, added standalone `\r` line-ending & zipped UTF-16 support to CSV import, preserved imported Identity subfields on edit, and preserved tags across item revisions and restores.

## [1.0.9] - 2026-12-11

### Fixed
- **Android 13–15 Autofill Popups & Inline Suggestions:** Added Fill Dialog presentations (`FLAG_SUPPORTS_FILL_DIALOG` with `setFillDialogTriggerIds` + `setDialogPresentation`), wildcard `Field.Builder.setFilter` patterns so suggestions remain visible when fields contain pre-filled/typed text, `PendingIntent.FLAG_IMMUTABLE` compatibility, strict `maxSuggestionCount` & `inlinePresentationSpecs` slot tracking with app icons/content descriptions, and reliable manual long-press (`FLAG_MANUAL_REQUEST`) + browser focused-field fallbacks.
- **2-Step & Unlabeled Login Field Detection:** Expanded `AutofillStructureParser` to match two-step login pages (such as Google `identifierId` / `"account"` / `"identifier"` / `"passwd"` / `"pwd"` / `"passcode"`), `placeholder` / `aria-label` HTML attributes, and unpaired text + password node sequences in apps and WebViews.
- **Autofill Picker & Live Status Feedback:** Sorted matching logins to the top of `AutofillPickerActivity`, added live `AutofillManager.hasEnabledAutofillServices()` status refresh on resume in **Settings -> Autofill & Clipboard**, and documented the Chrome *"Autofill using another service"* toggle.

## [1.0.8] - 2026-12-10

### Added
- **2FA QR Camera Scanner & Google Authenticator Import:** Scan `otpauth://` and multi-account `otpauth-migration://` QR codes directly when adding or editing logins using CameraX + ZXing.
- **Standalone Authenticator View & App Shortcuts:** Filter Vaults to live **2FA Codes** with 30s countdowns and 1-tap OTP copy, plus Android launcher shortcuts (`New Login`, `Generate Password`, `2FA Codes`, `Lock Vault`) and a Quick Settings tile.
- **Identity & Enhanced Card Autofill:** Extended `PassForgeAutofillService` with Identity fields (`personName`, `email`, `phone`, `address`, `city`, `postal`) and separate cardholder / month / year fields alongside inline keyboard suggestions.
- **Security Watchtower, Tags & Per-Item Re-Prompt:** Added Watchtower checks for expiring/expired cards, upcoming custom dates/tokens, and stale passwords (>180 days), tag filtering + comma-separated item tags, installed Android app icon badges, background app-switcher privacy cover, configurable failed-unlock wipe limits, and per-item biometric/PIN re-prompt protection.
- **Long-Press Batch Actions, In-Memory Attachment Preview & Sync Conflict Resolver:** Added multi-select move/trash toolbar in Vaults, single-item encrypted `.passforge.enc.json` sharing, in-memory image/text attachment previewing, and side-by-side Git conflict resolution (`Keep Local`, `Keep Remote`, `Keep Both`).
- **Desktop Companion CLI (`:cli`):** Added pure-JVM companion CLI sharing `:core` encryption, TOTP, Watchtower, and Git remote sync.

## [1.0.7] - 2026-12-10

### Changed
- **Native Grouped Settings Navigation:** Redesigned Settings into clean grouped preference rows (`Security & App Lock`, `Autofill & Clipboard`, `Private Git Encrypted Sync`, `Import & Export Backups`, `Appearance & Themes`, `Email Alias Relay`) with dedicated drill-down sub-pages, system back navigation, segmented controls, and a live Appearance preview card.
- **Subtle Visual Restraint:** Toned down card rim strokes and drop shadows so Liquid Glass, Android 18, and Clean styles stay balanced across screens.

## [1.0.6] - 2026-12-10

### Added
- **Theme Studio in Settings:** Choose **UI Style** (`Liquid Glass`, `Android 18` Material Expressive, or `Clean`), **Color Theme** (`Aurora Violet`, `Material Hue 3` dynamic wallpaper colors, `Cobalt Ice`, `Emerald Jade`, `Crimson Ember`, `Obsidian Slate`), and **Brightness** (`Dark`, `Light`, `System`).
- **Paste Backup / CSV / JSON Import:** Added a direct paste-import option alongside the system file picker in Settings.

### Fixed
- **Dark-on-Dark Text Contrast:** Fixed `LocalContentColor` defaulting to black inside transparent `Scaffold` containers by setting explicit foreground content colors in `PassForgeTheme`, every screen `Scaffold`, drawers, sheets, and `OutlinedTextField` colors.
- **Import & Export Launchers:** Upgraded `androidx.fragment:fragment-ktx` to `1.8.6` to fix `Can only use lower 16 bits for requestCode` failures when launching Import/Export document pickers or file attachment pickers from `FragmentActivity`, preserved active tab state across external picker launches (`rememberSaveable`), surfaced import/export results immediately inline inside the Import card and via non-blocking top Snackbar banners, and added UTF-16 LE/BE BOM decoding support.
- **Responsive Chip Wrapping:** Switched chip strips (`App Lock`, `Auto-lock`, `Clipboard`, `Theme Studio`, and Item Editor `Custom Fields`) to `FlowRow` so buttons and chips never clip or wrap awkwardly on compact screens.

## [1.0.5] - 2026-12-10

### Changed
- **Liquid Glass UI Redesign:** Overhauled the interface across Obsidian Dark Glass and Frosted Light Crystal modes using an animated aurora mesh backdrop, frosted blur glass cards with specular rim highlights (`Haze 1.6.10`), transparent top bars, frosted search & category pills, glowing category icon orbs, and a floating spring-animated capsule navigation dock.

## [1.0.4] - 2026-12-09

### Security & Stability
- **Strict Domain Matching:** Replaced substring website matching with exact/subdomain host matching (`DomainMatcher`) across Autofill and Passkeys so spoofed lookalike domains (e.g., `evil-chase.com` or `chase.com.attacker.org`) cannot trigger credential suggestions.
- **Credential Manager Origin Validation:** Restricted `PassForgeCredentialService.extractHost` to HTTP/HTTPS origins so `android:apk-key-hash:...` calling origins cannot resolve as bogus hostnames, and aligned in-app passkey generation to Base64URL 32-byte IDs.
- **Repository Concurrency & Bounds:** Added a repository state mutex across key maps, vault CRUD, import batches, and background Git sync, enforced a 25 MiB attachment size ceiling before loading bytes into memory, and triggered background auto-sync on master password changes and generator history updates.
- **Null-Safe Import & WebAuthn Parsing:** Hardened Bitwarden, Proton Pass, 1Password, Email Alias Relay, and WebAuthn JSON parsers against `JsonNull` values, rejected headerless 1-column text files in CSV auto-detection, and prevented `Int` overflow on high-digit TOTP codes and spaces in `otpauth://` URIs.
- **Breach Check & Autofill Guards:** Stopped hiding offline/HTTP errors behind `0 compromised` results in Security Center breach checks, deduplicated repeated password queries, skipped empty autofill `onSaveRequest` prompts, and added session timeout checks to Autofill/Passkey picker activities.

### Fixed
- **Vault Search:** Indexed websites, usernames, forwarding targets, Wi-Fi SSIDs, and custom fields in the main vault search bar.
- **Wi-Fi QR Codes:** Escaped special `\` `;` `,` `"` `:` characters in `WIFI:` QR payloads so router passwords with punctuation scan properly.
- **Security Analyzer & Dialogs:** Added descending character sequence detection (e.g., `87654321`) and inline validation messages inside Settings modal dialogs.

## [1.0.3] - 2026-12-09

### Added
- **Email Alias Forwarding Relays:** Direct API integration for **SimpleLogin**, **addy.io (AnonAddy)**, and **Cloudflare Email Routing** (tokens sealed in Android Keystore), with remote alias provisioning and Pause/Activate toggling. Added clear local-only warnings when no relay is configured.
- **Background Auto-Sync:** Configurable **Auto-sync on vault changes & unlock** toggle in Settings with a 2-second debounced background worker and mutex protection around Git operations.
- **Android 14+ Credential Manager Passkeys & Passwords:** Full `PassForgeCredentialService` + `PasskeyProviderActivity` implementation with RFC 8152 COSE ES256 / WebAuthn Level 2 `attestationObject` registration, assertion signing with `signCount` tracking, unlock-on-demand action, and Password credential retrieval.
- Added Settings shortcut to open Android **Passwords, passkeys & accounts** settings.

### Fixed
- **Autofill:** Fixed Android 13–15 `setAuthentication` `Presentations` builder usage, added `SaveInfo.FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE` for Chrome/SPA autosave prompts, prevented premature TOTP clipboard copying during dataset generation in `onFillRequest`, guarded empty field selections in `AutofillPickerActivity`, tightened credit card expiry matching, and added cold-start initialization support.
- **Biometrics:** Caught Android Keystore / `BiometricPrompt` setup errors cleanly instead of throwing uncaught exceptions.

### Changed
- Enabled R8 code shrinking and resource shrinking for release builds with dedicated ProGuard keep rules (`app/proguard-rules.pro`).

## [1.0.2] - 2026-12-09

### Added
- Unified **Import Passwords / Vault** picker supporting PassForge (`.enc.json`, `.json`), Proton Pass (`.zip`, `.json`), Bitwarden (`.json`, `.csv`), 1Password (`.1pux`, `.1pif`, `.csv`), KeePass (`.xml`, `.csv`), Chrome/Edge/Brave/Firefox/Safari/Apple Passwords, LastPass, Dashlane, and Keeper exports.
- Direct **Export JSON** option alongside **Export Enc** and **Export CSV**.
- Semicolon/tab/comma delimiter auto-detection and UTF-8 BOM handling for international CSV exports.

### Fixed
- Fixed import/export crashes caused by running Argon2id encryption and ContentResolver file I/O on the main UI thread.
- Prevented auto-lock from locking the vault and dropping state when returning from Android's document picker.
- Added bounded streaming file reads (32 MiB cap), separated `text/csv` vs `application/json` `CreateDocument` MIME types, preserved `isPrimary` vault flags on restore, and switched bulk imports to single-pass batch encryption.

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
