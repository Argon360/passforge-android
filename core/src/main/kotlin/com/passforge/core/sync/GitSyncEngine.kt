package com.passforge.core.sync

import com.passforge.core.crypto.EncryptedFolderEnvelope
import com.passforge.core.crypto.EncryptedItemEnvelope
import com.passforge.core.crypto.EncryptedPasswordHistoryEnvelope
import com.passforge.core.crypto.EncryptedVaultEnvelope
import com.passforge.core.crypto.VaultManifest
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import java.io.File

data class GitSyncConfig(
    val remoteUrl: String,
    val branch: String = "main",
    val username: String = "git",
    val token: String = "",
    val authorName: String = "PassForge Sync",
    val authorEmail: String = "sync@passforge.local"
)

data class EncryptedSyncSnapshot(
    val manifest: VaultManifest,
    val vaults: List<EncryptedVaultEnvelope>,
    val folders: List<EncryptedFolderEnvelope>,
    val items: List<EncryptedItemEnvelope>,
    val passwordHistory: EncryptedPasswordHistoryEnvelope? = null,
    val attachmentChunks: Map<String, List<ByteArray>> = emptyMap()
)

data class GitSyncResult(
    val pulledFiles: Int,
    val pushedFiles: Int,
    val mergedSnapshot: EncryptedSyncSnapshot,
    val commitMessage: String
)

/**
 * Syncs exclusively AES-256-GCM encrypted envelopes and blobs with a private Git repository.
 * No plaintext vault names, item titles, passwords, or attachments are ever written to Git.
 */
object GitSyncEngine {

    private val syncJson = kotlinx.serialization.json.Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun syncWithRemote(
        repoDir: File,
        localSnapshot: EncryptedSyncSnapshot,
        config: GitSyncConfig
    ): Result<GitSyncResult> = runCatching {
        val creds = if (config.token.isNotBlank()) {
            UsernamePasswordCredentialsProvider(config.username.ifBlank { "git" }, config.token)
        } else null

        val branchRef = "refs/heads/${config.branch}"
        val git = openOrCloneRepo(repoDir, config, creds, branchRef)
        git.use { g ->
            var pulledCount = 0
            if (hasOriginRemote(g) && remoteHasBranch(g, branchRef, creds)) {
                val pullCmd = g.pull()
                    .setRemote("origin")
                    .setRemoteBranchName(config.branch)
                creds?.let { pullCmd.setCredentialsProvider(it) }
                val res = pullCmd.call()
                if (res.isSuccessful) pulledCount++
            }

            val remoteSnapshot = readSnapshotFromDir(repoDir)
            val merged = mergeSnapshots(localSnapshot, remoteSnapshot)
            val written = writeSnapshotToDir(repoDir, merged)

            g.add().addFilepattern(".").call()
            val status = g.status().call()
            val hasChanges = status.added.isNotEmpty() ||
                status.changed.isNotEmpty() ||
                status.modified.isNotEmpty() ||
                status.untracked.isNotEmpty() ||
                status.removed.isNotEmpty()

            val commitMsg = "PassForge encrypted sync (${merged.vaults.size} vaults, ${merged.items.size} items)"
            if (hasChanges) {
                g.commit()
                    .setAuthor(config.authorName, config.authorEmail)
                    .setMessage(commitMsg)
                    .call()
                if (hasOriginRemote(g)) {
                    val pushCmd = g.push()
                        .setRemote("origin")
                        .setRefSpecs(RefSpec("HEAD:$branchRef"))
                    creds?.let { pushCmd.setCredentialsProvider(it) }
                    pushCmd.call()
                }
            }

            GitSyncResult(
                pulledFiles = pulledCount,
                pushedFiles = if (hasChanges) written else 0,
                mergedSnapshot = merged,
                commitMessage = commitMsg
            )
        }
    }

    fun cloneSnapshot(repoDir: File, config: GitSyncConfig): Result<EncryptedSyncSnapshot> = runCatching {
        repoDir.deleteRecursively()
        repoDir.mkdirs()
        val creds = if (config.token.isNotBlank()) {
            UsernamePasswordCredentialsProvider(config.username.ifBlank { "git" }, config.token)
        } else null
        val branchRef = "refs/heads/${config.branch}"
        val cloneCmd = Git.cloneRepository()
            .setURI(config.remoteUrl)
            .setDirectory(repoDir)
            .setBranchesToClone(listOf(branchRef))
            .setBranch(branchRef)
        creds?.let { cloneCmd.setCredentialsProvider(it) }
        cloneCmd.call().close()
        readSnapshotFromDir(repoDir)
            ?: error("Remote repository does not contain a PassForge manifest.json")
    }

    private fun openOrCloneRepo(
        repoDir: File,
        config: GitSyncConfig,
        creds: UsernamePasswordCredentialsProvider?,
        branchRef: String
    ): Git {
        val gitDir = File(repoDir, ".git")
        if (gitDir.exists()) {
            val g = Git.open(repoDir)
            if (config.remoteUrl.isNotBlank()) {
                g.repository.config.apply {
                    setString("remote", "origin", "url", config.remoteUrl)
                    save()
                }
            }
            return g
        }

        repoDir.mkdirs()
        if (config.remoteUrl.isNotBlank()) {
            val lsCmd = Git.lsRemoteRepository().setRemote(config.remoteUrl).setHeads(true)
            creds?.let { lsCmd.setCredentialsProvider(it) }
            val remoteRefs = runCatching { lsCmd.call() }.getOrDefault(emptyList())
            if (remoteRefs.any { it.name == branchRef }) {
                val cloneCmd = Git.cloneRepository()
                    .setURI(config.remoteUrl)
                    .setDirectory(repoDir)
                    .setBranchesToClone(listOf(branchRef))
                    .setBranch(branchRef)
                creds?.let { cloneCmd.setCredentialsProvider(it) }
                return cloneCmd.call()
            }
        }

        val initialized = Git.init()
            .setDirectory(repoDir)
            .setInitialBranch(config.branch)
            .call()
        if (config.remoteUrl.isNotBlank()) {
            initialized.repository.config.apply {
                setString("remote", "origin", "url", config.remoteUrl)
                save()
            }
        }
        return initialized
    }

    private fun hasOriginRemote(git: Git): Boolean =
        git.repository.config.getString("remote", "origin", "url")?.isNotBlank() == true

    private fun remoteHasBranch(
        git: Git,
        branchRef: String,
        creds: UsernamePasswordCredentialsProvider?
    ): Boolean {
        val lsCmd = git.lsRemote().setRemote("origin").setHeads(true)
        creds?.let { lsCmd.setCredentialsProvider(it) }
        val refs = runCatching { lsCmd.call() }.getOrDefault(emptyList())
        return refs.any { it.name == branchRef }
    }

    fun readSnapshotFromDir(dir: File): EncryptedSyncSnapshot? {
        val manifestFile = File(dir, "manifest.json")
        if (!manifestFile.exists()) return null
        val manifest = syncJson.decodeFromString(VaultManifest.serializer(), manifestFile.readText())

        val vaults = File(dir, "vaults").listFiles { f -> f.extension == "json" }
            ?.map { syncJson.decodeFromString(EncryptedVaultEnvelope.serializer(), it.readText()) }
            .orEmpty()

        val folders = File(dir, "folders").listFiles { f -> f.extension == "json" }
            ?.map { syncJson.decodeFromString(EncryptedFolderEnvelope.serializer(), it.readText()) }
            .orEmpty()

        val items = File(dir, "items").listFiles { f -> f.extension == "json" }
            ?.map { syncJson.decodeFromString(EncryptedItemEnvelope.serializer(), it.readText()) }
            .orEmpty()

        val historyFile = File(dir, "history/passwords.enc.json")
        val history = if (historyFile.exists()) {
            syncJson.decodeFromString(EncryptedPasswordHistoryEnvelope.serializer(), historyFile.readText())
        } else null

        val attachmentsDir = File(dir, "attachments")
        val chunks = mutableMapOf<String, List<ByteArray>>()
        attachmentsDir.listFiles { f -> f.isDirectory }?.forEach { attDir ->
            val partFiles = attDir.listFiles { f -> f.extension == "enc" }
                ?.sortedBy { it.nameWithoutExtension.toIntOrNull() ?: 0 }
                .orEmpty()
            if (partFiles.isNotEmpty()) {
                chunks[attDir.name] = partFiles.map { it.readBytes() }
            }
        }

        return EncryptedSyncSnapshot(
            manifest = manifest,
            vaults = vaults,
            folders = folders,
            items = items,
            passwordHistory = history,
            attachmentChunks = chunks
        )
    }

    fun writeSnapshotToDir(dir: File, snapshot: EncryptedSyncSnapshot): Int {
        var count = 0
        dir.mkdirs()
        File(dir, "manifest.json").writeText(
            syncJson.encodeToString(VaultManifest.serializer(), snapshot.manifest)
        )
        count++

        val vaultsDir = File(dir, "vaults").apply { mkdirs() }
        snapshot.vaults.forEach { v ->
            File(vaultsDir, "${v.id}.enc.json").writeText(
                syncJson.encodeToString(EncryptedVaultEnvelope.serializer(), v)
            )
            count++
        }

        val foldersDir = File(dir, "folders").apply { mkdirs() }
        snapshot.folders.forEach { f ->
            File(foldersDir, "${f.id}.enc.json").writeText(
                syncJson.encodeToString(EncryptedFolderEnvelope.serializer(), f)
            )
            count++
        }

        val itemsDir = File(dir, "items").apply { mkdirs() }
        snapshot.items.forEach { item ->
            File(itemsDir, "${item.id}.enc.json").writeText(
                syncJson.encodeToString(EncryptedItemEnvelope.serializer(), item)
            )
            count++
        }

        snapshot.passwordHistory?.let { hist ->
            val histDir = File(dir, "history").apply { mkdirs() }
            File(histDir, "passwords.enc.json").writeText(
                syncJson.encodeToString(EncryptedPasswordHistoryEnvelope.serializer(), hist)
            )
            count++
        }

        val attRoot = File(dir, "attachments").apply { mkdirs() }
        snapshot.attachmentChunks.forEach { (attachmentId, parts) ->
            val attDir = File(attRoot, attachmentId).apply { mkdirs() }
            parts.forEachIndexed { idx, bytes ->
                File(attDir, "$idx.enc").writeBytes(bytes)
                count++
            }
        }

        return count
    }

    fun mergeSnapshots(
        local: EncryptedSyncSnapshot,
        remote: EncryptedSyncSnapshot?
    ): EncryptedSyncSnapshot {
        if (remote == null) return local

        val mergedVaults = mergeById(local.vaults, remote.vaults, { it.id }, { it.updatedAt })
        val mergedFolders = mergeById(local.folders, remote.folders, { it.id }, { it.updatedAt })
        val mergedItems = mergeById(local.items, remote.items, { it.id }) { item ->
            item.updatedAt
        }
        val mergedHistory = listOfNotNull(local.passwordHistory, remote.passwordHistory)
            .maxByOrNull { it.updatedAt }
        val mergedAttachments = remote.attachmentChunks + local.attachmentChunks
        val mergedManifest = if (local.manifest.updatedAt >= remote.manifest.updatedAt) {
            local.manifest
        } else {
            remote.manifest
        }

        return EncryptedSyncSnapshot(
            manifest = mergedManifest,
            vaults = mergedVaults,
            folders = mergedFolders,
            items = mergedItems,
            passwordHistory = mergedHistory,
            attachmentChunks = mergedAttachments
        )
    }

    private fun <T> mergeById(
        local: List<T>,
        remote: List<T>,
        idOf: (T) -> String,
        updatedAtOf: (T) -> Long
    ): List<T> {
        val map = linkedMapOf<String, T>()
        remote.forEach { map[idOf(it)] = it }
        local.forEach { item ->
            val id = idOf(item)
            val existing = map[id]
            if (existing == null || updatedAtOf(item) >= updatedAtOf(existing)) {
                map[id] = item
            }
        }
        return map.values.toList()
    }
}
