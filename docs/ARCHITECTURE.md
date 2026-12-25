# PassForge Architecture

PassForge is an offline-first, zero-knowledge password manager organized into three Gradle modules:

- `:core` — Pure-JVM cryptography, domain models, TOTP engine, password/passphrase/SSH/alias generators, security Watchtower analyzer, WebAuthn codec, multi-format importer/exporter, and JGit encrypted sync engine.
- `:cli` — Pure-JVM desktop companion CLI (`PassForgeCli.kt`) sharing `:core` encryption, TOTP, Watchtower, and Git sync.
- `:app` — Android Jetpack Compose UI (`minSdk = 27`, `targetSdk = 36`), SQLite envelope storage, DataStore + Android Keystore preferences, `AutofillService`, Android 14+ `CredentialProviderService`, CameraX 2FA QR scanner, and Quick Settings tile.

---

## 1. Zero-Knowledge Key Hierarchy

Implemented across [CryptoEngine.kt](../core/src/main/kotlin/com/passforge/core/crypto/CryptoEngine.kt), [EncryptionTag.kt](../core/src/main/kotlin/com/passforge/core/crypto/EncryptionTag.kt), and [VaultEnvelope.kt](../core/src/main/kotlin/com/passforge/core/crypto/VaultEnvelope.kt):

1. **Master Key Derivation (`KeyDerivation.deriveMasterKey`):**
   - Uses **Argon2id** (`ARGON2_VERSION_13`, default `iterations = 3`, `memoryKb = 65536` [64 MiB], `parallelism = 1`, 16-byte random salt), with `PBKDF2WithHmacSHA256` compatibility support.
   - Produces a mutable 256-bit `EncryptionKey` and computes a `SHA-256` verifier (`"passforge-verifier-v1" || MasterKey`) stored in `manifest.json` so incorrect passphrases fail before vault decryption.
2. **Hierarchical Key Wrapping (`VaultCrypto`):**
   - `MasterKey` wraps a random 256-bit `RootKey` (`EncryptionTag.RootKey`).
   - `RootKey` wraps per-vault 256-bit `VaultKey`s (`EncryptionTag.VaultKey`) and the 14-day encrypted password history (`EncryptionTag.PasswordHistory`).
   - `VaultKey` wraps `FolderKey`s (`EncryptionTag.FolderKey`) and vault-root `ItemKey`s (`EncryptionTag.ItemKey`).
   - `FolderKey` wraps folder-scoped `ItemKey`s (`EncryptionTag.ItemKey`).
   - `ItemKey` encrypts serialized `VaultItem` payloads (`EncryptionTag.ItemContent`) and wraps per-attachment `FileKey`s (`EncryptionTag.FileKey`).
   - `FileKey` encrypts attachments split into `1 MiB` (`1024 * 1024` byte) chunks bound with chunk index and chunk count (`EncryptionTag.FileDataV2`).
3. **Authenticated Encryption (`AesGcmCipher`):**
   - Uses `AES/GCM/NoPadding` with a fresh 12-byte random IV per encryption and a 128-bit authentication tag.
   - Every layer binds a distinct domain-separated Additional Authenticated Data (AAD) tag to prevent ciphertext substitution across layers:
     - `rootkey.passforge` (`RootKey`)
     - `vaultkey.passforge` (`VaultKey`)
     - `vaultcontent` (`VaultContent`)
     - `key.folder.pass.proton` (`FolderKey`)
     - `content.folder.pass.proton` (`FolderContent`)
     - `itemkey` (`ItemKey`)
     - `itemcontent` (`ItemContent`)
     - `filekey` (`FileKey`)
     - `v2;filemetadata.item.pass.proton` (`FileMetadata`)
     - `v2;<chunkIndex>;<numChunks>;filedata.item.pass.proton` (`FileDataV2`)
     - `passwordhistory.passforge` (`PasswordHistory`)
4. **Memory & Keystore Protection:**
   - All `EncryptionKey` buffers expose `.clear()` and are zeroed in `VaultRepository.clearSensitiveKeys()` on vault lock or failed-attempt wipe.
   - Biometric, PIN, Git PAT, and email relay API tokens are sealed at rest using Android Keystore (`AES/GCM/NoPadding`, 256-bit key alias `passforge_local_master_wrap_v1` in [KeystoreHelper.kt](../app/src/main/kotlin/com/passforge/app/security/KeystoreHelper.kt)).

---

## 2. Domain Model & Local Storage

### Item Categories ([Models.kt](../core/src/main/kotlin/com/passforge/core/domain/Models.kt))

`VaultItem` supports 8 `ItemCategory` types (`Login`, `Alias`, `CreditCard`, `Note`, `Identity`, `WifiNetwork`, `SshKey`, `Custom`), custom fields (`Text`, `Hidden`, `Totp`, `Date`), `ExtraSection`s, tags, pinning, `requireAuthPrompt`, Watchtower `SecurityCheckExclusion`s, up to 25 `ItemRevisionSnapshot`s, and chunked `AttachmentMeta`s.

### SQLite Schema ([EncryptedVaultDatabase.kt](../app/src/main/kotlin/com/passforge/app/data/EncryptedVaultDatabase.kt))

`passforge_encrypted.db` stores strictly encrypted envelopes (`manifest`, `vaults`, `folders`, `items`, `password_history`) plus `filesDir/attachments/<attachmentId>/<chunkIndex>.enc`. Multi-row imports and Git sync persists run inside atomic SQLite transactions (`runInTransaction`). Android cloud backups are disabled (`android:allowBackup="false"`).

---

## 3. Private Git Encrypted Sync ([GitSyncEngine.kt](../core/src/main/kotlin/com/passforge/core/sync/GitSyncEngine.kt))

Sync operates exclusively on ciphertext over HTTPS + PAT using JGit (`filesDir/git_vault_sync`):

```text
manifest.json
vaults/<vaultId>.enc.json
folders/<folderId>.enc.json
items/<itemId>.enc.json
history/passwords.enc.json
attachments/<attachmentId>/<chunkIndex>.enc
```

1. **Fetch & Reset:** Fetches `origin/<branch>` when present and resets cleanly to avoid text-based Git conflict markers inside JSON ciphertexts.
2. **Envelope Merge & Conflict Detection:** Merges envelopes by `id` and `updatedAt` (preserving `deleted = true` tombstones). Concurrent offline edits after `lastSyncAt` to the same non-deleted item emit `SyncConflictRecord`s surfaced in Vaults (`Keep Local`, `Keep Remote`, `Keep Both`).
3. **Commit & Push:** Prunes stale working-tree files, writes merged encrypted envelopes, commits, and pushes atomically.

---

## 4. Android System Integration & Security

- **Autofill (`PassForgeAutofillService` + `AutofillStructureParser`):**
  - Parses app views and browser HTML `<input>` nodes (`AutofillParser.kt`), including two-step login pages (`identifier`, `account`, `passwd`, `pwd`, `passcode`, `placeholder`, `aria-label`) and unlabeled text + password sequences while excluding search/URL bars.
  - Provides menu, Android 13+ fill-dialog (`FLAG_SUPPORTS_FILL_DIALOG` + `setFillDialogTriggerIds`), and inline keyboard suggestions (`InlineSuggestionUi`) with wildcard `Field.Builder.setFilter` patterns, `FLAG_IMMUTABLE` pending intents, strict `DomainMatcher.hostsMatch` host verification, and `AutoSaveActivity` prompts (`FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE`).
- **Passkeys & Credential Manager (`PassForgeCredentialService` + `PasskeyProviderActivity`):**
  - Android 14+ (`UPSIDE_DOWN_CAKE`) `CredentialProviderService` supporting ES256 (`secp256r1`) WebAuthn passkeys (`WebAuthnCodec`) and password credentials.
  - Rejects non-HTTP(S) origins (e.g. `android:apk-key-hash:...`) when matching web domains (`PassForgeCredentialService.extractHost`).
- **Screen, App-Switcher & Clipboard Hardening:**
  - `FLAG_SECURE` enforced via `KeystoreHelper.applyScreenshotProtection` across `MainActivity`, `AutofillPickerActivity`, `AutoSaveActivity`, `PasskeyProviderActivity`, and `QrScannerActivity`.
  - Background privacy cover drawn on `ON_PAUSE` when enabled (`coverRecentsBlur`).
  - Clipboard copies mark sensitive entries with `ClipDescription.EXTRA_IS_SENSITIVE` (Android 13+) and schedule/cancel `AlarmManager` wipe broadcasts (`ClearClipboardReceiver`).
- **UI & Theme Engine ([Theme.kt](../app/src/main/kotlin/com/passforge/app/ui/theme/Theme.kt), [LiquidGlass.kt](../app/src/main/kotlin/com/passforge/app/ui/theme/LiquidGlass.kt)):**
  - Supports `UiStyle` (`LiquidGlass` with Haze backdrop blur, `Android18` Expressive, `Minimal` Clean), `ThemePalette` (`Tesseract` default with 4D hypercube backdrop and faceted crystal glass, `AuroraViolet`, `MaterialHue3` dynamic Android 12+ colors, `CobaltIce`, `EmeraldJade`, `CrimsonEmber`, `MonochromeSlate`), and `ThemeMode` (`System`, `Dark`, `Light`).
