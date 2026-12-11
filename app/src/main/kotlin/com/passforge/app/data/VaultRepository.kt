package com.passforge.app.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.passforge.core.alias.AliasRelayProvider
import com.passforge.core.alias.EmailAliasRelayEngine
import com.passforge.core.alias.RelayAliasResult
import com.passforge.core.crypto.DomainMatcher
import com.passforge.core.crypto.EncryptionKey
import com.passforge.core.crypto.EncryptedItemEnvelope
import com.passforge.core.crypto.VaultCrypto
import com.passforge.core.crypto.VaultManifest
import com.passforge.core.domain.AttachmentMeta
import com.passforge.core.domain.Folder
import com.passforge.core.domain.ItemContent
import com.passforge.core.domain.ItemRevisionSnapshot
import com.passforge.core.domain.PasswordHistoryEntry
import com.passforge.core.domain.SecurityCheckExclusion
import com.passforge.core.domain.Vault
import com.passforge.core.domain.VaultItem
import com.passforge.core.security.SecurityAnalyzer
import com.passforge.core.security.SecurityReport
import com.passforge.core.sync.EncryptedSyncSnapshot
import com.passforge.core.sync.GitSyncConfig
import com.passforge.core.sync.GitSyncEngine
import com.passforge.core.transfer.ExportFormat
import com.passforge.core.transfer.ImportExportEngine
import com.passforge.core.transfer.ImportFormat
import com.passforge.core.transfer.PlainBackupBundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

sealed interface VaultAuthState {
    data object Loading : VaultAuthState
    data object NeedsSetup : VaultAuthState
    data class Locked(
        val settings: PassForgeSettings
    ) : VaultAuthState

    data class Unlocked(
        val vaults: List<Vault>,
        val folders: List<Folder>,
        val items: List<VaultItem>,
        val passwordHistory: List<PasswordHistoryEntry>,
        val securityReport: SecurityReport
    ) : VaultAuthState
}

enum class ConflictDecision {
    KeepLocal,
    KeepRemote,
    KeepBoth
}

data class ResolvedSyncConflict(
    val itemId: String,
    val title: String,
    val localEnvelope: EncryptedItemEnvelope,
    val remoteEnvelope: EncryptedItemEnvelope,
    val localItem: VaultItem?,
    val remoteItem: VaultItem?
)

class VaultRepository(
    private val context: Context,
    val db: EncryptedVaultDatabase,
    val prefs: AppPreferences
) {
    private val _authState = MutableStateFlow<VaultAuthState>(VaultAuthState.Loading)
    val authState: StateFlow<VaultAuthState> = _authState.asStateFlow()

    private val _breachCounts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val breachCounts: StateFlow<Map<String, Int>> = _breachCounts.asStateFlow()

    private val _syncConflicts = MutableStateFlow<List<ResolvedSyncConflict>>(emptyList())
    val syncConflicts: StateFlow<List<ResolvedSyncConflict>> = _syncConflicts.asStateFlow()

    private var rootKey: EncryptionKey? = null
    private val vaultKeys = mutableMapOf<String, EncryptionKey>()
    private val folderKeys = mutableMapOf<String, EncryptionKey>()
    private val itemKeys = mutableMapOf<String, EncryptionKey>()
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gitSyncMutex = Mutex()
    private val stateMutex = Mutex()
    private var pendingAutoSyncJob: Job? = null
    @Volatile
    private var skipNextAutoLock: Boolean = false

    fun suppressNextAutoLock() {
        skipNextAutoLock = true
    }

    suspend fun ensureInitialized() {
        if (_authState.value is VaultAuthState.Loading) {
            stateMutex.withLock {
                if (_authState.value is VaultAuthState.Loading) {
                    initializeLocked()
                }
            }
        }
    }

    fun scheduleAutoSync() {
        pendingAutoSyncJob?.cancel()
        pendingAutoSyncJob = syncScope.launch {
            delay(2_000L)
            val settings = prefs.settingsFlow.first()
            if (settings.autoSyncEnabled &&
                settings.gitRemoteUrl.isNotBlank() &&
                _authState.value is VaultAuthState.Unlocked
            ) {
                syncWithGit()
            }
        }
    }

    suspend fun initialize() = withContext(Dispatchers.IO) {
        stateMutex.withLock {
            initializeLocked()
        }
    }

    private suspend fun initializeLocked() {
        val manifest = db.getManifest()
        if (manifest == null) {
            _authState.value = VaultAuthState.NeedsSetup
            return
        }
        val settings = prefs.settingsFlow.first()
        if (settings.appLockMode == AppLockMode.None) {
            val unsealed = prefs.unsealRootKey()
            if (unsealed != null) {
                loadUnlockedWithRootKey(EncryptionKey(unsealed))
                return
            }
        }
        _authState.value = VaultAuthState.Locked(settings)
    }

    suspend fun setupNewVault(
        masterPassword: String,
        primaryVaultName: String = "Personal"
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(masterPassword.length >= 8) { "Master password must be at least 8 characters" }
            stateMutex.withLock {
                val now = System.currentTimeMillis()
                val (manifest, newRootKey) = VaultCrypto.initializeVaultSystem(
                    masterPassword = masterPassword.toCharArray(),
                    nowMillis = now
                )
                db.saveManifest(manifest)
                prefs.setSealedRootKey(newRootKey.bytes())

                val primaryVault = Vault(
                    id = UUID.randomUUID().toString(),
                    name = primaryVaultName.ifBlank { "Personal" },
                    description = "Primary encrypted vault",
                    isPrimary = true,
                    createdAt = now,
                    updatedAt = now
                )
                val (vaultEnv, vKey) = VaultCrypto.encryptVault(newRootKey, primaryVault)
                db.upsertVault(vaultEnv)
                vKey.clear()

                loadUnlockedWithRootKey(newRootKey)
            }
        }
    }

    suspend fun setupFromGitRemote(
        config: GitSyncConfig,
        masterPassword: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.remoteUrl.isNotBlank()) { "Git remote URL is required" }
            require(masterPassword.isNotBlank()) { "Master password is required" }

            val repoDir = db.gitRepoDir()
            val pullRes = GitSyncEngine.cloneSnapshot(repoDir, config).getOrThrow()

            val unlockedRoot = VaultCrypto.unlockRootKey(masterPassword.toCharArray(), pullRes.manifest)
            stateMutex.withLock {
                persistSnapshotToDb(pullRes)
                prefs.saveGitConfig(config.remoteUrl, config.branch, config.username, config.token)
                prefs.setSealedRootKey(unlockedRoot.bytes())
                prefs.recordGitSyncStatus(System.currentTimeMillis(), "Restored from Git")
                loadUnlockedWithRootKey(unlockedRoot)
            }
        }
    }

    suspend fun unlockWithMasterPassword(
        masterPassword: String,
        extraPassword: String = ""
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            stateMutex.withLock {
                val manifest = db.getManifest() ?: error("Vault is not initialized")
                val settings = prefs.settingsFlow.first()
                val now = System.currentTimeMillis()
                if (settings.unlockLockoutUntilMillis > now) {
                    val waitSec = ((settings.unlockLockoutUntilMillis - now + 999) / 1000).coerceAtLeast(1)
                    error("Too many failed attempts. Wait ${waitSec}s before retrying.")
                }
                val unlocked = runCatching {
                    if (settings.hasExtraPassword) {
                        require(prefs.verifyExtraPassword(extraPassword)) { "Incorrect extra password" }
                    }
                    VaultCrypto.unlockRootKey(masterPassword.toCharArray(), manifest)
                }.getOrElse { err ->
                    handleFailedUnlockAttemptLocked(settings, now)
                    throw err
                }
                prefs.resetFailedUnlockAttempts()
                prefs.setSealedRootKey(unlocked.bytes())
                loadUnlockedWithRootKey(unlocked)
            }
            scheduleAutoSync()
        }
    }

    suspend fun unlockWithPin(pin: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            stateMutex.withLock {
                val settings = prefs.settingsFlow.first()
                val now = System.currentTimeMillis()
                if (settings.unlockLockoutUntilMillis > now) {
                    val waitSec = ((settings.unlockLockoutUntilMillis - now + 999) / 1000).coerceAtLeast(1)
                    error("Too many failed attempts. Wait ${waitSec}s before retrying.")
                }
                if (!prefs.verifyPin(pin)) {
                    handleFailedUnlockAttemptLocked(settings, now)
                    error("Incorrect PIN code")
                }
                prefs.resetFailedUnlockAttempts()
                val raw = prefs.unsealRootKey() ?: error("Biometric/PIN key unavailable. Use Master Password.")
                loadUnlockedWithRootKey(EncryptionKey(raw))
            }
            scheduleAutoSync()
        }
    }

    private suspend fun handleFailedUnlockAttemptLocked(settings: PassForgeSettings, now: Long) {
        val (attempts, _) = prefs.recordFailedUnlockAttempt(now)
        val wipeLimit = settings.wipeAfterFailedAttempts
        if (wipeLimit > 0 && attempts >= wipeLimit) {
            wipeVaultDataLocked()
            error("Max failed attempts ($wipeLimit) reached — local vault wiped.")
        }
    }

    private suspend fun wipeVaultDataLocked() {
        clearSensitiveKeys()
        db.wipeAll()
        prefs.setSealedRootKey(null)
        prefs.clearPin()
        prefs.setExtraPassword(null)
        prefs.setLockMode(AppLockMode.MasterPassword)
        prefs.setAutoSyncEnabled(false)
        prefs.resetFailedUnlockAttempts()
        _syncConflicts.value = emptyList()
        _breachCounts.value = emptyMap()
        _authState.value = VaultAuthState.NeedsSetup
    }

    suspend fun unlockWithBiometricSuccess(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            stateMutex.withLock {
                val raw = prefs.unsealRootKey() ?: error("Keystore key unavailable. Use Master Password.")
                prefs.resetFailedUnlockAttempts()
                loadUnlockedWithRootKey(EncryptionKey(raw))
            }
            scheduleAutoSync()
        }
    }

    fun lockVault() {
        syncScope.launch { lock() }
    }

    suspend fun lock() = withContext(Dispatchers.IO) {
        stateMutex.withLock {
            lockLocked()
        }
    }

    private suspend fun lockLocked() {
        clearSensitiveKeys()
        val settings = prefs.settingsFlow.first()
        _authState.value = if (db.getManifest() == null) {
            VaultAuthState.NeedsSetup
        } else {
            VaultAuthState.Locked(settings)
        }
    }

    suspend fun checkAutoLockOnResume() = withContext(Dispatchers.IO) {
        stateMutex.withLock {
            if (skipNextAutoLock) {
                skipNextAutoLock = false
                return@withLock
            }
            if (_authState.value !is VaultAuthState.Unlocked) return@withLock
            val settings = prefs.settingsFlow.first()
            if (settings.appLockMode == AppLockMode.None) return@withLock
            val bgAt = prefs.getBackgroundTimestamp()
            if (bgAt <= 0L) return@withLock
            val elapsedSec = (System.currentTimeMillis() - bgAt) / 1000L
            if (elapsedSec >= settings.autoLockSeconds) {
                lockLocked()
            }
        }
    }

    private fun clearSensitiveKeys() {
        rootKey?.clear()
        rootKey = null
        vaultKeys.values.forEach { it.clear() }
        vaultKeys.clear()
        folderKeys.values.forEach { it.clear() }
        folderKeys.clear()
        itemKeys.values.forEach { it.clear() }
        itemKeys.clear()
    }

    private fun loadUnlockedWithRootKey(newRoot: EncryptionKey) {
        clearSensitiveKeys()
        rootKey = newRoot

        val vaults = mutableListOf<Vault>()
        db.getAllVaults().filter { !it.deleted }.forEach { env ->
            runCatching { VaultCrypto.decryptVault(newRoot, env) }.onSuccess { (v, vKey) ->
                vaults.add(v)
                vaultKeys[v.id] = vKey
            }
        }

        val folders = mutableListOf<Folder>()
        db.getAllFolders().filter { !it.deleted }.forEach { env ->
            val vKey = vaultKeys[env.vaultId] ?: return@forEach
            runCatching { VaultCrypto.decryptFolder(vKey, env) }.onSuccess { (f, fKey) ->
                folders.add(f)
                folderKeys[f.id] = fKey
            }
        }

        val items = mutableListOf<VaultItem>()
        db.getAllItems().filter { !it.deleted }.forEach { env ->
            val parentKey = env.folderId?.let { folderKeys[it] } ?: vaultKeys[env.vaultId] ?: return@forEach
            runCatching { VaultCrypto.decryptItem(parentKey, env) }.onSuccess { (item, iKey) ->
                items.add(item)
                itemKeys[item.id] = iKey
            }
        }

        val rawHistory = db.getPasswordHistory()?.let { env ->
            runCatching { VaultCrypto.decryptPasswordHistory(newRoot, env) }.getOrDefault(emptyList())
        }.orEmpty()
        val twoWeeksAgo = System.currentTimeMillis() - 14L * 24L * 3600L * 1000L
        val validHistory = rawHistory.filter { it.createdAt >= twoWeeksAgo }

        _authState.value = VaultAuthState.Unlocked(
            vaults = vaults.sortedWith(compareByDescending<Vault> { it.isPrimary }.thenBy { it.name.lowercase() }),
            folders = folders.sortedBy { it.name.lowercase() },
            items = items.sortedByDescending { it.updatedAt },
            passwordHistory = validHistory.sortedByDescending { it.createdAt },
            securityReport = SecurityAnalyzer.analyze(items)
        )
    }

    private fun refreshUnlockedState() {
        val currentRoot = rootKey ?: return
        loadUnlockedWithRootKey(EncryptionKey(currentRoot.bytes()))
    }

    suspend fun createVault(name: String, description: String = "", colorHex: Long = 0xFF6D4AFFL): Result<Vault> =
        withContext(Dispatchers.IO) {
            runCatching {
                stateMutex.withLock {
                    val rk = rootKey ?: error("Vault locked")
                    val now = System.currentTimeMillis()
                    val vault = Vault(
                        id = UUID.randomUUID().toString(),
                        name = name.trim(),
                        description = description.trim(),
                        colorHex = colorHex,
                        isPrimary = false,
                        createdAt = now,
                        updatedAt = now
                    )
                    val (env, _) = VaultCrypto.encryptVault(rk, vault)
                    db.upsertVault(env)
                    refreshUnlockedState()
                    scheduleAutoSync()
                    vault
                }
            }
        }

    suspend fun updateVault(vault: Vault): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            stateMutex.withLock {
                val rk = rootKey ?: error("Vault locked")
                val updated = vault.copy(updatedAt = System.currentTimeMillis())
                val (env, _) = VaultCrypto.encryptVault(rk, updated, vaultKeys[vault.id])
                db.upsertVault(env)
                refreshUnlockedState()
                scheduleAutoSync()
            }
        }
    }

    suspend fun deleteVault(vaultId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            stateMutex.withLock {
                val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
                val target = state.vaults.firstOrNull { it.id == vaultId } ?: error("Vault not found")
                require(!target.isPrimary && state.vaults.size > 1) { "Cannot delete primary vault" }
                val now = System.currentTimeMillis()
                db.getAllItems().filter { it.vaultId == vaultId }.forEach { env ->
                    db.upsertItem(env.copy(deleted = true, updatedAt = now))
                }
                db.getAllFolders().filter { it.vaultId == vaultId }.forEach { env ->
                    db.upsertFolder(env.copy(deleted = true, updatedAt = now))
                }
                db.getAllVaults().firstOrNull { it.id == vaultId }?.let { env ->
                    db.upsertVault(env.copy(deleted = true, updatedAt = now))
                }
                refreshUnlockedState()
                scheduleAutoSync()
            }
        }
    }

    suspend fun createFolder(vaultId: String, name: String, parentFolderId: String? = null): Result<Folder> =
        withContext(Dispatchers.IO) {
            runCatching {
                stateMutex.withLock {
                    val vKey = vaultKeys[vaultId] ?: error("Vault key unavailable")
                    val now = System.currentTimeMillis()
                    val folder = Folder(
                        id = UUID.randomUUID().toString(),
                        vaultId = vaultId,
                        parentFolderId = parentFolderId,
                        name = name.trim(),
                        createdAt = now,
                        updatedAt = now
                    )
                    val (env, _) = VaultCrypto.encryptFolder(vKey, folder)
                    db.upsertFolder(env)
                    refreshUnlockedState()
                    scheduleAutoSync()
                    folder
                }
            }
        }

    suspend fun deleteFolder(folderId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            stateMutex.withLock {
                val now = System.currentTimeMillis()
                val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
                // Move items out of folder back to vault root before deleting folder
                state.items.filter { it.folderId == folderId }.forEach { item ->
                    saveItemLocked(item.copy(folderId = null), triggerRefreshAndSync = false)
                }
                db.getAllFolders().firstOrNull { it.id == folderId }?.let { env ->
                    db.upsertFolder(env.copy(deleted = true, updatedAt = now))
                }
                refreshUnlockedState()
                scheduleAutoSync()
            }
        }
    }

    suspend fun saveItem(item: VaultItem): Result<VaultItem> = withContext(Dispatchers.IO) {
        runCatching {
            stateMutex.withLock {
                saveItemLocked(item, triggerRefreshAndSync = true)
            }
        }
    }

    private fun saveItemLocked(item: VaultItem, triggerRefreshAndSync: Boolean = true): VaultItem {
        val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
        val existing = state.items.firstOrNull { it.id == item.id }
        val now = System.currentTimeMillis()
        val updated = if (existing != null) {
            val snapshot = ItemRevisionSnapshot(
                revision = existing.revision,
                title = existing.title,
                note = existing.note,
                content = existing.content,
                modifiedAt = existing.updatedAt,
                tags = existing.tags
            )
            item.copy(
                revision = existing.revision + 1L,
                revisions = (listOf(snapshot) + existing.revisions).take(25),
                updatedAt = now
            )
        } else {
            item.copy(createdAt = now, updatedAt = now)
        }
        val parentKey = updated.folderId?.let { folderKeys[it] } ?: vaultKeys[updated.vaultId]
            ?: error("Parent key unavailable")
        val (env, _) = VaultCrypto.encryptItem(parentKey, updated, itemKeys[updated.id])
        db.upsertItem(env)
        if (triggerRefreshAndSync) {
            refreshUnlockedState()
            scheduleAutoSync()
        }
        return updated
    }

    suspend fun togglePin(itemId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            stateMutex.withLock {
                val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
                val item = state.items.firstOrNull { it.id == itemId } ?: error("Item not found")
                saveItemLocked(item.copy(isPinned = !item.isPinned))
                Unit
            }
        }
    }

    suspend fun trashItem(itemId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            stateMutex.withLock {
                val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
                val item = state.items.firstOrNull { it.id == itemId } ?: error("Item not found")
                val now = System.currentTimeMillis()
                saveItemLocked(item.copy(isTrashed = true, trashedAt = now))
                Unit
            }
        }
    }

    suspend fun restoreItem(itemId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            stateMutex.withLock {
                val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
                val item = state.items.firstOrNull { it.id == itemId } ?: error("Item not found")
                saveItemLocked(item.copy(isTrashed = false, trashedAt = null))
                Unit
            }
        }
    }

    suspend fun deleteItemPermanently(itemId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            stateMutex.withLock {
                val now = System.currentTimeMillis()
                db.getAllItems().firstOrNull { it.id == itemId }?.let { env ->
                    db.upsertItem(env.copy(deleted = true, updatedAt = now))
                }
                refreshUnlockedState()
                scheduleAutoSync()
            }
        }
    }

    suspend fun emptyTrash(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            stateMutex.withLock {
                val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
                val now = System.currentTimeMillis()
                state.items.filter { it.isTrashed }.forEach { item ->
                    db.getAllItems().firstOrNull { it.id == item.id }?.let { env ->
                        db.upsertItem(env.copy(deleted = true, updatedAt = now))
                    }
                }
                refreshUnlockedState()
                scheduleAutoSync()
            }
        }
    }

    suspend fun toggleSecurityExclusion(itemId: String, exclusion: SecurityCheckExclusion): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                stateMutex.withLock {
                    val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
                    val item = state.items.firstOrNull { it.id == itemId } ?: error("Item not found")
                    val next = if (exclusion in item.exclusions) {
                        item.exclusions - exclusion
                    } else {
                        item.exclusions + exclusion
                    }
                    saveItemLocked(item.copy(exclusions = next))
                    Unit
                }
            }
        }

    suspend fun addAttachmentFromUri(itemId: String, uri: Uri): Result<AttachmentMeta> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (bytes, displayName) = readUriBytesBounded(uri, maxBytes = 25 * 1024 * 1024)
                val fileName = displayName?.takeIf { it.isNotBlank() } ?: "attachment.bin"
                val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                stateMutex.withLock {
                    val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
                    val item = state.items.firstOrNull { it.id == itemId } ?: error("Item not found")
                    val iKey = itemKeys[item.id] ?: error("Item key unavailable")
                    val (meta, chunks) = VaultCrypto.encryptAttachmentBytes(iKey, fileName, mime, bytes)
                    db.saveAttachmentChunks(meta.id, chunks)
                    saveItemLocked(item.copy(attachments = item.attachments + meta))
                    meta
                }
            }
        }

    suspend fun decryptAttachmentToCache(itemId: String, meta: AttachmentMeta): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val plainBytes = decryptAttachmentBytes(itemId, meta).getOrThrow()
                val cacheDir = File(context.cacheDir, "attachments").apply { mkdirs() }
                val safeName = meta.fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val outFile = File(cacheDir, "${meta.id}_$safeName")
                outFile.writeBytes(plainBytes)
                outFile
            }
        }

    suspend fun decryptAttachmentBytes(itemId: String, meta: AttachmentMeta): Result<ByteArray> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (iKey, chunks) = stateMutex.withLock {
                    val key = itemKeys[itemId] ?: error("Item key unavailable")
                    val data = db.loadAttachmentChunks(meta.id)
                    require(data.isNotEmpty()) { "Attachment data missing locally" }
                    EncryptionKey(key.bytes()) to data
                }
                try {
                    VaultCrypto.decryptAttachmentBytes(iKey, meta, chunks)
                } finally {
                    iKey.clear()
                }
            }
        }

    suspend fun batchTrashItems(itemIds: Set<String>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            stateMutex.withLock {
                val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
                val now = System.currentTimeMillis()
                var count = 0
                state.items.filter { it.id in itemIds && !it.isTrashed }.forEach { item ->
                    saveItemLocked(item.copy(isTrashed = true, trashedAt = now), triggerRefreshAndSync = false)
                    count++
                }
                refreshUnlockedState()
                scheduleAutoSync()
                count
            }
        }
    }

    suspend fun batchMoveItems(
        itemIds: Set<String>,
        targetVaultId: String,
        targetFolderId: String?
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            stateMutex.withLock {
                val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
                var count = 0
                state.items.filter { it.id in itemIds }.forEach { item ->
                    saveItemLocked(
                        item.copy(vaultId = targetVaultId, folderId = targetFolderId),
                        triggerRefreshAndSync = false
                    )
                    count++
                }
                refreshUnlockedState()
                scheduleAutoSync()
                count
            }
        }
    }

    suspend fun exportSingleItemEncrypted(itemId: String, backupPassword: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(backupPassword.length >= 4) { "Backup password must be at least 4 characters" }
                val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
                val item = state.items.firstOrNull { it.id == itemId } ?: error("Item not found")
                val vault = state.vaults.firstOrNull { it.id == item.vaultId }
                    ?: state.vaults.firstOrNull()
                    ?: error("Vault not found")
                ImportExportEngine.exportSingleItemEncrypted(vault, item, backupPassword.toCharArray())
            }
        }

    suspend fun recordGeneratedPassword(password: String) = withContext(Dispatchers.IO) {
        stateMutex.withLock {
            val rk = rootKey ?: return@withLock
            val state = _authState.value as? VaultAuthState.Unlocked ?: return@withLock
            val now = System.currentTimeMillis()
            val entry = PasswordHistoryEntry(UUID.randomUUID().toString(), password, now)
            val twoWeeksAgo = now - 14L * 24L * 3600L * 1000L
            val updated = (listOf(entry) + state.passwordHistory)
                .filter { it.createdAt >= twoWeeksAgo }
                .distinctBy { it.password }
                .take(50)
            db.savePasswordHistory(VaultCrypto.encryptPasswordHistory(rk, updated, now))
            refreshUnlockedState()
            scheduleAutoSync()
        }
    }

    suspend fun clearPasswordHistory() = withContext(Dispatchers.IO) {
        stateMutex.withLock {
            val rk = rootKey ?: return@withLock
            db.savePasswordHistory(VaultCrypto.encryptPasswordHistory(rk, emptyList()))
            refreshUnlockedState()
            scheduleAutoSync()
        }
    }

    suspend fun changeMasterPassword(newPassword: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(newPassword.length >= 8) { "Master password must be at least 8 characters" }
            stateMutex.withLock {
                val rk = rootKey ?: error("Locked")
                val oldManifest = db.getManifest() ?: error("Manifest missing")
                val newManifest = VaultCrypto.changeMasterPassword(newPassword.toCharArray(), rk, oldManifest)
                db.saveManifest(newManifest)
            }
            scheduleAutoSync()
        }
    }

    suspend fun syncWithGit(): Result<String> = withContext(Dispatchers.IO) {
        gitSyncMutex.withLock {
            runCatching {
                val config = prefs.loadGitSyncConfig()
                require(config.remoteUrl.isNotBlank()) { "Configure a Git remote URL in Settings first" }

                val localSnapshot = stateMutex.withLock {
                    val manifest = db.getManifest() ?: error("Vault not initialized")
                    EncryptedSyncSnapshot(
                        manifest = manifest,
                        vaults = db.getAllVaults(),
                        folders = db.getAllFolders(),
                        items = db.getAllItems(),
                        passwordHistory = db.getPasswordHistory(),
                        attachmentChunks = db.loadAllAttachmentChunks()
                    )
                }
                val settings = prefs.settingsFlow.first()
                val result = GitSyncEngine.syncWithRemote(
                    repoDir = db.gitRepoDir(),
                    localSnapshot = localSnapshot,
                    config = config,
                    lastSyncAt = settings.lastGitSyncAt
                ).getOrThrow()

                stateMutex.withLock {
                    persistSnapshotToDb(result.mergedSnapshot)
                    if (result.conflicts.isNotEmpty()) {
                        _syncConflicts.value = result.conflicts.mapNotNull { rec ->
                            val localItem = decryptEnvelopeForPreview(rec.localEnvelope)
                            val remoteItem = decryptEnvelopeForPreview(rec.remoteEnvelope)
                            ResolvedSyncConflict(
                                itemId = rec.itemId,
                                title = (remoteItem ?: localItem)?.title ?: "Encrypted Item",
                                localEnvelope = rec.localEnvelope,
                                remoteEnvelope = rec.remoteEnvelope,
                                localItem = localItem,
                                remoteItem = remoteItem
                            )
                        }
                    }
                    if (rootKey != null) refreshUnlockedState()
                }
                val activeCount = result.mergedSnapshot.items.count { !it.deleted }
                val conflictNote = if (result.conflicts.isNotEmpty()) {
                    " • ${result.conflicts.size} conflict(s) to review"
                } else ""
                val msg = if (result.pushedFiles > 0) {
                    "Pushed ${result.pushedFiles} encrypted files ($activeCount items)$conflictNote"
                } else {
                    "Private repo up to date ($activeCount items)$conflictNote"
                }
                prefs.recordGitSyncStatus(System.currentTimeMillis(), msg)
                msg
            }.onFailure { err ->
                prefs.recordGitSyncStatus(System.currentTimeMillis(), "Sync error: ${err.message}")
            }
        }
    }

    private fun decryptEnvelopeForPreview(env: EncryptedItemEnvelope): VaultItem? {
        val parentKey = env.folderId?.let { folderKeys[it] } ?: vaultKeys[env.vaultId] ?: return null
        return runCatching { VaultCrypto.decryptItem(parentKey, env).first }.getOrNull()
    }

    suspend fun resolveSyncConflict(itemId: String, decision: ConflictDecision): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val conflict = _syncConflicts.value.firstOrNull { it.itemId == itemId } ?: return@runCatching
                stateMutex.withLock {
                    when (decision) {
                        ConflictDecision.KeepLocal -> {
                            conflict.localItem?.let {
                                saveItemLocked(it.copy(updatedAt = System.currentTimeMillis()), triggerRefreshAndSync = false)
                            } ?: db.upsertItem(conflict.localEnvelope.copy(updatedAt = System.currentTimeMillis()))
                        }
                        ConflictDecision.KeepRemote -> {
                            conflict.remoteItem?.let {
                                saveItemLocked(it.copy(updatedAt = System.currentTimeMillis()), triggerRefreshAndSync = false)
                            } ?: db.upsertItem(conflict.remoteEnvelope.copy(updatedAt = System.currentTimeMillis()))
                        }
                        ConflictDecision.KeepBoth -> {
                            conflict.remoteItem?.let {
                                saveItemLocked(it.copy(updatedAt = System.currentTimeMillis()), triggerRefreshAndSync = false)
                            }
                            conflict.localItem?.let { local ->
                                val duplicate = local.copy(
                                    id = UUID.randomUUID().toString(),
                                    title = "${local.title} (Local copy)",
                                    revision = 1L,
                                    revisions = emptyList(),
                                    updatedAt = System.currentTimeMillis()
                                )
                                saveItemLocked(duplicate, triggerRefreshAndSync = false)
                            }
                        }
                    }
                    _syncConflicts.value = _syncConflicts.value.filterNot { it.itemId == itemId }
                    refreshUnlockedState()
                    scheduleAutoSync()
                }
            }
        }

    private fun persistSnapshotToDb(snapshot: EncryptedSyncSnapshot) {
        db.runInTransaction {
            db.saveManifest(snapshot.manifest)
            snapshot.vaults.forEach { db.upsertVault(it) }
            snapshot.folders.forEach { db.upsertFolder(it) }
            snapshot.items.forEach { db.upsertItem(it) }
            snapshot.passwordHistory?.let { db.savePasswordHistory(it) }
        }
        snapshot.attachmentChunks.forEach { (id, parts) ->
            db.saveAttachmentChunks(id, parts)
        }
    }

    suspend fun runBreachChecks(): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
            val activeLogins = state.items.filter {
                !it.isTrashed &&
                    it.content is ItemContent.Login &&
                    SecurityCheckExclusion.SkipCompromisedPassword !in it.exclusions
            }
            val uniquePasswords = activeLogins
                .map { (it.content as ItemContent.Login).password }
                .filter { it.isNotBlank() }
                .distinct()
            val countsByPassword = mutableMapOf<String, Int>()
            for (pw in uniquePasswords) {
                countsByPassword[pw] = SecurityAnalyzer.checkPasswordPwnedCount(pw).getOrThrow()
            }
            val map = mutableMapOf<String, Int>()
            var compromisedCount = 0
            for (item in activeLogins) {
                val pw = (item.content as ItemContent.Login).password
                if (pw.isBlank()) continue
                val count = countsByPassword[pw] ?: 0
                map[item.id] = count
                if (count > 0) compromisedCount++
            }
            _breachCounts.value = map
            compromisedCount
        }
    }

    suspend fun exportEncryptedBackup(backupPassword: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(backupPassword.length >= 4) { "Backup password must be at least 4 characters" }
            val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
            ImportExportEngine.exportEncrypted(
                PlainBackupBundle(
                    exportedAt = System.currentTimeMillis(),
                    vaults = state.vaults,
                    folders = state.folders,
                    items = state.items
                ),
                backupPassword.toCharArray()
            )
        }
    }

    suspend fun exportToUri(
        uri: Uri,
        format: ExportFormat,
        backupPassword: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val state = _authState.value as? VaultAuthState.Unlocked ?: error("Vault is locked")
            val text = when (format) {
                ExportFormat.PassForgeEncrypted -> {
                    val pw = backupPassword.orEmpty()
                    require(pw.length >= 4) { "Backup password must be at least 4 characters" }
                    ImportExportEngine.exportEncrypted(
                        PlainBackupBundle(
                            exportedAt = System.currentTimeMillis(),
                            vaults = state.vaults,
                            folders = state.folders,
                            items = state.items
                        ),
                        pw.toCharArray()
                    )
                }
                ExportFormat.PassForgeJson -> ImportExportEngine.exportJson(
                    PlainBackupBundle(
                        exportedAt = System.currentTimeMillis(),
                        vaults = state.vaults,
                        folders = state.folders,
                        items = state.items
                    )
                )
                ExportFormat.Csv -> ImportExportEngine.exportCsv(state.items)
            }
            val out = runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
                ?: context.contentResolver.openOutputStream(uri)
                ?: error("Could not open selected destination for writing")
            out.use { it.write(text.encodeToByteArray()) }
            val exportedCount = if (format == ExportFormat.Csv) {
                state.items.count { !it.isTrashed && it.content is ItemContent.Login }
            } else {
                state.items.size
            }
            "Exported $exportedCount item(s) to ${format.extensionLabel}."
        }
    }

    suspend fun inspectImportUri(uri: Uri): Result<ImportFormat> = withContext(Dispatchers.IO) {
        runCatching {
            val (bytes, name) = readUriBytesBounded(uri)
            ImportExportEngine.inspectNeedsPassword(bytes, name).getOrThrow()
        }
    }

    suspend fun importFromUri(
        uri: Uri,
        targetVaultId: String,
        password: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val (bytes, name) = readUriBytesBounded(uri)
            val result = ImportExportEngine.importAuto(
                rawBytes = bytes,
                targetVaultId = targetVaultId,
                password = password,
                fileName = name
            ).getOrThrow()
            val (importedItems, importedFolders) = stateMutex.withLock {
                persistPlainBundleBatch(result.bundle, targetVaultId)
            }
            val folderNote = if (importedFolders > 0) " and $importedFolders folder(s)" else ""
            "Imported $importedItems item(s)$folderNote (${result.format.displayName})."
        }
    }

    suspend fun importPlainBundle(
        bundle: PlainBackupBundle,
        targetVaultId: String,
        formatLabel: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val (importedItems, importedFolders) = stateMutex.withLock {
                persistPlainBundleBatch(bundle, targetVaultId)
            }
            val folderNote = if (importedFolders > 0) " and $importedFolders folder(s)" else ""
            "Imported $importedItems item(s)$folderNote ($formatLabel)."
        }
    }

    suspend fun importEncryptedBackup(jsonText: String, backupPassword: String): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bundle = ImportExportEngine.importEncrypted(jsonText, backupPassword.toCharArray()).getOrThrow()
                stateMutex.withLock {
                    val current = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
                    val fallbackVaultId = current.vaults.firstOrNull { it.isPrimary }?.id
                        ?: current.vaults.firstOrNull()?.id
                        ?: error("No vault available")
                    persistPlainBundleBatch(bundle, fallbackVaultId).first
                }
            }
        }

    suspend fun importCsvIntoVault(csvText: String, targetVaultId: String): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val result = ImportExportEngine.importAuto(
                    rawBytes = csvText.encodeToByteArray(),
                    targetVaultId = targetVaultId,
                    fileName = "import.csv"
                ).getOrThrow()
                stateMutex.withLock {
                    persistPlainBundleBatch(result.bundle, targetVaultId).first
                }
            }
        }

    private fun readUriBytesBounded(uri: Uri, maxBytes: Int = 32 * 1024 * 1024): Pair<ByteArray, String?> {
        var displayName: String? = null
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && nameIdx >= 0) {
                    displayName = cursor.getString(nameIdx)
                }
            }
        }
        val input = context.contentResolver.openInputStream(uri)
            ?: error("Could not read selected file")
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        input.use { stream ->
            while (true) {
                val n = stream.read(buf)
                if (n <= 0) break
                total += n
                require(total <= maxBytes) { "Selected file exceeds ${maxBytes / (1024 * 1024)} MiB size limit" }
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray() to displayName
    }

    private fun persistPlainBundleBatch(
        bundle: PlainBackupBundle,
        fallbackVaultId: String
    ): Pair<Int, Int> {
        val rk = rootKey ?: error("Vault is locked")
        val current = _authState.value as? VaultAuthState.Unlocked ?: error("Vault is locked")
        val existingPrimaryIds = current.vaults.filter { it.isPrimary }.map { it.id }.toSet()

        val tempVaultKeys = mutableMapOf<String, EncryptionKey>()
        val tempFolderKeys = mutableMapOf<String, EncryptionKey>()
        vaultKeys.forEach { (id, key) -> tempVaultKeys[id] = key }
        folderKeys.forEach { (id, key) -> tempFolderKeys[id] = key }

        val newlyCreatedKeys = mutableListOf<EncryptionKey>()
        var folderCount = 0
        var itemCount = 0
        return try {
            db.runInTransaction {
                bundle.vaults.forEach { v ->
                    val targetVault = v.copy(isPrimary = v.id in existingPrimaryIds)
                    val existingKey = tempVaultKeys[targetVault.id]
                    val (env, key) = VaultCrypto.encryptVault(rk, targetVault, existingKey)
                    if (existingKey == null) {
                        tempVaultKeys[targetVault.id] = key
                        newlyCreatedKeys.add(key)
                    }
                    db.upsertVault(env)
                }

                bundle.folders.forEach { f ->
                    val resolvedVaultId = if (tempVaultKeys.containsKey(f.vaultId)) f.vaultId else fallbackVaultId
                    val vKey = tempVaultKeys[resolvedVaultId] ?: return@forEach
                    val adjusted = if (resolvedVaultId == f.vaultId) f else f.copy(vaultId = resolvedVaultId)
                    val existingKey = tempFolderKeys[adjusted.id]
                    val (env, fKey) = VaultCrypto.encryptFolder(vKey, adjusted, existingKey)
                    if (existingKey == null) {
                        tempFolderKeys[adjusted.id] = fKey
                        newlyCreatedKeys.add(fKey)
                    }
                    db.upsertFolder(env)
                    folderCount++
                }

                bundle.items.forEach { item ->
                    val resolvedVaultId = if (tempVaultKeys.containsKey(item.vaultId)) item.vaultId else fallbackVaultId
                    val resolvedFolderId = item.folderId?.takeIf { tempFolderKeys.containsKey(it) }
                    val parentKey = resolvedFolderId?.let { tempFolderKeys[it] } ?: tempVaultKeys[resolvedVaultId]
                        ?: return@forEach
                    val adjusted = item.copy(vaultId = resolvedVaultId, folderId = resolvedFolderId)
                    val existingItemKey = itemKeys[adjusted.id]
                    val (env, iKey) = VaultCrypto.encryptItem(parentKey, adjusted, existingItemKey)
                    if (existingItemKey == null) {
                        newlyCreatedKeys.add(iKey)
                    }
                    db.upsertItem(env)
                    itemCount++
                }
            }

            refreshUnlockedState()
            scheduleAutoSync()
            itemCount to folderCount
        } finally {
            newlyCreatedKeys.forEach { it.clear() }
        }
    }

    suspend fun exportCsv(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
            ImportExportEngine.exportCsv(state.items)
        }
    }

    fun findAutofillMatches(packageName: String?, webDomain: String?): List<VaultItem> {
        val state = _authState.value as? VaultAuthState.Unlocked ?: return emptyList()
        val domain = DomainMatcher.extractHost(webDomain)
        val pkg = packageName?.lowercase()
        return state.items.filter { item ->
            if (item.isTrashed || item.content !is ItemContent.Login) return@filter false
            val login = item.content as ItemContent.Login
            val domainMatch = domain != null && login.websites.any { site ->
                DomainMatcher.hostsMatch(site, domain)
            }
            val pkgMatch = pkg != null && login.packageNames.any { it.equals(pkg, ignoreCase = true) }
            domainMatch || pkgMatch
        }
    }

    fun findCreditCards(): List<VaultItem> {
        val state = _authState.value as? VaultAuthState.Unlocked ?: return emptyList()
        return state.items.filter { !it.isTrashed && it.content is ItemContent.CreditCard }
    }

    fun findIdentities(): List<VaultItem> {
        val state = _authState.value as? VaultAuthState.Unlocked ?: return emptyList()
        return state.items.filter { !it.isTrashed && it.content is ItemContent.Identity }
    }

    fun findPasskeyMatches(rpId: String, allowedCredentialIds: Set<String> = emptySet()): List<Pair<VaultItem, com.passforge.core.domain.PasskeyRecord>> {
        val state = _authState.value as? VaultAuthState.Unlocked ?: return emptyList()
        val normRp = DomainMatcher.extractHost(rpId).orEmpty()
        val out = mutableListOf<Pair<VaultItem, com.passforge.core.domain.PasskeyRecord>>()
        state.items.filter { !it.isTrashed && it.content is ItemContent.Login }.forEach { item ->
            val login = item.content as ItemContent.Login
            login.passkeys.forEach { pk ->
                val rpMatch = normRp.isBlank() || DomainMatcher.hostsMatch(pk.rpId, normRp)
                val idMatch = allowedCredentialIds.isEmpty() || pk.credentialId in allowedCredentialIds
                if (rpMatch && idMatch) out.add(item to pk)
            }
        }
        return out
    }

    suspend fun testAliasRelay(): Result<String> = withContext(Dispatchers.IO) {
        val cfg = prefs.loadAliasRelayConfig()
        EmailAliasRelayEngine.testConnection(cfg)
    }

    suspend fun createForwardedAlias(prefixHint: String, note: String = ""): Result<RelayAliasResult> =
        withContext(Dispatchers.IO) {
            val settings = prefs.settingsFlow.first()
            val cfg = prefs.loadAliasRelayConfig()
            EmailAliasRelayEngine.createAlias(cfg, prefixHint, settings.aliasDefaultDomain, note)
        }

    suspend fun toggleAliasActive(item: VaultItem, targetEnabled: Boolean): Result<VaultItem> =
        withContext(Dispatchers.IO) {
            runCatching {
                val alias = item.content as? ItemContent.Alias ?: error("Not an alias item")
                val finalEnabled = if (alias.relayProvider.isNotBlank() && alias.relayAliasId.isNotBlank()) {
                    val cfg = prefs.loadAliasRelayConfig()
                    val provider = runCatching { AliasRelayProvider.valueOf(alias.relayProvider) }.getOrNull()
                    if (provider != null && cfg.provider == provider && cfg.isRemoteRelayConfigured) {
                        EmailAliasRelayEngine.setAliasEnabled(cfg, alias.relayAliasId, targetEnabled).getOrThrow()
                    } else {
                        targetEnabled
                    }
                } else {
                    targetEnabled
                }
                val updated = item.copy(content = alias.copy(isEnabled = finalEnabled))
                saveItem(updated).getOrThrow()
            }
        }
}
