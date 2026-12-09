# PassForge Android User Manual

PassForge is an open-source, offline-first password manager for Android using client-side AES-256-GCM encryption and optional encrypted sync over a private Git repository.

---

## 1. First-Time Setup & Unlocking

When you open PassForge for the first time, the welcome screen offers two tabs:

### Option A: Create a New Encrypted Vault
1. Stay on the **Create New** tab.
2. Enter a **Primary Vault Name** (defaults to `Personal`).
3. Enter a strong **Master Password** (minimum 8 characters; a live strength bar shows `Vulnerable`, `Weak`, or `Strong`).
4. Re-enter it in **Confirm Master Password** and tap **Create Encrypted Vault**.
   - PassForge derives a 256-bit Master Key via **Argon2id**, generates a random 256-bit Root Key, and creates an AES-256-GCM encrypted SQLite database.

### Option B: Restore from a Private Git Repository
1. Tap the **Restore Git** tab.
2. Enter your **Private Git Repo HTTPS URL** (e.g., `https://github.com/you/private-vault.git`), **Branch** (`main`), **Username** (`git`), and **Personal Access Token (PAT)**.
3. Enter your **Vault Master Password** and tap **Restore from Private Git**.
4. PassForge clones the encrypted repository, verifies your password against `manifest.json`, and decrypts all vaults, folders, items, attachments, and password history onto your device.

### Unlocking an Existing Vault
Depending on your **App Lock** setting, you can unlock with:
* **Master Password** (plus **Extra Password** if enabled),
* **PIN Code** (tap **Use Master Password instead** at any time to fall back), or
* **Biometrics** (Fingerprint / Device Credential via `BiometricPrompt`).

---

## 2. Vaults, Folders & Navigation (`Vaults` Tab)

Tap the **menu icon** (`☰`) in the top-left corner to open the **Vaults & Folders** drawer:
* **All Vaults:** View active items across every vault.
* **Create Vault:** Tap **`+`** at the top of the drawer, enter a vault name, and tap **Create**.
* **Delete Vault:** Tap the trash icon next to any non-primary vault (primary vault cannot be deleted).
* **Create Folder:** Tap the folder icon next to any vault to create a folder inside it. Items can be assigned to any vault/folder when creating or editing.
* **Delete Folder:** Tap the trash icon next to a folder; items inside are moved back to the vault root before the folder is removed.
* **Trash:** View soft-deleted items, tap an item to **Restore** or **Delete Forever**, or tap **Empty** in the top bar to permanently delete all trashed items.

### Search, Filter & Sort
* **Search Bar:** Filters live across titles, notes, emails, usernames, URLs, SSIDs, and fingerprints.
* **Category Chips:** Tap **All**, **Login**, **Alias**, **CreditCard**, **Note**, **Identity**, **WifiNetwork**, **SshKey**, or **Custom** to narrow the list.
* **Sort Menu (`⇅`):** Sort by **Newest first**, **A–Z**, or **Recently used**.
* **Pinned Items:** Pin important items from their detail screen (pin icon in the top bar) so they stay at the top under **Pinned**.
* **Quick Copy:** Tap the copy icon on the right side of any item row to copy its primary secret (password, alias, card number, Wi-Fi password, or SSH public key).
* **Manual Lock (`🔒`):** Tap the lock icon in the top-right corner at any time to wipe decrypted keys from memory and lock the app.

---

## 3. Creating & Managing All 8 Item Types

Tap the floating **`+`** button on the Vaults screen and pick a category:

1. **Login:**
   * Fields: **Email**, **Username** (with inline generator button `✨`), **Password** (with inline generator button `✨`), **2FA Secret or `otpauth://` URI**, **Websites** (one per line for Autofill domain matching), and **Android Package Names** (comma-separated, e.g., `com.example.app`).
   * **Live 2FA Authenticator:** When a TOTP secret/URI is saved, the detail screen displays a live 6/8-digit code, countdown timer, and 1-tap copy.
   * **Passkeys:** On the Login detail screen, tap **Generate Passkey** to create and store an ECDSA P-256 WebAuthn keypair inside the item.
2. **Alias:**
   * Enter a **Title** and **Alias Domain**, then tap `✨` next to **Alias Email** to generate a unique email alias (e.g., `shopping.a3f9k2@yourdomain.com`), optionally record **Forward To Email**, and toggle **Alias Active**.
3. **CreditCard:**
   * Choose **Card Brand** (`Visa`, `Mastercard`, `AmericanExpress`, `Discover`, `Other`), **Cardholder Name**, **Card Number**, **MM/YY**, **CVV**, and **PIN**. Sensitive fields are masked by default with reveal (`👁`) and copy buttons.
4. **Note:**
   * Encrypted free-form **Secure Note** with optional custom fields.
5. **Identity:**
   * Structured **Personal** (Full Name, Email, Phone, Birthdate), **Address** (Street, City, State, Postal Code, Country), **Contact** (SSN, Passport), and **Work** (Company, Job Title) sections.
6. **WifiNetwork:**
   * Store **SSID**, **Security** (`WPA3`, `WPA2`, `WPA`, `WEP`, `Open`), **Wi-Fi Password**, and **Hidden SSID**.
   * On the detail screen, tap **Show Wi-Fi QR Code** to display a scannable `WIFI:` QR code so guests can join without typing the password.
7. **SshKey:**
   * Pick **Key Algorithm** (`Ed25519`, `Rsa2048`, or `Rsa4096`) and tap **Generate Keypair** to create an OpenSSH public key, PEM private key, and `SHA256:` fingerprint locally (plus optional passphrase).
8. **Custom:**
   * Build any custom secret structure using unlimited custom fields.

### Custom Fields, Attachments, Revision History & Monitor Checks
* **Custom Fields:** On any item editor (except Identity), tap **`+Text`**, **`+Hidden`**, **`+Totp`**, or **`+Date`** to add extra fields.
* **Encrypted Attachments:** On any item detail screen, tap **Attach File** to select a file from your device. It is encrypted into 1 MiB AES-256-GCM chunks with a dedicated `FileKey` and `FileDataV2` AAD tags. Tap **Open** to decrypt to app cache and view/share.
* **Revision History:** Every edit automatically snapshots the previous version (up to 25 revisions). Tap **History (N)** on an item's detail screen to inspect or **Restore** any prior revision.
* **Monitor Checks:** On Login items, tap **Monitor Checks** to exclude an item from Weak Password, Reused Password, Missing 2FA, or Compromised Password checks.

---

## 4. Security Center (`Security` Tab)

The Security Center audits all active (non-trashed) Login items:
* **Vulnerable & Weak Passwords:** Flags passwords under 8 chars, common passwords, keyboard sequences, or low entropy (`< 60` bits).
* **Reused Passwords:** Groups multiple logins sharing the exact same password.
* **Missing 2FA:** Lists logins that have neither a TOTP secret nor a Passkey configured.
* **Compromised Password Check (HIBP):** Tap **Run Compromised Password Check (HIBP)** to check logins via **k-anonymity** (`api.pwnedpasswords.com/range/<5-char-SHA1-prefix>`). Only the first 5 characters of the SHA-1 hash leave your device.
* **Excluded from Checks:** Shows items with active monitor exclusions.
* Tap any listed item to open it directly and update its password or 2FA settings.

---

## 5. Generators (`Generate` Tab)

1. **Password:**
   * Switch between **Random** (8–64 chars, uppercase, numbers, special symbols) and **Memorable Passphrase** (3–12 words, capitalization, numbers, Hyphen/Underscore/Period/Space separators).
   * Tapping **Copy** copies the password with auto-clear and saves it to encrypted **14-day History**.
2. **User / Alias:**
   * Generate random `adjective.nounNN` usernames or site-specific email aliases using your configured domain.
3. **SSH Key:**
   * Generate standalone `Ed25519`, `Rsa2048`, or `Rsa4096` keypairs with fingerprint and 1-tap public/private key copy.
4. **History:**
   * View or copy passwords generated over the past 14 days, or tap **Clear** to wipe the history.

---

## 6. Settings, Private Git Sync & System Integration (`Settings` Tab)

### Private Git Encrypted Sync
1. Create an empty **private** repository on GitHub, GitLab, Gitea, or your own Git server, and create a **Personal Access Token (PAT)** with repository read/write (`repo`) access.
2. In PassForge **Settings → Private Git Encrypted Sync**, enter:
   * **Private Git HTTPS URL**
   * **Branch** (e.g., `main`)
   * **Username** (e.g., `git` or your Git username)
   * **Personal Access Token (PAT)** (encrypted at rest using Android Keystore)
3. Tap **Save Config** or **Push to Repo** (you can also tap the **Cloud Upload / Push to Private Repo** button in the top bar of **Vaults** anytime after making changes).
   * Toggle **Auto-sync on vault changes & unlock** to automatically sync debounced edits in the background whenever your vault is unlocked or modified.
   * PassForge fetches remote encrypted state, merges by item `updatedAt` timestamp (preserving deletions via encrypted tombstones), commits all encrypted `*.enc.json` / `*.enc` files, and pushes them to your private remote.

### Email Alias Relay & Forwarding
* By default, Email Aliases run in **Local Catch-All / Placeholder** mode (only usable as a real inbox if your domain has external catch-all routing).
* To create real forwarding aliases directly inside PassForge, choose **SimpleLogin**, **addy.io (AnonAddy)**, or **Cloudflare Email Routing** under **Settings → Email Alias Relay & Forwarding**, enter your API token (sealed in Android Keystore), tap **Test Relay**, and provision/pause aliases from the **Generator** or **Alias Editor / Detail** screens.

### App Lock & Privacy
* **Lock Mode:** Choose **Biometric**, **PinCode**, **MasterPassword**, or **None**.
* **Auto-lock timeout:** Lock automatically after **Immediate**, **1 min**, **5 min**, or **1 hr** in the background.
* **Set PIN / Change Master Password / Extra Password:** Configure an optional Extra Password required alongside your Master Password during Master Password unlock.
* **Allow Screenshots & Recents Preview:** Keep **OFF** (default) to enforce Android `FLAG_SECURE`, preventing screenshots and hiding vault contents in the recent-apps switcher.

### Autofill, Passkeys & Clipboard
* **Android Autofill:** Tap **Set PassForge as Android Autofill Service** to open Android System Settings and enable PassForge. Supports inline keyboard suggestions, popup menus, credit card filling, **Autosave prompt on login**, and **Auto-copy 2FA code on autofill**.
* **Passkeys (Android 14+):** Registered as a `CredentialProviderService` in system Passwords & Accounts settings.
* **Clear Clipboard Automatically:** Wipe copied sensitive fields after **1 min** (default), **3 min**, or **Never**. Sensitive clips are flagged with `EXTRA_IS_SENSITIVE` on Android 13+ so keyboard history hides them.

### Import / Export & Appearance
* **Import Passwords / Vault:** Auto-detects PassForge (`.enc.json`, `.json`), Proton Pass (`.zip` / `.json`), Bitwarden (`.json` / `.csv`), 1Password (`.1pux` / `.1pif` / `.csv`), KeePass (`.xml` / `.csv`), Chrome, Firefox, Apple Passwords / Safari, LastPass, Dashlane, and Keeper exports. Encrypted backups prompt for their decryption password automatically.
* **Export Enc / Export JSON / Export CSV:** Export password-protected `.passforge.enc.json` backups (Argon2id + AES-256-GCM), portable `.json` bundles, or standard `.csv` logins via Android's file saver.
* **Default Alias Domain & Theme:** Set your preferred alias domain and switch between **Dark**, **Light**, or **System** theme.
