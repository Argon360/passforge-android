# PassForge Test & Lint Verification Report (`v1.0.10`)

**Date:** 2026-12-11  
**Commit Baseline:** `v1.0.10` (`versionCode = 11`, `minSdk = 27`, `targetSdk = 36`)

---

## 1. Automated Verification Summary

| Check / Suite | Command | Scope & Outcome |
| --- | --- | --- |
| **Core JVM Unit Suite** | `./gradlew :core:test` | **17 / 17 Passed** (`0` failures, `0` skipped) — [PassForgeCoreTest.kt](../core/src/test/kotlin/com/passforge/core/PassForgeCoreTest.kt) |
| **CLI Companion Suite** | `./gradlew :cli:test` | **1 / 1 Passed** (`0` failures, `0` skipped) — [PassForgeCliTest.kt](../cli/src/test/kotlin/com/passforge/cli/PassForgeCliTest.kt) |
| **App JVM Unit Suite** | `./gradlew :app:testDebugUnitTest` | **3 / 3 Passed** (`0` failures, `0` skipped) — [AutofillClassificationTest.kt](../app/src/test/kotlin/com/passforge/app/AutofillClassificationTest.kt) |
| **Android Lint** | `./gradlew :app:lintDebug` | **Passed (`0` errors)** — reduced from `11` errors prior to `v1.0.10` |
| **Debug & AndroidTest APKs** | `./gradlew :app:assembleDebug :app:assembleDebugAndroidTest` | **Built cleanly** |
| **Signed Release APK** | `./gradlew :app:assembleRelease` + `apksigner verify --verbose` | **Built & verified** (APK Signature Scheme v2, `1` signer, R8 minified) |
| **On-Device Instrumentation Suites** | `am instrument` across all 4 suites on `ZA222PHCTH` (`com.passforge.app.debug`) | **9 / 9 Passed** (`0` failures, `0` skipped): `PassForgeUiTest` (`1/1`, `15.774s`), `PassForgeTransferAndSyncTest` (`5/5`, `33.447s`), `PassForgeFeatureSuiteTest` (`2/2`, `60.192s`), `PassForgeAllButtonsUiTest` (`1/1`, `55.039s`) |
| **On-Device Release Upgrade** | `adb -s ZA222PHCTH install -r app-release.apk` | **Success** (`com.passforge.app` upgraded to `versionCode=11`, `versionName=1.0.10` on `moto_g45_5G`) |

Total JVM unit tests executed in `v1.0.10`: **21 / 21 Passed (`0` failed, `0` skipped)**.

---

## 2. Coverage by Module & Test Suite

### `:core` (`PassForgeCoreTest` — 17 tests)
- Full Argon2id -> MasterKey -> RootKey -> VaultKey -> FolderKey -> ItemKey -> FileKey AES-256-GCM encryption/decryption hierarchy and domain-separated AAD rejection (`BadAuthTagException`)
- Multi-chunk (>1 MiB) encrypted attachment round-trip (`FileDataV2`)
- RFC 6238 TOTP vectors (`94287082`), unencoded URI spaces, high-digit 64-bit modulus, and Google Authenticator `otpauth-migration://` (including unescaped `+` Base64 recovery)
- Random password, passphrase, username, alias, and Ed25519 SSH key generation
- Password strength scoring (including descending runs), Watchtower checks (`MM/YY` and `YYYY-MM` card expirations, upcoming dates, stale passwords), exclusions, and HIBP k-anonymity range parsing + HTTP error propagation
- Domain matching anti-spoofing (`hostsMatch` rejecting `evil-chase.com` and `chase.com.attacker.org`)
- Private Git encrypted sync: ciphertext-only verification, initialized `README.md` push compatibility, multi-device merge, conflict detection, and stale file pruning in `writeSnapshotToDir`
- Multi-format import/export: PassForge encrypted backups, Proton Pass ZIP/JSON, Bitwarden JSON (including `JsonNull` tolerance), 1Password `.1pux`/`.1pif`, KeePass XML, universal CSV (comma/semicolon/tab delimiters, BOMs, standalone `\r` line endings, UTF-16 ZIP payloads)
- WebAuthn codec registration/assertion (`ECDSA P-256`), `generatePasskeyRecord`, and `signChallenge`
- Email Alias Relay (`SimpleLogin`, `addy.io`, `Cloudflare`) mock HTTP creation, error propagation, and toggle endpoints

### `:cli` (`PassForgeCliTest` — 1 test)
- Initializes an encrypted vault directory (`initVault`), adds a tagged TOTP login (`addLogin`), pushes encrypted envelopes over a bare Git remote (`syncRemote`), clones on a second machine, and decrypts matching tags/fields (`unlock`).

### `:app` JVM Unit Tests (`AutofillClassificationTest` — 3 tests)
- Verifies two-step and alternate login recognition (`identifierId`, `account`, `e-mail`, `passwd`, `TYPE_TEXT_VARIATION_WEB_PASSWORD`)
- Verifies search bar & URL bar exclusion (`type="search"`, `"search accounts"`, `"url_bar"`)
- Verifies `shouldUseFocusFallback(...)` across `FLAG_MANUAL_REQUEST` and focused browser fields

---

## 3. On-Device Android Instrumentation Status & OS Boundaries

- **Existing Instrumentation Suites in Repo (`app/src/androidTest/`):**
  - [PassForgeUiTest.kt](../app/src/androidTest/kotlin/com/passforge/app/PassForgeUiTest.kt)
  - [PassForgeFeatureSuiteTest.kt](../app/src/androidTest/kotlin/com/passforge/app/PassForgeFeatureSuiteTest.kt)
  - [PassForgeAllButtonsUiTest.kt](../app/src/androidTest/kotlin/com/passforge/app/PassForgeAllButtonsUiTest.kt)
  - [PassForgeTransferAndSyncTest.kt](../app/src/androidTest/kotlin/com/passforge/app/PassForgeTransferAndSyncTest.kt) (updated in `v1.0.9` with `autofillSettingsUiAndParserBehaviorWork()`)
- **All `v1.0.10` Device Instrumentation Suites Passed (`9 / 9`):** Verified unlocked on `ZA222PHCTH` (`moto_g45_5G`, Android 15) using isolated `com.passforge.app.debug` (leaving production `com.passforge.app` vault intact, then removed `.debug` / `.debug.test` cleanly):
  - `PassForgeUiTest`: **1 / 1** (`15.774s`)
  - `PassForgeTransferAndSyncTest`: **5 / 5** (`33.447s`)
  - `PassForgeFeatureSuiteTest`: **2 / 2** (`60.192s`)
  - `PassForgeAllButtonsUiTest`: **1 / 1** (`55.039s`, after updating the `"Underscore (_)"` passphrase separator chip matcher to scroll horizontally)
- **OS-Dependent Settings Requiring User Toggle:**
  - Android only invokes one system `AutofillService` at a time (`Settings -> Autofill & Clipboard -> Set PassForge as Android Autofill Service`).
  - Google Chrome requires **Chrome -> Settings -> Autofill services -> Autofill using another service** (followed by restarting Chrome) for third-party Android autofill services to appear on web forms.
