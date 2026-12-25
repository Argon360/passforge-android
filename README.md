# Tesseract

**Your passwords. Your devices. Your cloud. Zero subscriptions.**

Tesseract *(formerly PassForge)* is an open-source, offline-first password manager for Android — paired with a companion desktop CLI — built for people who want every premium security feature without trusting a company's hosted servers or paying a monthly fee.

No Tesseract servers. No accounts. No analytics or trackers. No automatic cloud backup behind your back.

---

## Why Tesseract Stands Out

Most password managers lock 2FA authenticators, email aliases, watchtower checks, or multi-device sync behind paid plans — and still keep your vault on their infrastructure. Tesseract puts all of it in your hands:

- **Your own private Git repo is your cloud** — Back up and sync your encrypted vault across devices using GitHub, GitLab, Gitea, or any self-hosted Git repository (with optional automatic sync on changes and unlock). Edited the same item offline on two devices? A built-in **conflict resolver** lets you review both versions and choose **Keep Local**, **Keep Remote**, or **Keep Both**.
- **Built-in email alias relays** — Provision, manage, pause, and reactivate real forwarding aliases directly inside your vault with native integrations for **SimpleLogin**, **addy.io (AnonAddy)**, and **Cloudflare Email Routing** — or keep local placeholder aliases when working offline.
- **Built-in 2FA authenticator & QR scanner** — Use the dedicated **2FA Codes** view with live countdown timers and one-tap copy, scan standard `otpauth://` QR codes, or scan **Google Authenticator** migration QR codes and pick the account to save straight into a login.
- **Tesseract Theme Studio & Liquid Glass design** — Default **Tesseract** theme inspired by a cosmic ice-blue hypercube (animated 4D wireframe backdrop, Space Stone energy core, faceted crystalline glass rims, custom cube launcher icon, and glacial light mode), plus three UI styles (**Liquid Glass**, **Android 18**, and **Clean**), seven color themes (including wallpaper-reactive **Material Hue 3** on Android 12+), Dark/Light/System modes, and optional installed app icon badges.
- **In-app Git updates** — Check for updates right inside **Settings → App Updates**, optionally trigger a fresh **GitHub Actions** build from `main`, download the latest APK built from Git, verify its **SHA-256 checksum**, and install it as an in-place update.
- **One-time passphrase item sharing** — Share a single vault entry (`.passforge.enc.json`) protected with its own passphrase, without exposing the rest of your vault.
- **Companion desktop CLI** — Access the exact same encrypted vault from your terminal: list items, pull logins and live 2FA codes, generate passwords or passphrases, run Watchtower reports, and sync with your private Git repo.
- **Frictionless paste-to-import** — Migrate by choosing a backup file *or* pasting exported text straight into the app without saving temporary files to disk.

---

## Everything You Can Store & Organize

Tesseract covers **8 item categories** in one searchable, encrypted vault:

| Category | What's Included |
| --- | --- |
| **Logins** | Emails, usernames, passwords, websites, Android app links, live 2FA codes (SHA-1/256/512, custom digits & periods), and passkeys |
| **Email Aliases** | Alias address, forwarding target, domain, active/paused status, and relay linking |
| **Credit Cards** | Brand, cardholder name, number, expiration tracking, CVV, and PIN |
| **Secure Notes** | Encrypted free-form notes with custom fields |
| **Identities** | Personal, address, contact, ID/passport/SSN, and work details ready for autofill |
| **Wi-Fi Networks** | Network credentials plus instant scannable **Wi-Fi QR codes** (special characters handled properly) |
| **SSH Keys** | Generate and store `Ed25519`, `RSA-2048`, or `RSA-4096` keypairs with SHA-256 fingerprints |
| **Custom Entries** | Build arbitrary entries with text, hidden secret, TOTP, and date fields |

Plus:
- **Encrypted file attachments** (up to 25 MiB) with **in-memory previews** for common images and text/config files (`png`, `jpg`, `jpeg`, `webp`, `txt`, `json`, `csv`, `pem`, `pub`, `md`, `log`).
- **Multi-vault organization** with folders, `#tag` chips, pinned favorites, sorting (*Newest*, *A–Z*, *Recently used*), and trash recovery (with your primary vault protected from accidental deletion).
- **Revision history** saving up to 25 prior snapshots per item (including tags) so edits can always be rolled back.
- **Long-press batch actions** to multi-select items and move or trash them in one step.

---

## Autofill, Passkeys & Daily Convenience

- **Smart System Autofill:** Fills logins (including two-step sign-in flows), credit cards, and identities across apps and browsers with inline keyboard suggestions (Android 11+), fill dialogs (Android 13+), autosave prompts, and optional automatic copying of 2FA codes during autofill.
- **Lookalike-domain protection:** Only suggests credentials for matching sites and apps — helping guard against spoofed lookalike domains and skipping search/address bars.
- **Passkeys & Passwords (Android 14+):** Register, store, and sign in with passkeys alongside saved passwords through Android's Credential Manager.
- **Generators with Encrypted History:** Generate random passwords (8–64 characters), memorable passphrases (3–12 words with 7 separator styles), usernames, email aliases, and SSH keys — keeping up to 50 recent generated passwords in encrypted **14-day history** synced with your vault.
- **Search Everything:** Filter instantly across titles, emails, usernames, websites, app package names, `#tags`, forwarding addresses, Wi-Fi SSIDs, notes, SSH keys, and custom fields.
- **Launcher Shortcuts & Quick Settings Tile:** Long-press the app icon to jump straight to *New Login*, *Generate Password*, *2FA Codes*, or *Lock Vault* — or drop the Tesseract tile into Quick Settings to lock or open your vault in one tap.

---

## Security & Privacy, On Your Terms

- **Security Center & Watchtower:** Automatically flags weak, vulnerable, reused, stale (> 180 days), and missing-2FA logins (recognizing either 2FA codes or passkeys), alerts on **expiring or expired credit cards** (within 60 days) and **upcoming custom dates** (within 30 days), and supports per-item alert exclusions.
- **Optional Breach Checks:** Check your saved passwords against known data breaches on demand using a privacy-preserving lookup — your actual passwords never leave your device.
- **Flexible App Lock:** Choose biometrics/device credential, PIN, master password, or an optional extra password, with configurable auto-lock timeouts and progressive cooldowns after repeated failed attempts.
- **Per-Item Re-Authentication:** Lock down individual high-value entries so revealing, copying, or viewing their 2FA preview requires an extra verification prompt.
- **Real-World Device Protection:** Android cloud auto-backup is disabled for the app, screenshots and recents previews can be blocked across the entire app (including autofill, passkey, and QR scanner screens), an optional privacy cover hides your vault in the app switcher, copied secrets are marked sensitive for Android 13+ clipboard privacy and auto-clear on a timer, and an optional wipe rule erases local vault data after repeated failed unlock attempts.

---

## Easy Migration & Portable Backups

Tesseract auto-detects and imports from:

- **Password managers:** Proton Pass (`JSON` / `ZIP`), Bitwarden (`JSON` / `CSV`), 1Password (`.1pux` / `.1pif` / `CSV`), KeePass (`XML` / `CSV` export), LastPass, Dashlane, and Keeper
- **Browsers & OS vaults:** Chrome, Edge, Brave, Firefox, and Safari / Apple Passwords
- **Tesseract / PassForge formats:** Encrypted `.passforge.enc.json` backups, plain `JSON` backups, `CSV`, and direct pasted text

Export anytime to encrypted backups, JSON, or CSV — your data is never locked in.

---

## Get Tesseract

- **Download APK (Android 8.1+):** Get the latest signed release with SHA-256 checksums from [GitHub Releases](https://github.com/Argon360/tesseract/releases/latest) (or update in-place via **Settings → App Updates**).
- **User Manual:** Walkthroughs for setup, Chrome autofill, passkeys, Watchtower, Git sync, backups, and the companion CLI are in [docs/USER_MANUAL.md](docs/USER_MANUAL.md) (mirrored at [USER_MANUAL.md](USER_MANUAL.md)).
- **Want to know how it works under the hood?** Browse the full [Documentation Hub](docs/README.md):
  - [Architecture & Security Design](docs/ARCHITECTURE.md)
  - [Version Log](docs/VERSION_LOG.md) & [CHANGELOG.md](CHANGELOG.md)
  - [Bug Audit & Hardening Report](docs/BUG_AUDIT_REPORT.md)
  - [Test & Lint Verification Report](docs/TEST_AND_LINT_REPORT.md)
