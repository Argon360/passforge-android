package com.passforge.app.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.passforge.core.crypto.EncryptionKey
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
import com.passforge.core.transfer.ImportExportEngine
import com.passforge.core.transfer.PlainBackupBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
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

class VaultRepository(
    private val context: Context,
    val db: EncryptedVaultDatabase,
    val prefs: AppPreferences
) {
    private val _authState = MutableStateFlow<VaultAuthState>(VaultAuthState.Loading)
    val authState: StateFlow<VaultAuthState> = _authState.asStateFlow()

    private val _breachCounts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val breachCounts: StateFlow<Map<String, Int>> = _breachCounts.asStateFlow()

    private var rootKey: EncryptionKey? = null
    private val vaultKeys = mutableMapOf<String, EncryptionKey>()
    private val folderKeys = mutableMapOf<String, EncryptionKey>()
    private val itemKeys = mutableMapOf<String, EncryptionKey>()

    suspend fun initialize() = withContext(Dispatchers.IO) {
        val manifest = db.getManifest()
        if (manifest == null) {
            _authState.value = VaultAuthState.NeedsSetup
            return@withContext
        }
        val settings = prefs.settingsFlow.first()
        if (settings.appLockMode == AppLockMode.None) {
            val unsealed = prefs.unsealRootKey()
            if (unsealed != null) {
                loadUnlockedWithRootKey(EncryptionKey(unsealed))
                return@withContext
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
            persistSnapshotToDb(pullRes)
            prefs.saveGitConfig(config.remoteUrl, config.branch, config.username, config.token)
            prefs.setSealedRootKey(unlockedRoot.bytes())
            prefs.recordGitSyncStatus(System.currentTimeMillis(), "Restored from Git")
            loadUnlockedWithRootKey(unlockedRoot)
        }
    }

    suspend fun unlockWithMasterPassword(
        masterPassword: String,
        extraPassword: String = ""
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val manifest = db.getManifest() ?: error("Vault is not initialized")
            val settings = prefs.settingsFlow.first()
            if (settings.hasExtraPassword) {
                require(prefs.verifyExtraPassword(extraPassword)) { "Incorrect extra password" }
            }
            val unlocked = VaultCrypto.unlockRootKey(masterPassword.toCharArray(), manifest)
            prefs.setSealedRootKey(unlocked.bytes())
            loadUnlockedWithRootKey(unlocked)
        }
    }

    suspend fun unlockWithPin(pin: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(prefs.verifyPin(pin)) { "Incorrect PIN code" }
            val raw = prefs.unsealRootKey() ?: error("Biometric/PIN key unavailable. Use Master Password.")
            loadUnlockedWithRootKey(EncryptionKey(raw))
        }
    }

    suspend fun unlockWithBiometricSuccess(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = prefs.unsealRootKey() ?: error("Keystore key unavailable. Use Master Password.")
            loadUnlockedWithRootKey(EncryptionKey(raw))
        }
    }

    suspend fun lock() = withContext(Dispatchers.IO) {
        clearSensitiveKeys()
        val settings = prefs.settingsFlow.first()
        _authState.value = if (db.getManifest() == null) {
            VaultAuthState.NeedsSetup
        } else {
            VaultAuthState.Locked(settings)
        }
    }

    suspend fun checkAutoLockOnResume() = withContext(Dispatchers.IO) {
        if (_authState.value !is VaultAuthState.Unlocked) return@withContext
        val settings = prefs.settingsFlow.first()
        if (settings.appLockMode == AppLockMode.None) return@withContext
        val bgAt = prefs.getBackgroundTimestamp()
        if (bgAt <= 0L) return@withContext
        val elapsedSec = (System.currentTimeMillis() - bgAt) / 1000L
        if (elapsedSec >= settings.autoLockSeconds) {
            lock()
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
                vault
            }
        }

    suspend fun updateVault(vault: Vault): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val rk = rootKey ?: error("Vault locked")
            val updated = vault.copy(updatedAt = System.currentTimeMillis())
            val (env, _) = VaultCrypto.encryptVault(rk, updated, vaultKeys[vault.id])
            db.upsertVault(env)
            refreshUnlockedState()
        }
    }

    suspend fun deleteVault(vaultId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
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
        }
    }

    suspend fun createFolder(vaultId: String, name: String, parentFolderId: String? = null): Result<Folder> =
        withContext(Dispatchers.IO) {
            runCatching {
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
                folder
            }
        }

    suspend fun deleteFolder(folderId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val now = System.currentTimeMillis()
            val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
            // Move items out of folder back to vault root before deleting folder
            state.items.filter { it.folderId == folderId }.forEach { item ->
                saveItem(item.copy(folderId = null))
            }
            db.getAllFolders().firstOrNull { it.id == folderId }?.let { env ->
                db.upsertFolder(env.copy(deleted = true, updatedAt = now))
            }
            refreshUnlockedState()
        }
    }

    suspend fun saveItem(item: VaultItem): Result<VaultItem> = withContext(Dispatchers.IO) {
        runCatching {
            val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
            val existing = state.items.firstOrNull { it.id == item.id }
            val now = System.currentTimeMillis()
            val updated = if (existing != null) {
                val snapshot = ItemRevisionSnapshot(
                    revision = existing.revision,
                    title = existing.title,
                    note = existing.note,
                    content = existing.content,
                    modifiedAt = existing.updatedAt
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
            refreshUnlockedState()
            updated
        }
    }

    suspend fun togglePin(itemId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
            val item = state.items.firstOrNull { it.id == itemId } ?: error("Item not found")
            saveItem(item.copy(isPinned = !item.isPinned)).getOrThrow()
            Unit
        }
    }

    suspend fun trashItem(itemId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
            val item = state.items.firstOrNull { it.id == itemId } ?: error("Item not found")
            val now = System.currentTimeMillis()
            saveItem(item.copy(isTrashed = true, trashedAt = now)).getOrThrow()
            Unit
        }
    }

    suspend fun restoreItem(itemId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
            val item = state.items.firstOrNull { it.id == itemId } ?: error("Item not found")
            saveItem(item.copy(isTrashed = false, trashedAt = null)).getOrThrow()
            Unit
        }
    }

    suspend fun deleteItemPermanently(itemId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val now = System.currentTimeMillis()
            db.getAllItems().firstOrNull { it.id == itemId }?.let { env ->
                db.upsertItem(env.copy(deleted = true, updatedAt = now))
            }
            refreshUnlockedState()
        }
    }

    suspend fun emptyTrash(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
            val now = System.currentTimeMillis()
            state.items.filter { it.isTrashed }.forEach { item ->
                db.getAllItems().firstOrNull { it.id == item.id }?.let { env ->
                    db.upsertItem(env.copy(deleted = true, updatedAt = now))
                }
            }
            refreshUnlockedState()
        }
    }

    suspend fun toggleSecurityExclusion(itemId: String, exclusion: SecurityCheckExclusion): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
                val item = state.items.firstOrNull { it.id == itemId } ?: error("Item not found")
                val next = if (exclusion in item.exclusions) {
                    item.exclusions - exclusion
                } else {
                    item.exclusions + exclusion
                }
                saveItem(item.copy(exclusions = next)).getOrThrow()
                Unit
            }
        }

    suspend fun addAttachmentFromUri(itemId: String, uri: Uri): Result<AttachmentMeta> =
        withContext(Dispatchers.IO) {
            runCatching {
                val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
                val item = state.items.firstOrNull { it.id == itemId } ?: error("Item not found")
                val iKey = itemKeys[item.id] ?: error("Item key unavailable")

                var fileName = "attachment.bin"
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (cursor.moveToFirst() && nameIdx >= 0) {
                        fileName = cursor.getString(nameIdx) ?: fileName
                    }
                }
                val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("Could not read file")

                val (meta, chunks) = VaultCrypto.encryptAttachmentBytes(iKey, fileName, mime, bytes)
                db.saveAttachmentChunks(meta.id, chunks)
                saveItem(item.copy(attachments = item.attachments + meta)).getOrThrow()
                meta
            }
        }

    suspend fun decryptAttachmentToCache(itemId: String, meta: AttachmentMeta): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val iKey = itemKeys[itemId] ?: error("Item key unavailable")
                val chunks = db.loadAttachmentChunks(meta.id)
                require(chunks.isNotEmpty()) { "Attachment data missing locally" }
                val plainBytes = VaultCrypto.decryptAttachmentBytes(iKey, meta, chunks)
                val cacheDir = File(context.cacheDir, "attachments").apply { mkdirs() }
                val outFile = File(cacheDir, "${meta.id}_${meta.fileName}")
                outFile.writeBytes(plainBytes)
                outFile
            }
        }

    suspend fun recordGeneratedPassword(password: String) = withContext(Dispatchers.IO) {
        val rk = rootKey ?: return@withContext
        val state = _authState.value as? VaultAuthState.Unlocked ?: return@withContext
        val now = System.currentTimeMillis()
        val entry = PasswordHistoryEntry(UUID.randomUUID().toString(), password, now)
        val twoWeeksAgo = now - 14L * 24L * 3600L * 1000L
        val updated = (listOf(entry) + state.passwordHistory)
            .filter { it.createdAt >= twoWeeksAgo }
            .distinctBy { it.password }
            .take(50)
        db.savePasswordHistory(VaultCrypto.encryptPasswordHistory(rk, updated, now))
        refreshUnlockedState()
    }

    suspend fun clearPasswordHistory() = withContext(Dispatchers.IO) {
        val rk = rootKey ?: return@withContext
        db.savePasswordHistory(VaultCrypto.encryptPasswordHistory(rk, emptyList()))
        refreshUnlockedState()
    }

    suspend fun changeMasterPassword(newPassword: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(newPassword.length >= 8) { "Master password must be at least 8 characters" }
            val rk = rootKey ?: error("Locked")
            val oldManifest = db.getManifest() ?: error("Manifest missing")
            val newManifest = VaultCrypto.changeMasterPassword(newPassword.toCharArray(), rk, oldManifest)
            db.saveManifest(newManifest)
        }
    }

    suspend fun syncWithGit(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val manifest = db.getManifest() ?: error("Vault not initialized")
            val config = prefs.loadGitSyncConfig()
            require(config.remoteUrl.isNotBlank()) { "Configure a Git remote URL in Settings first" }

            val localSnapshot = EncryptedSyncSnapshot(
                manifest = manifest,
                vaults = db.getAllVaults(),
                folders = db.getAllFolders(),
                items = db.getAllItems(),
                passwordHistory = db.getPasswordHistory(),
                attachmentChunks = db.loadAllAttachmentChunks()
            )
            val result = GitSyncEngine.syncWithRemote(
                repoDir = db.gitRepoDir(),
                localSnapshot = localSnapshot,
                config = config
            ).getOrThrow()

            persistSnapshotToDb(result.mergedSnapshot)
            if (rootKey != null) refreshUnlockedState()
            val activeCount = result.mergedSnapshot.items.count { !it.deleted }
            val msg = if (result.pushedFiles > 0) {
                "Pushed ${result.pushedFiles} encrypted files ($activeCount items)"
            } else {
                "Private repo up to date ($activeCount items)"
            }
            prefs.recordGitSyncStatus(System.currentTimeMillis(), msg)
            msg
        }.onFailure { err ->
            prefs.recordGitSyncStatus(System.currentTimeMillis(), "Sync error: ${err.message}")
        }
    }

    private fun persistSnapshotToDb(snapshot: EncryptedSyncSnapshot) {
        db.saveManifest(snapshot.manifest)
        snapshot.vaults.forEach { db.upsertVault(it) }
        snapshot.folders.forEach { db.upsertFolder(it) }
        snapshot.items.forEach { db.upsertItem(it) }
        snapshot.passwordHistory?.let { db.savePasswordHistory(it) }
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
            val map = mutableMapOf<String, Int>()
            var compromisedCount = 0
            for (item in activeLogins) {
                val pw = (item.content as ItemContent.Login).password
                if (pw.isBlank()) continue
                val count = SecurityAnalyzer.checkPasswordPwnedCount(pw).getOrElse { 0 }
                map[item.id] = count
                if (count > 0) compromisedCount++
            }
            _breachCounts.value = map
            compromisedCount
        }
    }

    fun exportEncryptedBackup(backupPassword: String): Result<String> = runCatching {
        require(backupPassword.length >= 4) { "Backup password too short" }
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

    suspend fun importEncryptedBackup(jsonText: String, backupPassword: String): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bundle = ImportExportEngine.importEncrypted(jsonText, backupPassword.toCharArray()).getOrThrow()
                val rk = rootKey ?: error("Locked")
                val current = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
                val existingVaultIds = current.vaults.map { it.id }.toSet()

                bundle.vaults.forEach { v ->
                    val targetVault = if (v.id in existingVaultIds) v.copy(isPrimary = false) else v.copy(isPrimary = false)
                    val (env, _) = VaultCrypto.encryptVault(rk, targetVault, vaultKeys[targetVault.id])
                    db.upsertVault(env)
                }
                refreshUnlockedState()
                bundle.folders.forEach { f ->
                    val vKey = vaultKeys[f.vaultId] ?: return@forEach
                    val (env, _) = VaultCrypto.encryptFolder(vKey, f, folderKeys[f.id])
                    db.upsertFolder(env)
                }
                refreshUnlockedState()
                bundle.items.forEach { item ->
                    val parentKey = item.folderId?.let { folderKeys[it] } ?: vaultKeys[item.vaultId] ?: return@forEach
                    val (env, _) = VaultCrypto.encryptItem(parentKey, item, itemKeys[item.id])
                    db.upsertItem(env)
                }
                refreshUnlockedState()
                bundle.items.size
            }
        }

    suspend fun importCsvIntoVault(csvText: String, targetVaultId: String): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val imported = ImportExportEngine.importCsv(csvText, targetVaultId)
                imported.forEach { saveItem(it).getOrThrow() }
                imported.size
            }
        }

    fun exportCsv(): Result<String> = runCatching {
        val state = _authState.value as? VaultAuthState.Unlocked ?: error("Locked")
        ImportExportEngine.exportCsv(state.items)
    }

    fun findAutofillMatches(packageName: String?, webDomain: String?): List<VaultItem> {
        val state = _authState.value as? VaultAuthState.Unlocked ?: return emptyList()
        val domain = webDomain?.lowercase()?.removePrefix("www.")
        val pkg = packageName?.lowercase()
        return state.items.filter { item ->
            if (item.isTrashed || item.content !is ItemContent.Login) return@filter false
            val login = item.content as ItemContent.Login
            val domainMatch = domain != null && login.websites.any { site ->
                val clean = site.lowercase()
                    .removePrefix("https://")
                    .removePrefix("http://")
                    .removePrefix("www.")
                    .substringBefore("/")
                clean.contains(domain) || domain.contains(clean)
            }
            val pkgMatch = pkg != null && login.packageNames.any { it.equals(pkg, ignoreCase = true) }
            domainMatch || pkgMatch
        }
    }

    fun findCreditCards(): List<VaultItem> {
        val state = _authState.value as? VaultAuthState.Unlocked ?: return emptyList()
        return state.items.filter { !it.isTrashed && it.content is ItemContent.CreditCard }
    }
}
