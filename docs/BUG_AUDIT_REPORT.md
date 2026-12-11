# PassForge Bug Audit & Hardening Report

This log consolidates every security, compatibility, stability, UI, and data-integrity defect identified and fixed across `PassForge Android` from `v1.0.0` through `v1.0.10`.

---

## 1. Release-Over-Release Security & Hardening Summary

| Version | Focus Area | Resolved Defects |
| --- | --- | --- |
| **v1.0.1** | Private Git Sync | Text `git pull` conflict corruption on `.enc.json`, pushing over initialized `README.md` repos, unpushed commit retries |
| **v1.0.2** | Import & Export | Main-thread Argon2id/SAF I/O crashes, auto-lock triggering mid-picker, unbounded reads, CSV delimiter/BOM handling |
| **v1.0.3** | Autofill, Passkeys & Biometrics | Android 13–15 `Presentations`, SPA `FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE`, premature TOTP copy in `onFillRequest`, Keystore error handling |
| **v1.0.4** | Domain Security & Concurrency | Substring phishing match (`evil-chase.com`), `JsonNull` crashes, non-HTTP origins (`android:apk-key-hash:`), HIBP error masking, 25 MiB cap, mutex isolation, Wi-Fi QR escaping |
| **v1.0.6** | Theme Contrast & Pickers | Black `LocalContentColor` on dark backdrops, `fragment-ktx:1.8.6` `requestCode` 16-bit overflow, `rememberSaveable` tab state, UTF-16 BOM import |
| **v1.0.9** | Android 13–15 Autofill Popups | Missing `FLAG_SUPPORTS_FILL_DIALOG` / `setFillDialogTriggerIds`, missing wildcard `Field.Builder.setFilter`, `FLAG_MUTABLE` risk, inline slot overflow, 2-step `identifierId` / unlabeled login parsing, search-bar exclusion, Chrome *Autofill using another service* guidance |
| **v1.0.10** | Full 100% Source & Lint Audit | `11` Android Lint `NewApi` / Quick Tile errors, missing `FLAG_SECURE` on secondary activities, paste-import cache file leak, SQLite transaction atomicity, CameraX `rowStride`, revision tag/Identity field preservation, parser & UI bugs |

---

## 2. Detailed Defect Log (`v1.0.4` Security Audit + `v1.0.9` Autofill + `v1.0.10` Full Audit)

### Security, Cryptography & Privacy

1. **Substring Domain Spoofing (`DomainMatcher`, `VaultRepository`)**
   - **Issue:** Substring URL checks allowed `evil-chase.com` or `chase.com.attacker.org` to match saved `chase.com` credentials and passkeys.
   - **Fix:** Implemented strict DNS label boundary matching in `DomainMatcher.extractHost` / `DomainMatcher.hostsMatch` and gated `android:apk-key-hash:` origins in `PassForgeCredentialService.extractHost`.
2. **Inconsistent `FLAG_SECURE` Across Secondary Activities (`KeystoreHelper`, Activities)**
   - **Issue:** Only `MainActivity` applied `WindowManager.LayoutParams.FLAG_SECURE`, leaving `AutofillPickerActivity`, `AutoSaveActivity`, `PasskeyProviderActivity`, and `QrScannerActivity` capturable even when **Allow Screenshots** was off.
   - **Fix:** Added `KeystoreHelper.applyScreenshotProtection(activity, allowScreenshots)` and applied it consistently across all five activities.
3. **Plaintext Temporary File During Paste Import (`SettingsScreen`, `VaultRepository`)**
   - **Issue:** Pasting CSV/JSON text in **Import & Export Backups** wrote an unencrypted `cacheDir/paste_import.json` file before importing.
   - **Fix:** Added in-memory `VaultRepository.importPlainBundle(...)` so pasted backups are parsed and encrypted directly in memory without writing plaintext to cache storage.
4. **Failed-Unlock Wipe Left Lock Mode / Auto-Sync Flags Active (`VaultRepository`)**
   - **Issue:** `wipeVaultDataLocked()` wiped the database, sealed root key, PIN, and extra password, but left `AppLockMode` and `autoSyncEnabled` unchanged.
   - **Fix:** Reset `AppLockMode.MasterPassword` and `autoSyncEnabled = false` inside `wipeVaultDataLocked()`.
5. **Quick Settings Tile Async Lock Race (`PassForgeQuickTileService`)**
   - **Issue:** `onClick()` invoked asynchronous `lockVault()` and immediately called `refreshTileState()`, leaving the tile badge displaying `"Unlocked / Tap to lock"`.
   - **Fix:** Executed `runBlocking { app.repository.lock() }` prior to `refreshTileState()`.
6. **Stale Clipboard Auto-Clear Alarm (`ClipboardHelper`)**
   - **Issue:** Copying a non-sensitive field or using `clearAfterSeconds = 0` did not cancel a previously scheduled sensitive clipboard alarm, allowing the older timer to wipe the newer copy.
   - **Fix:** Cancelled pending `ClearClipboardReceiver` alarms via `cancelScheduledClear` whenever `!isSensitive || clearAfterSeconds <= 0`.

### Android Compatibility (`minSdk = 27`..`36` Lint Fixes)

7. **`NewApi` Crash Risks in `PassForgeAutofillService` (`minSdk = 27`)**
   - **Issue:** Android Lint flagged `setShowFillDialogIcon(true)` (API 34+), `request.inlineSuggestionsRequest` & `setInlinePresentation` & 4-arg `setAuthentication` (API 30+), and 4-arg `Dataset.Builder.setValue` with `Pattern` filter (API 28+). On Android 8.1–13 devices these would throw `NoSuchMethodError` at runtime.
   - **Fix:** Added explicit `Build.VERSION.SDK_INT` guards across every API tier (`P`, `R`, `TIRAMISU`, `UPSIDE_DOWN_CAKE`).
8. **Cross-API Call to `@RequiresApi(34)` Passkey Class (`ItemDetailScreen`, `PassForgeCredentialService`, `WebAuthnCodec`, `AndroidManifest`)**
   - **Issue:** `ItemDetailScreen` invoked `PassForgeCredentialService.generatePasskeyRecord`, referencing an API 34+ class from `minSdk = 27` UI code; `PasskeyProviderActivity` and `PassForgeCredentialService` lacked `tools:targetApi="upside_down_cake"`.
   - **Fix:** Moved `generatePasskeyRecord` and `signChallenge` into `:core` [WebAuthnCodec.kt](../core/src/main/kotlin/com/passforge/core/passkeys/WebAuthnCodec.kt), delegated from `PassForgeCredentialService`, and annotated manifest declarations cleanly.
9. **Deprecated `TileService.startActivityAndCollapse(Intent)` (`PassForgeQuickTileService`)**
   - **Issue:** Lint errored on the pre-API-34 `startActivityAndCollapse(intent)` fallback.
   - **Fix:** Isolated the legacy path in `startLegacy(intent)` under `@SuppressLint("StartActivityAndCollapseDeprecated")` inside `else` for `Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE`.

### Autofill Popups, Camera Scanner & Parsers

10. **Android 13–15 Autofill Popups Not Appearing (`PassForgeAutofillService`, `AutofillParser`, `AutofillPickerActivity`)**
    - **Issue:** Missing `setDialogPresentation` / `setFillDialogTriggerIds` for `FLAG_SUPPORTS_FILL_DIALOG`, missing wildcard `Field.Builder.setFilter`, `PendingIntent.FLAG_MUTABLE` risk, unguarded `maxSuggestionCount`, missed 2-step login fields (`identifierId`, `account`, `passwd`, `pwd`, `passcode`, `placeholder`, `aria-label`), unlabeled `EditText`/HTML inputs preceding passwords, and stale autofill active status banner on resume.
    - **Fix:** Implemented complete Fill Dialog + Inline + Menu dataset construction with `matchAllFilter`, `FLAG_IMMUTABLE`, strict slot accounting, `classifyField(...)` + `shouldUseFocusFallback(...)` excluding search/URL bars, match-prioritized `AutofillPickerActivity`, live `ON_RESUME` status checks, and Chrome *Autofill using another service* tip.
11. **CameraX YUV Row-Stride Skew (`QrScannerActivity`)**
    - **Issue:** `decodeQrFrame` assumed tightly packed `proxy.width == plane.rowStride`, causing skewed frames or out-of-bounds failures on devices whose camera HAL pads rows.
    - **Fix:** Repacked Y-plane bytes row-by-row using `plane.rowStride` when `rowStride != width`.
12. **Auto-Lock Wipe Mid QR Scan (`ItemEditorScreen`, `MainActivity`)**
    - **Issue:** Launching `QrScannerActivity` while editing an item with a short auto-lock timeout locked the vault upon returning, discarding unsaved edits.
    - **Fix:** Wired `onBeforeExternalLaunch = { app.repository.suppressNextAutoLock() }` into `ItemEditorScreen` before `qrScannerLauncher.launch(...)`.
13. **Google Authenticator `otpauth-migration://` `+` Decoding (`TotpEngine`)**
    - **Issue:** `URLDecoder.decode` converts literal `+` characters in Base64 `data=` parameters into spaces, failing `Base64.getDecoder().decode(...)`. Also added varint bounds checks in protobuf parsing.
    - **Fix:** Restored `' '` -> `'+'` alongside Base64URL normalization (`-`/`_`) and guarded negative/overflowing lengths.
14. **Watchtower ISO `YYYY-MM` Card Expirations (`SecurityAnalyzer`)**
    - **Issue:** `parseCardExpirationEndMillis` only parsed `MM/YY(YY)`, silently ignoring `YYYY-MM` card expirations common in Chrome/Bitwarden exports.
    - **Fix:** Supported both `YYYY-MM` (`YYYY/MM`) and `MM/YY` (`MM/YYYY`) formats.
15. **CSV Standalone `\r` Line Endings & ZIP UTF-16 Files (`ImportExport`)**
    - **Issue:** `parseCsvRows` ignored `\r`, collapsing `\r`-only CSV exports onto one line, and ZIP extraction decoded UTF-8 only without UTF-16 BOM handling.
    - **Fix:** Handled both `\r` and `\r\n` cleanly and routed ZIP entry decoding through shared `decodeTextBytes(...)`.

### Data Persistence, Identity Fields, Revisions & UI

16. **Atomic DB Batches, Stale Git Tree Cleanup & SAF `"wt"` Truncation (`EncryptedVaultDatabase`, `VaultRepository`, `GitSyncEngine`)**
    - Wrapped `persistSnapshotToDb` and `persistPlainBundleBatch` inside SQLite transactions (`runInTransaction`); opened `exportToUri` streams in `"wt"` truncate mode (with `"w"` fallback); pruned stale `.enc.json` / `history` / removed `attachments` files in `GitSyncEngine.writeSnapshotToDir`.
17. **Identity Subfields, Extra Fields & Revision Tag Loss (`ItemEditorScreen`, `ItemDetailScreen`, `VaultRepository`)**
    - Saved `tags` inside `ItemRevisionSnapshot` and preserved `tags` on restore; preserved existing `PersonalDetails` / `AddressDetails` / `ContactDetails` / `WorkDetails` subfields using `.copy(...)` in `ItemEditorScreen`; rendered extra Identity details (`license`, `website`, `workEmail`, `workPhoneNumber`, and category `customFields`) in `ItemDetailScreen`.
18. **Generator, Settings Hub & Dock Recomposition Polish (`GeneratorScreen`, `SettingsScreen`, `LiquidGlass`)**
    - Exposed all `WordSeparator.entries` in `GeneratorScreen` and keyed `aliasDomain` to `defaultDomain`; added separate `formatAutoLockLabel(0) = "Immediate"` in `SettingsScreen`; switched `FloatingGlassDock` indicator to lambda `Modifier.offset { ... }`.
