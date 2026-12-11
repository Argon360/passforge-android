# PassForge User Manual

PassForge is an open-source, offline-first password manager for Android (plus a companion desktop JVM CLI) using client-side Argon2id + AES-256-GCM encryption and optional encrypted sync over a private Git repository.

---

## 1. First-Time Setup & Unlocking

### Option A: Create a New Encrypted Vault
1. Stay on the **Create New** tab.
2. Enter a **Primary Vault Name** (defaults to `Personal`).
3. Enter a **Master Password** (minimum `8` characters; a live strength bar shows `Vulnerable`, `Weak`, or `Strong`).
4. Confirm the password and tap **Create Encrypted Vault**.
   - PassForge derives a 256-bit Master Key via **Argon2id**, wraps a random 256-bit Root Key with domain-separated `AES-256-GCM`, and initializes the encrypted local SQLite database.

### Option B: Restore from a Private Git Repository
1. Tap the **Restore Git** tab.
2. Enter your **Private Git Repo HTTPS URL**, **Branch** (`main`), **Username** (`git`), and **Personal Access Token (PAT)**.
3. Enter your **Vault Master Password** and tap **Restore from Private Git**.
4. PassForge clones the encrypted repository, verifies your password against `manifest.json`, and loads vaults, folders, items, attachments, and password history onto the device.

### Unlocking an Existing Vault
- Depending on your **Settings → Security & App Lock** configuration, unlock with **Biometrics / Device Credential**, **PIN Code**, **Master Password** (plus optional **Extra Password**), or **None**.
- Progressive backoff throttles repeated failed unlock attempts (`10s` after 3 tries, `30s` after 5, `60s` after 8). If **Wipe Local Vault on Failed Unlocks** is enabled, reaching the threshold erases all local encrypted vault data and sealed keys.

---

## 2. Vaults, Folders, Batch Actions & Sync Conflicts (`Vaults` Tab)

### Drawer Navigation (`☰`)
- **All Vaults:** View active items across all vaults.
- **Create Vault (`+`):** Add separate vaults (e.g., *Personal*, *Work*).
- **Delete Vault:** Remove non-primary vaults (the primary vault cannot be deleted).
- **Create / Delete Folder:** Organize items into folders inside any vault. Deleting a folder moves its items back to the vault root.
- **Trash:** View soft-deleted items, restore them, delete them forever, or tap **Empty** in the top bar.

### Search, Filters, Live 2FA & Sorting
- **Search Bar:** Filters live across titles, notes, `#tags`, emails, usernames, websites, package names, alias targets, SSIDs, SSH keys, and custom fields.
- **Filter Strip:** Switch between **All**, **2FA Codes** (standalone live authenticator view with 30s countdowns and 1-tap OTP copy), or any item category (`Login`, `Alias`, `CreditCard`, `Note`, `Identity`, `WifiNetwork`, `SshKey`, `Custom`).
- **Tag Chips (`#tag`):** Filter items by any tag assigned in the item editor.
- **Sort (`⇅`):** Sort by **Newest first**, **A–Z**, or **Recently used**.
- **Long-Press Multi-Select:** Long-press any item row to enter selection mode, then use **Select All**, **Move Selected** (to another vault/folder), or **Trash Selected** in the top bar.
- **Top Bar Actions:**
  - **Cloud Upload (Push to Private Repo):** Immediately merges and pushes encrypted vault changes to your configured private Git repository.
  - **Lock (`🔒`):** Wipes decrypted keys from memory and locks PassForge.
- **System Shortcuts & Quick Tile:** Long-press the PassForge launcher icon for shortcuts (*New Login*, *Generate Password*, *2FA Codes*, *Lock Vault*), or add the PassForge tile to Android Quick Settings for 1-tap vault locking/opening.

### Sync Conflict Resolution
If two devices edit the same item offline before syncing, Vaults displays a red conflict banner. Tap it to inspect local vs. remote timestamps/titles and choose **Keep Local Version**, **Keep Remote Version**, or **Keep Both Copies**.

---

## 3. All 8 Item Categories & Detail Tools

Tap **`+`** on the Vaults screen to create:

1. **Login:** Email, username, password (with inline generator buttons `✨`), 2FA Secret / `otpauth://` URI (with camera **Scan 2FA QR** supporting standard `otpauth://` and multi-account Google Authenticator `otpauth-migration://` QR codes), Websites (one per line), and Android Package Names (comma-separated).
   - **Live 2FA Card & Passkeys:** Displays live OTP codes on the detail screen and lets you tap **Generate Passkey** to store an ECDSA P-256 keypair inside the item.
2. **Alias:** Alias domain, generated/custom alias email, forwarding target, active status, and optional remote relay linking (**SimpleLogin**, **addy.io**, **Cloudflare Email Routing**) with live Pause/Activate toggling.
3. **CreditCard:** Brand (`Visa`, `Mastercard`, `AmericanExpress`, `Discover`, `Other`), cardholder name, card number, expiration (`MM/YY` or `YYYY-MM`), CVV, and PIN.
4. **Note:** Encrypted free-form note plus custom fields.
5. **Identity:** Personal, Address, Contact (SSN, Passport, License, Website), and Work details.
6. **WifiNetwork:** SSID, Security (`WPA3`, `WPA2`, `WPA`, `WEP`, `Open`), password, hidden flag, and scannable **Show Wi-Fi QR Code**.
7. **SshKey:** Generate or store `Ed25519`, `Rsa2048`, or `Rsa4096` keypairs with OpenSSH public key, PEM private key, `SHA256:` fingerprint, and optional passphrase.
8. **Custom:** Build arbitrary entries with unlimited custom fields.

### Item Detail Features
- **Custom Fields:** Add `+Text`, `+Hidden`, `+Totp`, or `+Date` custom fields on non-Identity editors.
- **Require Authentication Prompt:** Per-item toggle prompting device biometric/credential verification before revealing or copying that item (also hides its secret from quick-copy and live 2FA previews in the list).
- **Encrypted Attachments:** Attach files up to `25 MiB` encrypted into `1 MiB` AES-256-GCM chunks (`FileKey` + `FileDataV2`). Use **Preview** for in-memory image/text viewing or **Open** to decrypt to app cache for viewing/sharing.
- **Revision History:** Every edit snapshots up to `25` prior versions (including tags); restore any revision from **History (N)**.
- **Share Encrypted Item (`.passforge.enc.json`):** Protect a single item with a one-time passphrase and share it cleanly without exposing your vault.
- **Monitor Checks:** Exclude individual Logins from Weak, Reused, Missing 2FA, or Compromised Password alerts.

---

## 4. Security Center & Watchtower (`Security` Tab)

- **Compromised Passwords (HIBP):** Runs a k-anonymity check against `api.pwnedpasswords.com/range/<5-char-SHA1-prefix>` (only the first 5 hex characters leave your device).
- **Vulnerable & Weak Passwords:** Flags short passwords (`< 8` chars), common passwords, low entropy (`< 60` bits), and ascending/descending sequences.
- **Reused Passwords:** Groups active logins sharing the exact same password.
- **Missing 2FA:** Lists active logins lacking both a TOTP secret and a Passkey.
- **Watchtower Alerts:**
  - **Expiring & Expired Cards:** Cards expiring within `60` days or already expired (`MM/YY`, `MM/YYYY`, or `YYYY-MM`).
  - **Upcoming Dates & Tokens:** `+Date` custom fields due within `30` days or overdue.
  - **Stale Passwords:** Active login passwords unchanged for more than `180` days.

---

## 5. Generators (`Generate` Tab)

- **Password:** Random passwords (`8`–`64` characters with uppercase, numbers, symbols) or Memorable Passphrases (`3`–`12` words, capitalization, numbers, and Hyphen, Space, Period, Comma, Underscore, Numbers, or Numbers & Symbols separators). Copying saves the password to encrypted **14-day History**.
- **User / Alias:** Random `adjective.nounNN` usernames plus local or remote relay-provisioned email aliases.
- **SSH Key:** Generate standalone `Ed25519`, `Rsa2048`, or `Rsa4096` keypairs and copy public/private keys separately.
- **History:** View, copy, or clear passwords stored in encrypted 14-day history.

---

## 6. Settings Reference (`Settings` Tab)

### Security & App Lock
- Choose **None**, **Master Password**, **PIN Code**, or **Biometric**.
- Configure **Auto-Lock Timeout** (`Immediate`, `1 min`, `5 min`, `1 hr`), **Set/Change PIN**, **Extra Password**, **Change Master Password**, **Allow Screenshots & Recents Preview** (`Off` enforces `FLAG_SECURE`), **Hide Screen in App Switcher**, and **Wipe Local Vault on Failed Unlocks** (`Off`, `5`, `10`, `20`).

### Autofill & Clipboard
- **Set PassForge as Android Autofill Service:** Select **PassForge** in Android System Settings. A live status banner updates on return to confirm activation.
- **Google Chrome Users:** Open **Chrome → Settings → Autofill services**, select **Autofill using another service**, and restart Chrome so third-party password managers can display suggestions in Chrome.
- **Enable PassForge for Passkeys & Passwords (Android 14+):** Enable PassForge under system Credential Manager provider settings.
- Toggle **Autosave prompt on login**, **Auto-copy 2FA code on autofill**, and **Clear Clipboard Automatically** (`Never`, `1 min`, `3 min`).

### Private Git Encrypted Sync
- Enter your private Git HTTPS URL, branch, username, and PAT, tap **Save Config** or **Push to Repo**, and optionally enable **Auto-sync on vault changes & unlock**.

### Import & Export Backups
- **Import Passwords / Vault:** Auto-detects PassForge (`.enc.json`, `.json`), Proton Pass (`.zip`, `.json`), Bitwarden (`.json`, `.csv`), 1Password (`.1pux`, `.1pif`, `.csv`), KeePass (`.xml`, `.csv`), Chrome/Edge/Brave/Firefox, Apple Passwords, LastPass, Dashlane, and Keeper.
- **Paste Backup / CSV / JSON Text:** Paste exported CSV, JSON, or XML text directly in memory without touching disk.
- **Export Enc / Export JSON / Export CSV:** Save encrypted backups, portable JSON archives, or CSV logins via Android's document saver.

### Appearance & Themes & Email Alias Relay
- **Theme Studio:** Switch **UI Style** (`Liquid Glass`, `Android 18`, `Clean`), **Brightness** (`System`, `Dark`, `Light`), **Color Theme** (`Aurora Violet`, `Material Hue 3`, `Cobalt Ice`, `Emerald Jade`, `Crimson Ember`, `Obsidian Slate`), and **Show Installed App Icons**.
- **Email Alias Relay:** Set your default local alias domain or configure **SimpleLogin**, **addy.io**, or **Cloudflare Email Routing** tokens and run **Test Relay**.

---

## 7. Companion CLI (`:cli`)

Run the JVM companion CLI (using `PASSFORGE_DIR` to point to a synced vault directory and optionally `PASSFORGE_MASTER_PASSWORD`):

```text
Commands:
  init                    Initialize local encrypted vault
  list                    List unlocked vault items
  get <title>             Show login secret & 2FA code
  totp <title>            Show current TOTP code
  generate [--passphrase] Generate random password or passphrase
  watchtower              Inspect security & expiry report
  sync --remote <url> [--branch main] [--user git] [--token PAT]
```
