# PassForge Android --- Architecture Diagram

This diagram reflects the implementation described in
`docs/ARCHITECTURE.md`. It separates the Android application, shared JVM
core, CLI, encrypted storage, key hierarchy, Git synchronization, and
Android system integrations.

> Source links point to implementation files in the [PassForge
> repository](https://github.com/Argon360/passforge-android). Where the
> architecture document identifies a component but not its exact source
> filename, the diagram links only to the repository rather than
> guessing a path.

``` mermaid
flowchart TB

  %% ───────────────────────── Android application ─────────────────────────
  subgraph APP[":app — Android application"]
    direction TB

    subgraph UI["Jetpack Compose UI"]
      direction LR
      Main["MainActivity / App shell"]
      Auth["Authentication & unlock"]
      Vaults["Vaults home"]
      Detail["Item details"]
      Editor["Item editor"]
      Generator["Password & passphrase generator"]
      WatchtowerUI["Security Center / Watchtower"]
      Settings["Settings & theme"]
      QR["CameraX QR scanner"]
    end

    subgraph PLATFORM["Android system integration"]
      direction LR
      Autofill["PassForgeAutofillService"]
      Parser["AutofillStructureParser"]
      Picker["Autofill picker / fill UI"]
      AutoSave["Auto-save prompt"]
      Credential["PassForgeCredentialService"]
      Passkey["PasskeyProviderActivity"]
      Clipboard["Clipboard helper & timed clear"]
      Privacy["Screen capture / Recents privacy"]
      Tile["Quick Settings tile"]
    end

    subgraph LOCAL["Android persistence & app services"]
      direction LR
      App["PassForgeApp"]
      Repo["VaultRepository"]
      DB[("SQLite: passforge_encrypted.db<br/>encrypted envelopes only")]
      Attachments[("Encrypted attachment chunks<br/>filesDir/attachments")]
      Prefs["DataStore preferences"]
      Keystore["Android Keystore<br/>local AES-GCM wrapping key"]
    end
  end

  %% ───────────────────────── Shared JVM core ─────────────────────────
  subgraph CORE[":core — shared pure-JVM domain and security"]
    direction TB

    subgraph CRYPTO["Cryptography & key management"]
      direction LR
      KDF["KeyDerivation<br/>Argon2id / PBKDF2 compatibility"]
      Engine["CryptoEngine / VaultCrypto"]
      AES["AES-256-GCM<br/>12-byte IV · 128-bit tag"]
      Envelopes["EncryptionTag / VaultEnvelope<br/>domain-separated AAD"]
    end

    subgraph DOMAIN["Domain services"]
      direction LR
      Models["VaultItem & domain models"]
      TOTP["TotpEngine"]
      Generators["Generators<br/>password · passphrase · SSH · alias"]
      Analyzer["Watchtower security analyzer"]
      WebAuthn["WebAuthnCodec"]
      ImportExport["Import / export"]
    end

    subgraph SYNC["Encrypted synchronization"]
      direction LR
      GitSync["GitSyncEngine<br/>JGit"]
      Merge["Envelope merge<br/>IDs · updatedAt · tombstones"]
      Conflicts["SyncConflictRecords<br/>Keep Local / Remote / Both"]
    end
  end

  %% ───────────────────────── CLI ─────────────────────────
  subgraph CLI[":cli — desktop companion"]
    direction TB
    CLIApp["PassForgeCli"]
    CLICommands["Vault · item · TOTP · Watchtower · sync commands"]
  end

  %% ───────────────────────── Private remote ─────────────────────────
  subgraph REMOTE["User-controlled private Git remote"]
    direction TB
    GitHost["GitHub / GitLab / Gitea / self-hosted Git"]
    CipherRepo[("Encrypted repository<br/>manifest · vaults · folders · items<br/>password history · attachment chunks")]
  end

  %% ───────────────────────── Key hierarchy ─────────────────────────
  subgraph KEYS["Zero-knowledge key hierarchy"]
    direction TB
    Master["Master password"]
    Derived["Derived 256-bit MasterKey<br/>random salt · Argon2id defaults"]
    Root["Random 256-bit RootKey"]
    VaultKey["Per-vault VaultKey"]
    FolderKey["FolderKey"]
    ItemKey["Per-item ItemKey"]
    FileKey["Per-attachment FileKey"]
    HistoryKey["Password history<br/>wrapped under RootKey"]

    Master --> Derived -->|"wraps"| Root
    Root -->|"wraps"| VaultKey
    VaultKey -->|"wraps"| FolderKey
    VaultKey -->|"wraps vault-root items"| ItemKey
    FolderKey -->|"wraps folder items"| ItemKey
    ItemKey -->|"wraps"| FileKey
    Root -->|"protects"| HistoryKey
  end

  %% ───────────────────────── Main application flows ─────────────────────────
  Main --> Auth
  Main --> Vaults
  Main --> Settings
  Vaults --> Detail
  Vaults --> Editor
  Vaults --> Generator
  Vaults --> WatchtowerUI
  Settings --> QR

  App --> Repo
  Repo --> DB
  Repo --> Attachments
  Repo --> Prefs
  Repo --> Keystore
  Repo --> Engine
  Repo --> Analyzer
  Repo --> GitSync

  UI --> Repo
  UI --> TOTP
  UI --> Generators
  UI --> Analyzer
  QR --> TOTP

  %% Crypto and storage
  KDF --> Engine
  Engine --> AES
  Engine --> Envelopes
  Repo --> Models
  Repo --> Envelopes
  AES --> DB
  AES --> Attachments
  Engine -. "key wrapping / unwrapping" .-> KEYS
  Keystore -. "seals local unlock material, PIN/biometric and tokens" .-> Repo

  %% Android integration
  Autofill --> Parser
  Autofill --> Picker
  Autofill --> AutoSave
  Autofill --> Repo
  Credential --> Passkey
  Credential --> Repo
  Passkey --> WebAuthn
  Clipboard --> Repo
  Privacy --> Main
  Tile --> Main

  %% Sync
  GitSync --> Merge
  Merge --> Conflicts
  Conflicts --> Repo
  GitSync <-->|"HTTPS + PAT; ciphertext only"| CipherRepo
  GitHost --- CipherRepo
  GitSync --> Envelopes
  GitSync --> Attachments

  %% CLI shares core
  CLIApp --> CLICommands
  CLICommands --> Engine
  CLICommands --> TOTP
  CLICommands --> Analyzer
  CLICommands --> GitSync
  CLICommands --> ImportExport
  CLICommands --> Models

  %% Import/export
  UI --> ImportExport
  ImportExport --> Models
  ImportExport --> Engine

  %% ───────────────────────── Styling ─────────────────────────
  classDef ui fill:#e8f1ff,stroke:#3973b9,color:#17365d,stroke-width:1.5px
  classDef platform fill:#fce8ed,stroke:#bd536d,color:#64283a,stroke-width:1.5px
  classDef data fill:#fff1d6,stroke:#c28a25,color:#63420c,stroke-width:1.5px
  classDef core fill:#e2f4e9,stroke:#39865a,color:#174b2d,stroke-width:1.5px
  classDef sync fill:#eee8ff,stroke:#7956b3,color:#38245f,stroke-width:1.5px
  classDef keys fill:#e3f4f3,stroke:#26877f,color:#124b47,stroke-width:1.5px

  class Main,Auth,Vaults,Detail,Editor,Generator,WatchtowerUI,Settings,QR ui
  class Autofill,Parser,Picker,AutoSave,Credential,Passkey,Clipboard,Privacy,Tile platform
  class App,Repo,DB,Attachments,Prefs,Keystore data
  class KDF,Engine,AES,Envelopes,Models,TOTP,Generators,Analyzer,WebAuthn,ImportExport core
  class GitSync,Merge,Conflicts,CLIApp,CLICommands,GitHost,CipherRepo sync
  class Master,Derived,Root,VaultKey,FolderKey,ItemKey,FileKey,HistoryKey keys

  click Main "https://github.com/Argon360/passforge-android/tree/main/app"
  click Repo "https://github.com/Argon360/passforge-android"
  click KDF "https://github.com/Argon360/passforge-android"
  click Engine "https://github.com/Argon360/passforge-android"
  click Envelopes "https://github.com/Argon360/passforge-android"
  click Models "https://github.com/Argon360/passforge-android"
  click TOTP "https://github.com/Argon360/passforge-android"
  click Generators "https://github.com/Argon360/passforge-android"
  click Analyzer "https://github.com/Argon360/passforge-android"
  click WebAuthn "https://github.com/Argon360/passforge-android"
  click GitSync "https://github.com/Argon360/passforge-android"
  click ImportExport "https://github.com/Argon360/passforge-android"
  click CLIApp "https://github.com/Argon360/passforge-android"
  click Autofill "https://github.com/Argon360/passforge-android"
  click Credential "https://github.com/Argon360/passforge-android"
```

## Key implementation notes

-   The app stores encrypted envelopes in SQLite and encrypted
    attachment chunks in app-private storage.
-   The key hierarchy is represented separately to make the wrapping
    relationships explicit. Item keys are scoped either directly to a
    vault or through a folder key.
-   Git synchronization transfers encrypted files over HTTPS using a
    personal access token. Merge and conflict handling operate on
    encrypted envelopes and their metadata.
-   The Android app and desktop CLI share the `:core` module rather than
    maintaining separate cryptographic implementations.
-   Android Keystore protects locally sealed unlock material and tokens;
    it is distinct from the portable vault key hierarchy.
-   This is a component and data-flow view, not a claim that every UI
    screen directly invokes every core service.
